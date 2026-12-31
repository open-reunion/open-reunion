#!/usr/bin/env python3
"""Verify green full 3-OS CI coverage for a tagged release merge commit.

Enforces strict 2-parent up-to-date merge verification and allows a tagged
release commit that only changed allowlisted documentation files (such as
``CHANGELOG.md``) to inherit full 3-OS verification along a strictly verified
first-parent docs-only merge chain.
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
from typing import Any, Callable

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

sys.dont_write_bytecode = True

import ci_scope

CI_WORKFLOW_PATH = ".github/workflows/ci.yml"
MAX_DOCS_ANCESTOR_HOPS = 50

REQUIRED_PR_GATES: tuple[str, ...] = (
    "DCO Sign-off",
    "Build & Check (linux-x86_64)",
    "Test (windows-x86_64)",
    "Test (macos-arm64)",
    "Packaging Dry-Run",
)

REQUIRED_FULL_WORKERS: tuple[str, ...] = (
    "Full Build & Check (linux-x86_64)",
    "Full Test (windows-x86_64)",
    "Full Test (macos-arm64)",
)

REQUIRED_FULL_PR_JOBS: tuple[str, ...] = REQUIRED_PR_GATES + REQUIRED_FULL_WORKERS

REQUIRED_DOCS_FAST_PR_JOBS: tuple[str, ...] = REQUIRED_PR_GATES + (
    "Docs & Guardrail Check (linux-x86_64)",
)

FULL_NON_PR_EVENTS: frozenset[str] = frozenset({"workflow_dispatch", "schedule"})

DCO_TRAILER_RE = re.compile(r"^Signed-off-by: .+ <[^<>\s@]+@[^<>\s@]+>$", re.MULTILINE)

_REPO_RE = re.compile(r"^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")

ApiGetJson = Callable[[str], Any]


@dataclass(frozen=True)
class VerificationResult:
    """Outcome of release CI verification."""

    tagged_commit: str
    verified_commit: str
    run_id: int
    event: str
    hops: int


class VerificationError(RuntimeError):
    """Raised when a tagged commit lacks verified full 3-OS CI coverage."""


def gh_api_get_json(endpoint: str) -> Any:
    """Fetch paginated JSON from the GitHub REST API via ``gh api --paginate --slurp``."""
    cmd = [
        "gh",
        "api",
        "--paginate",
        "--slurp",
        "-H",
        "Accept: application/vnd.github+json",
        "-H",
        "X-GitHub-Api-Version: 2022-11-28",
        endpoint,
    ]
    proc = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8")
    if proc.returncode != 0:
        detail = (proc.stderr or proc.stdout).strip()
        raise RuntimeError(f"GitHub API request failed ({endpoint}): {detail}")
    try:
        return json.loads(proc.stdout)
    except json.JSONDecodeError as exc:
        raise RuntimeError(f"Invalid JSON from GitHub API ({endpoint}): {exc}") from exc


def flatten_paginated_items(payload: Any, key: str) -> list[dict[str, Any]]:
    """Flatten object-wrapped paginated API pages returned by ``gh api --paginate --slurp``."""
    pages = payload if isinstance(payload, list) else [payload]
    items: list[dict[str, Any]] = []
    for page in pages:
        if isinstance(page, dict):
            entries = page.get(key)
            if entries is None:
                raise RuntimeError(f"GitHub API response page missing expected key {key!r}.")
            if not isinstance(entries, list):
                raise RuntimeError(f"GitHub API response key {key!r} is not a list.")
            for entry in entries:
                if isinstance(entry, dict):
                    items.append(entry)
        elif isinstance(page, list):
            for entry in page:
                if isinstance(entry, dict):
                    items.append(entry)
        else:
            raise RuntimeError(f"Unexpected GitHub API page type: {type(page).__name__}")
    return items


def _int_or_zero(value: Any) -> int:
    if isinstance(value, int) and not isinstance(value, bool):
        return value
    return 0


def check_required_jobs(
    jobs: list[dict[str, Any]],
    required_jobs: tuple[str, ...],
    *,
    target_sha: str | None = None,
) -> tuple[bool, list[str]]:
    """Check that every required job appears exactly once and succeeded."""
    by_name: dict[str, list[dict[str, Any]]] = {}
    for job in jobs:
        name = job.get("name")
        if isinstance(name, str) and name:
            by_name.setdefault(name, []).append(job)

    failures: list[str] = []
    for required_name in required_jobs:
        matches = by_name.get(required_name, [])
        if len(matches) == 1:
            job = matches[0]
            if job.get("status") != "completed" or job.get("conclusion") != "success":
                failures.append(
                    f"'{required_name}' not green "
                    f"(status={job.get('status')!r}, conclusion={job.get('conclusion')!r})"
                )
            elif target_sha is not None and job.get("head_sha") != target_sha:
                failures.append(
                    f"'{required_name}' head_sha mismatch "
                    f"(expected={target_sha!r}, actual={job.get('head_sha')!r})"
                )
        else:
            failures.append(
                f"expected exactly 1 '{required_name}' job, found {len(matches)}"
            )
    return (not failures, failures)


def _is_allowed_main_pr_run(run: dict[str, Any], pr_head: str) -> bool:
    """Return True iff *run* is a ``pull_request`` run targeting ``main`` (or an empty fork PR list)."""
    if run.get("event") != "pull_request":
        return False
    pull_requests = run.get("pull_requests")
    if isinstance(pull_requests, list) and len(pull_requests) > 0:
        return any(
            isinstance(pr, dict)
            and isinstance(pr.get("base"), dict)
            and pr["base"].get("ref") == "main"
            and isinstance(pr.get("head"), dict)
            and pr["head"].get("sha") == pr_head
            for pr in pull_requests
        )
    return True


def verify_dco_signoffs(base_sha: str, head_sha: str, *, cwd: Path | None = None) -> None:
    """Verify every commit in ``base_sha..head_sha`` carries a valid DCO 1.1 ``Signed-off-by`` trailer."""
    rev_proc = subprocess.run(
        ["git", "rev-list", f"{base_sha}..{head_sha}"],
        cwd=str(cwd) if cwd is not None else None,
        capture_output=True,
        text=True,
        encoding="utf-8",
    )
    if rev_proc.returncode != 0:
        detail = (rev_proc.stderr or rev_proc.stdout).strip()
        raise VerificationError(f"Failed to list commits for DCO check ({base_sha}..{head_sha}): {detail}")
    revs = [line.strip() for line in rev_proc.stdout.splitlines() if line.strip()]
    if not revs:
        raise VerificationError(
            f"No commits found in pull request range {base_sha}..{head_sha} for DCO 1.1 verification."
        )

    missing: list[tuple[str, str]] = []
    for sha in revs:
        body_proc = subprocess.run(
            ["git", "log", "-1", "--format=%B", sha],
            cwd=str(cwd) if cwd is not None else None,
            capture_output=True,
            text=True,
            encoding="utf-8",
        )
        if body_proc.returncode != 0:
            detail = (body_proc.stderr or body_proc.stdout).strip()
            raise VerificationError(f"Failed to read commit message for {sha}: {detail}")
        if not DCO_TRAILER_RE.search(body_proc.stdout):
            subj_proc = subprocess.run(
                ["git", "log", "-1", "--format=%s", sha],
                cwd=str(cwd) if cwd is not None else None,
                capture_output=True,
                text=True,
                encoding="utf-8",
            )
            subject = subj_proc.stdout.strip() if subj_proc.returncode == 0 else ""
            missing.append((sha[:12], subject))

    if missing:
        formatted = "; ".join(f"{short_sha} ({subject})" for short_sha, subject in missing)
        raise VerificationError(
            f"Commit(s) in {base_sha[:12]}..{head_sha[:12]} are missing a valid DCO 1.1 "
            f"Signed-off-by trailer: {formatted}"
        )


class _CiApiClient:
    """Cached reader for ``ci.yml`` workflow runs and per-run latest job lists."""

    def __init__(self, repo: str, api_get_json: ApiGetJson) -> None:
        self._repo = repo
        self._api_get_json = api_get_json
        self._runs_cache: dict[str, list[dict[str, Any]]] = {}
        self._jobs_cache: dict[int, list[dict[str, Any]]] = {}

    def get_green_ci_runs(self, head_sha: str) -> list[dict[str, Any]]:
        if head_sha not in self._runs_cache:
            endpoint = (
                f"repos/{self._repo}/actions/workflows/ci.yml/runs"
                f"?head_sha={head_sha}&per_page=100"
            )
            payload = self._api_get_json(endpoint)
            raw_runs = flatten_paginated_items(payload, "workflow_runs")
            matching = [
                run
                for run in raw_runs
                if run.get("head_sha") == head_sha
                and run.get("path") == CI_WORKFLOW_PATH
                and run.get("status") == "completed"
                and run.get("conclusion") == "success"
                and isinstance(run.get("id"), int)
                and not isinstance(run.get("id"), bool)
            ]
            matching.sort(
                key=lambda r: (
                    _int_or_zero(r.get("run_number")),
                    _int_or_zero(r.get("run_attempt")),
                    r["id"],
                ),
                reverse=True,
            )
            self._runs_cache[head_sha] = matching
        return self._runs_cache[head_sha]

    def get_run_jobs(self, run_id: int) -> list[dict[str, Any]]:
        if run_id not in self._jobs_cache:
            endpoint = f"repos/{self._repo}/actions/runs/{run_id}/jobs?filter=latest&per_page=100"
            payload = self._api_get_json(endpoint)
            self._jobs_cache[run_id] = flatten_paginated_items(payload, "jobs")
        return self._jobs_cache[run_id]

    def inspect_pr_runs(self, pr_head: str) -> tuple[int | None, int | None]:
        """Return ``(full_pr_run_id, docs_fast_pr_run_id)`` for *pr_head*."""
        pr_runs = [
            run
            for run in self.get_green_ci_runs(pr_head)
            if _is_allowed_main_pr_run(run, pr_head)
        ]
        docs_fast_run_id: int | None = None
        for run in pr_runs:
            run_id = run["id"]
            jobs = self.get_run_jobs(run_id)
            full_ok, _ = check_required_jobs(jobs, REQUIRED_FULL_PR_JOBS, target_sha=pr_head)
            if full_ok:
                return (run_id, docs_fast_run_id)
            if docs_fast_run_id is None:
                docs_ok, _ = check_required_jobs(
                    jobs, REQUIRED_DOCS_FAST_PR_JOBS, target_sha=pr_head
                )
                if docs_ok:
                    docs_fast_run_id = run_id
        return (None, docs_fast_run_id)

    def find_full_non_pr_run(self, commit_sha: str) -> tuple[int, str] | None:
        """Return ``(run_id, event)`` if a green ``workflow_dispatch``/``schedule`` run verified *commit_sha*."""
        non_pr_runs = [
            run
            for run in self.get_green_ci_runs(commit_sha)
            if run.get("event") in FULL_NON_PR_EVENTS
        ]
        for run in non_pr_runs:
            run_id = run["id"]
            jobs = self.get_run_jobs(run_id)
            ok, _ = check_required_jobs(jobs, REQUIRED_FULL_WORKERS, target_sha=commit_sha)
            if ok:
                return (run_id, str(run["event"]))
        return None


def _describe_non_docs_entries(entries: list[ci_scope.DiffEntry]) -> str:
    offending = sorted(
        {
            f"{e.path} ({e.old_mode}->{e.new_mode})"
            for e in entries
            if e.old_mode not in ci_scope.ALLOWED_DOCS_MODES
            or e.new_mode not in ci_scope.ALLOWED_DOCS_MODES
            or not ci_scope.is_docs_only_path(e.path)
            or ci_scope.is_packaging_path(e.path)
        }
    )
    return ", ".join(offending) if offending else "(unspecified)"


def verify_release_ci(
    *,
    repo: str,
    commit: str,
    max_hops: int = MAX_DOCS_ANCESTOR_HOPS,
    api_get_json: ApiGetJson = gh_api_get_json,
    cwd: Path | None = None,
) -> VerificationResult:
    """Verify full 3-OS CI coverage for release commit *commit*."""
    if not _REPO_RE.fullmatch(repo):
        raise VerificationError(f"Invalid repository identifier {repo!r}; expected 'owner/name'.")
    if max_hops < 0:
        raise VerificationError(f"max_hops must be non-negative (got {max_hops}).")

    try:
        m0 = ci_scope.rev_parse_commit(commit, cwd=cwd)
    except (ValueError, RuntimeError) as exc:
        raise VerificationError(f"Failed to resolve tagged commit {commit!r}: {exc}") from exc

    # 1. Require M_0 is a strict 2-parent up-to-date merge whose tree matches M_0^2^{tree}.
    try:
        m0_base, m0_pr_head = ci_scope.verify_up_to_date_merge(m0, cwd=cwd)
    except ValueError as exc:
        raise VerificationError(str(exc)) from exc

    client = _CiApiClient(repo, api_get_json)

    # 2. Inspect pull_request runs on M_0^2.
    full_pr_run_id, docs_fast_pr_run_id = client.inspect_pr_runs(m0_pr_head)
    if full_pr_run_id is not None:
        return VerificationResult(
            tagged_commit=m0,
            verified_commit=m0,
            run_id=full_pr_run_id,
            event="pull_request",
            hops=0,
        )

    # 3. Check workflow_dispatch / schedule full 3-OS runs on M_0 itself (covers aged-out PR runs too).
    m0_non_pr = client.find_full_non_pr_run(m0)
    if m0_non_pr is not None:
        if docs_fast_pr_run_id is None:
            verify_dco_signoffs(m0_base, m0_pr_head, cwd=cwd)
        run_id, event = m0_non_pr
        return VerificationResult(
            tagged_commit=m0,
            verified_commit=m0,
            run_id=run_id,
            event=event,
            hops=0,
        )

    # Entering the docs-only ancestor walk requires a green docs-fast PR run on M_0^2.
    if docs_fast_pr_run_id is None:
        raise VerificationError(
            f"PR head {m0_pr_head} (for merge commit {m0}) has neither a green full 3-OS "
            f"ci.yml pull_request run nor a green docs-fast pull_request run "
            f"(requiring all 5 PR gates plus 'Docs & Guardrail Check (linux-x86_64)'), "
            f"and no green workflow_dispatch/schedule full 3-OS run exists on {m0}."
        )

    # 4. Walk first-parent docs-only ancestor merge chain.
    cur = m0
    cur_base = m0_base
    for hop in range(1, max_hops + 1):
        step_entries = ci_scope.diff_entries(cur_base, cur, cwd=cwd)
        step_full, step_pkg = ci_scope.classify_entries(step_entries, allow_empty=True)
        if step_full or step_pkg:
            raise VerificationError(
                f"Hop {hop} ({cur_base[:12]}..{cur[:12]}) contains non-docs-only or packaging "
                f"changes ({_describe_non_docs_entries(step_entries)}); full 3-OS CI is required "
                f"on {cur}."
            )

        cum_entries = ci_scope.diff_entries(f"{cur_base}^{{tree}}", f"{m0}^{{tree}}", cwd=cwd)
        cum_full, cum_pkg = ci_scope.classify_entries(cum_entries, allow_empty=True)
        if cum_full or cum_pkg:
            raise VerificationError(
                f"Cumulative tree diff at hop {hop} ({cur_base[:12]}^{{tree}}..{m0[:12]}^{{tree}}) "
                f"contains non-docs-only or packaging changes "
                f"({_describe_non_docs_entries(cum_entries)})."
            )

        ancestor = cur_base
        anc_is_valid_merge = False
        anc_base: str | None = None
        anc_pr_head: str | None = None
        anc_merge_error = ""
        try:
            anc_base, anc_pr_head = ci_scope.verify_up_to_date_merge(ancestor, cwd=cwd)
            anc_is_valid_merge = True
        except ValueError as exc:
            anc_merge_error = str(exc)

        anc_has_docs_fast = False
        if anc_is_valid_merge and anc_pr_head is not None:
            anc_full_pr, anc_docs_fast_pr = client.inspect_pr_runs(anc_pr_head)
            if anc_full_pr is not None:
                return VerificationResult(
                    tagged_commit=m0,
                    verified_commit=ancestor,
                    run_id=anc_full_pr,
                    event="pull_request",
                    hops=hop,
                )
            anc_has_docs_fast = anc_docs_fast_pr is not None

        # Independently check workflow_dispatch / schedule runs on ancestor (also covers aged-out PR runs).
        anc_non_pr = client.find_full_non_pr_run(ancestor)
        if anc_non_pr is not None:
            run_id, event = anc_non_pr
            return VerificationResult(
                tagged_commit=m0,
                verified_commit=ancestor,
                run_id=run_id,
                event=event,
                hops=hop,
            )

        if not anc_is_valid_merge or anc_base is None:
            raise VerificationError(
                f"Cannot walk past unverified ancestor {ancestor} at hop {hop}: "
                f"no green workflow_dispatch/schedule full 3-OS CI run exists on {ancestor}, "
                f"and ancestor is not a valid 2-parent up-to-date merge ({anc_merge_error})."
            )
        if not anc_has_docs_fast:
            raise VerificationError(
                f"Cannot walk past unverified ancestor merge {ancestor} at hop {hop}: "
                f"neither full 3-OS CI nor docs-fast CI succeeded on PR head {anc_pr_head}, "
                f"and no workflow_dispatch/schedule full 3-OS CI run exists on {ancestor}."
            )

        cur = ancestor
        cur_base = anc_base

    raise VerificationError(
        f"Exceeded maximum docs-only ancestor walk limit ({max_hops} hop(s)) from {m0} "
        f"without finding a green full 3-OS CI run. Run .github/workflows/ci.yml via "
        f"workflow_dispatch on main at {m0} and re-run Release."
    )


def _git_test_cmd(repo: Path, *args: str) -> str:
    env = {
        **os.environ,
        "GIT_AUTHOR_NAME": "Test Author",
        "GIT_AUTHOR_EMAIL": "test@example.com",
        "GIT_COMMITTER_NAME": "Test Committer",
        "GIT_COMMITTER_EMAIL": "test@example.com",
        "GIT_CONFIG_NOSYSTEM": "1",
        "GIT_CONFIG_GLOBAL": os.devnull,
    }
    proc = subprocess.run(
        ["git", *args],
        cwd=str(repo),
        env=env,
        capture_output=True,
        text=True,
        encoding="utf-8",
    )
    if proc.returncode != 0:
        raise AssertionError(f"git {' '.join(args)} failed: {proc.stderr or proc.stdout}")
    return proc.stdout.strip()


def _make_job(
    name: str,
    head_sha: str,
    *,
    status: str = "completed",
    conclusion: str = "success",
) -> dict[str, Any]:
    return {
        "name": name,
        "head_sha": head_sha,
        "status": status,
        "conclusion": conclusion,
    }


def _make_run(
    run_id: int,
    head_sha: str,
    event: str,
    *,
    run_number: int = 1,
    run_attempt: int = 1,
    status: str = "completed",
    conclusion: str = "success",
    path: str = CI_WORKFLOW_PATH,
    pull_requests: list[dict[str, Any]] | None = None,
) -> dict[str, Any]:
    if pull_requests is None:
        resolved_prs: list[dict[str, Any]] = (
            [{"base": {"ref": "main"}, "head": {"sha": head_sha}}]
            if event == "pull_request"
            else []
        )
    else:
        resolved_prs = pull_requests
    return {
        "id": run_id,
        "head_sha": head_sha,
        "event": event,
        "run_number": run_number,
        "run_attempt": run_attempt,
        "status": status,
        "conclusion": conclusion,
        "path": path,
        "pull_requests": resolved_prs,
    }


class _MockGitHubApi:
    """Paginated mock GitHub Actions API for deterministic self-tests."""

    def __init__(self) -> None:
        self._runs_by_sha: dict[str, list[dict[str, Any]]] = {}
        self._jobs_by_run: dict[int, list[dict[str, Any]]] = {}
        self.job_query_counts: dict[int, int] = {}

    def add_run(self, run: dict[str, Any], jobs: list[dict[str, Any]]) -> None:
        sha = str(run["head_sha"])
        self._runs_by_sha.setdefault(sha, []).append(run)
        self._jobs_by_run[int(run["id"])] = list(jobs)

    def __call__(self, endpoint: str) -> Any:
        runs_prefix = "repos/open-reunion/open-reunion/actions/workflows/ci.yml/runs?head_sha="
        if endpoint.startswith(runs_prefix):
            sha = endpoint[len(runs_prefix) :].split("&", 1)[0]
            runs = self._runs_by_sha.get(sha, [])
            # Split across 2 object-wrapped pages to exercise pagination flattening.
            mid = len(runs) // 2
            return [
                {"total_count": len(runs), "workflow_runs": runs[:mid]},
                {"total_count": len(runs), "workflow_runs": runs[mid:]},
            ]

        jobs_match = re.fullmatch(
            r"repos/open-reunion/open-reunion/actions/runs/(\d+)/jobs\?filter=latest&per_page=100",
            endpoint,
        )
        if jobs_match:
            run_id = int(jobs_match.group(1))
            self.job_query_counts[run_id] = self.job_query_counts.get(run_id, 0) + 1
            jobs = self._jobs_by_run.get(run_id, [])
            mid = len(jobs) // 2
            return [
                {"total_count": len(jobs), "jobs": jobs[:mid]},
                {"total_count": len(jobs), "jobs": jobs[mid:]},
            ]

        raise AssertionError(f"Unexpected mock API endpoint: {endpoint!r}")


def _commit_pr_merge(
    repo: Path,
    branch_name: str,
    files: dict[str, str | None],
    message: str,
    *,
    signoff: bool = True,
) -> tuple[str, str]:
    """Create a 1-commit up-to-date PR branch off current ``main`` and merge with ``--no-ff``."""
    base = _git_test_cmd(repo, "rev-parse", "main")
    _git_test_cmd(repo, "checkout", "-b", branch_name, base)
    for rel_path, content in files.items():
        full = repo / rel_path
        if content is None:
            full.unlink()
            _git_test_cmd(repo, "rm", rel_path)
        else:
            full.parent.mkdir(parents=True, exist_ok=True)
            full.write_text(content, encoding="utf-8")
            _git_test_cmd(repo, "add", rel_path)
    commit_args = ["commit"]
    if signoff:
        commit_args.append("-s")
    commit_args.extend(["-m", message])
    _git_test_cmd(repo, *commit_args)
    pr_head = _git_test_cmd(repo, "rev-parse", "HEAD")
    _git_test_cmd(repo, "checkout", "main")
    _git_test_cmd(repo, "merge", "--no-ff", "--no-edit", branch_name)
    merge_sha = _git_test_cmd(repo, "rev-parse", "HEAD")
    return (merge_sha, pr_head)


def _assert_rejected(
    *,
    commit: str,
    api: _MockGitHubApi,
    repo_dir: Path,
    expected_substring: str,
    max_hops: int = MAX_DOCS_ANCESTOR_HOPS,
) -> None:
    try:
        result = verify_release_ci(
            repo="open-reunion/open-reunion",
            commit=commit,
            max_hops=max_hops,
            api_get_json=api,
            cwd=repo_dir,
        )
    except VerificationError as exc:
        assert expected_substring.lower() in str(exc).lower(), (
            f"Expected error containing {expected_substring!r}, got: {exc}"
        )
    else:
        raise AssertionError(
            f"Expected VerificationError ({expected_substring!r}), but passed with {result!r}"
        )


def run_self_tests() -> None:
    """Run deterministic end-to-end Git DAG and mocked paginated API self-tests."""
    with tempfile.TemporaryDirectory(prefix="verify-release-ci-selftest-") as tmp:
        repo = Path(tmp)
        _git_test_cmd(repo, "init", "-b", "main")
        (repo / "core").mkdir()
        (repo / "docs").mkdir()
        (repo / "core" / "App.java").write_text("class App { int v = 0; }\n", encoding="utf-8")
        (repo / "CHANGELOG.md").write_text("# Changelog\n", encoding="utf-8")
        _git_test_cmd(repo, "add", ".")
        _git_test_cmd(repo, "commit", "-m", "Root non-merge commit")
        root_sha = _git_test_cmd(repo, "rev-parse", "HEAD")

        # Build main chain:
        # root -> m_code (code PR) -> m_changelog (CHANGELOG PR) -> m_docs_add (add docs/tmp.md)
        #      -> m_docs_revert (delete docs/tmp.md; empty cumulative diff vs m_changelog)
        m_code, pr_code = _commit_pr_merge(
            repo, "pr-code", {"core/App.java": "class App { int v = 1; }\n"}, "Update code"
        )
        m_changelog, pr_changelog = _commit_pr_merge(
            repo, "pr-changelog", {"CHANGELOG.md": "# Changelog\n\n- 1.0.0\n"}, "Update changelog"
        )
        m_docs_add, pr_docs_add = _commit_pr_merge(
            repo, "pr-docs-add", {"docs/temp.md": "# Temp note\n"}, "Add temp doc"
        )
        m_docs_revert, pr_docs_revert = _commit_pr_merge(
            repo, "pr-docs-revert", {"docs/temp.md": None}, "Revert temp doc"
        )

        # Unverified code branch + docs PR on top of it.
        _git_test_cmd(repo, "checkout", "-b", "unverified-code-base", root_sha)
        (repo / "core" / "App.java").write_text("class App { int v = 99; }\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "core/App.java")
        _git_test_cmd(repo, "commit", "-m", "Unverified code commit")
        pr_unverified_code = _git_test_cmd(repo, "rev-parse", "HEAD")
        _git_test_cmd(repo, "checkout", "-b", "alt-main", root_sha)
        _git_test_cmd(repo, "merge", "--no-ff", "--no-edit", "unverified-code-base")
        m_unverified_code = _git_test_cmd(repo, "rev-parse", "HEAD")
        _git_test_cmd(repo, "checkout", "-b", "pr-docs-over-unverified", m_unverified_code)
        (repo / "CHANGELOG.md").write_text("# Changelog\n\n- alt\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "CHANGELOG.md")
        _git_test_cmd(repo, "commit", "-m", "Docs over unverified code")
        pr_docs_over_unverified = _git_test_cmd(repo, "rev-parse", "HEAD")
        _git_test_cmd(repo, "checkout", "alt-main")
        _git_test_cmd(repo, "merge", "--no-ff", "--no-edit", "pr-docs-over-unverified")
        m_docs_over_unverified = _git_test_cmd(repo, "rev-parse", "HEAD")

        # Docs PR directly over root non-merge commit (tests non-merge ancestor handling).
        _git_test_cmd(repo, "checkout", "-b", "root-docs-pr", root_sha)
        (repo / "CHANGELOG.md").write_text("# Changelog\n\n- root\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "CHANGELOG.md")
        _git_test_cmd(repo, "commit", "-m", "Docs over root")
        pr_docs_over_root = _git_test_cmd(repo, "rev-parse", "HEAD")
        _git_test_cmd(repo, "checkout", "-b", "root-main", root_sha)
        _git_test_cmd(repo, "merge", "--no-ff", "--no-edit", "root-docs-pr")
        m_docs_over_root = _git_test_cmd(repo, "rev-parse", "HEAD")

        # Stale merge (main moved ahead after PR branched; M^1 not ancestor of M^2).
        _git_test_cmd(repo, "checkout", "-b", "stale-pr", root_sha)
        (repo / "docs").mkdir(exist_ok=True)
        (repo / "docs" / "stale.md").write_text("# Stale\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "docs/stale.md")
        _git_test_cmd(repo, "commit", "-m", "Stale PR")
        _git_test_cmd(repo, "checkout", "-b", "stale-main", m_code)
        _git_test_cmd(repo, "merge", "--no-ff", "--no-edit", "stale-pr")
        m_stale = _git_test_cmd(repo, "rev-parse", "HEAD")

        # Evil merge (up-to-date parents, but merge commit tree differs from PR head tree).
        _git_test_cmd(repo, "checkout", "-b", "evil-pr", m_code)
        (repo / "docs").mkdir(exist_ok=True)
        (repo / "docs" / "evil.md").write_text("# Innocent\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "docs/evil.md")
        _git_test_cmd(repo, "commit", "-m", "Innocent docs PR")
        _git_test_cmd(repo, "checkout", "-b", "evil-main", m_code)
        _git_test_cmd(repo, "merge", "--no-ff", "--no-commit", "evil-pr")
        (repo / "core" / "App.java").write_text("class App { int v = 666; }\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "core/App.java")
        _git_test_cmd(repo, "commit", "-m", "Evil merge")
        m_evil = _git_test_cmd(repo, "rev-parse", "HEAD")

        # Octopus merge (3 parents).
        _git_test_cmd(repo, "checkout", "-b", "octo-a", root_sha)
        (repo / "docs").mkdir(exist_ok=True)
        (repo / "docs" / "octo-a.md").write_text("a\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "docs/octo-a.md")
        _git_test_cmd(repo, "commit", "-m", "Octo A")
        _git_test_cmd(repo, "checkout", "-b", "octo-b", root_sha)
        (repo / "docs").mkdir(exist_ok=True)
        (repo / "docs" / "octo-b.md").write_text("b\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "docs/octo-b.md")
        _git_test_cmd(repo, "commit", "-m", "Octo B")
        _git_test_cmd(repo, "checkout", "-b", "octo-main", root_sha)
        (repo / "docs").mkdir(exist_ok=True)
        (repo / "docs" / "octo-base.md").write_text("base\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "docs/octo-base.md")
        _git_test_cmd(repo, "commit", "-m", "Octo Base")
        _git_test_cmd(repo, "merge", "--no-edit", "octo-a", "octo-b")
        m_octopus = _git_test_cmd(repo, "rev-parse", "HEAD")
        assert len(ci_scope.git_parents(m_octopus, cwd=repo)) == 3

        # Symlink in docs PR over verified m_code (must fail step diff even with docs-fast PR run).
        _git_test_cmd(repo, "checkout", "-b", "symlink-pr", m_code)
        (repo / "docs").mkdir(exist_ok=True)
        (repo / "docs" / "sneaky.md").symlink_to("../core/App.java")
        _git_test_cmd(repo, "add", "docs/sneaky.md")
        _git_test_cmd(repo, "commit", "-m", "Sneaky symlink in docs")
        pr_symlink = _git_test_cmd(repo, "rev-parse", "HEAD")
        _git_test_cmd(repo, "checkout", "-b", "symlink-main", m_code)
        _git_test_cmd(repo, "merge", "--no-ff", "--no-edit", "symlink-pr")
        m_symlink = _git_test_cmd(repo, "rev-parse", "HEAD")

        # Unsigned merge commit (missing DCO Signed-off-by trailer) for M_0 workflow_dispatch DCO check.
        _git_test_cmd(repo, "checkout", "-b", "unsigned-pr", root_sha)
        (repo / "core" / "App.java").write_text("class App { int v = 77; }\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "core/App.java")
        _git_test_cmd(repo, "commit", "-m", "Unsigned commit missing DCO trailer")
        _git_test_cmd(repo, "checkout", "-b", "unsigned-main", root_sha)
        _git_test_cmd(repo, "merge", "--no-ff", "--no-edit", "unsigned-pr")
        m_unsigned = _git_test_cmd(repo, "rev-parse", "HEAD")

        _git_test_cmd(repo, "checkout", "main")

        def full_pr_jobs(sha: str) -> list[dict[str, Any]]:
            return [_make_job(name, sha) for name in REQUIRED_FULL_PR_JOBS]

        def docs_fast_pr_jobs(sha: str) -> list[dict[str, Any]]:
            return [_make_job(name, sha) for name in REQUIRED_DOCS_FAST_PR_JOBS] + [
                _make_job(name, sha, conclusion="skipped") for name in REQUIRED_FULL_WORKERS
            ]

        def full_worker_jobs(sha: str) -> list[dict[str, Any]]:
            return [_make_job(name, sha) for name in REQUIRED_FULL_WORKERS]

        # Scenario 1: 0-hop full PR pass (also verifies wrong workflow path is ignored).
        api = _MockGitHubApi()
        api.add_run(
            _make_run(10, pr_code, "pull_request", run_number=2, path=".github/workflows/other.yml"),
            full_pr_jobs(pr_code),
        )
        api.add_run(_make_run(11, pr_code, "pull_request", run_number=1), full_pr_jobs(pr_code))
        res = verify_release_ci(
            repo="open-reunion/open-reunion", commit=m_code, api_get_json=api, cwd=repo
        )
        assert res == VerificationResult(m_code, m_code, 11, "pull_request", 0)
        assert api.job_query_counts == {11: 1}

        # Scenario 2: 1-hop CHANGELOG.md PR pass.
        api.add_run(
            _make_run(12, pr_changelog, "pull_request", run_number=2),
            docs_fast_pr_jobs(pr_changelog),
        )
        res = verify_release_ci(
            repo="open-reunion/open-reunion", commit=m_changelog, api_get_json=api, cwd=repo
        )
        assert res == VerificationResult(m_changelog, m_code, 11, "pull_request", 1)

        # Scenario 3: 2-hop docs chain pass.
        api.add_run(
            _make_run(13, pr_docs_add, "pull_request", run_number=3),
            docs_fast_pr_jobs(pr_docs_add),
        )
        res = verify_release_ci(
            repo="open-reunion/open-reunion", commit=m_docs_add, api_get_json=api, cwd=repo
        )
        assert res == VerificationResult(m_docs_add, m_code, 11, "pull_request", 2)

        # Scenario 4: Add-then-revert docs chain pass (3 hops; empty cumulative diff vs m_changelog).
        api.add_run(
            _make_run(14, pr_docs_revert, "pull_request", run_number=4),
            docs_fast_pr_jobs(pr_docs_revert),
        )
        res = verify_release_ci(
            repo="open-reunion/open-reunion", commit=m_docs_revert, api_get_json=api, cwd=repo
        )
        assert res == VerificationResult(m_docs_revert, m_code, 11, "pull_request", 3)

        # Scenario 5: Hop-limit exceeded reject (3-hop chain with max_hops=2).
        _assert_rejected(
            commit=m_docs_revert,
            api=api,
            repo_dir=repo,
            expected_substring="workflow_dispatch",
            max_hops=2,
        )

        # Scenario 6: M_0 workflow_dispatch & schedule escape hatches pass (after docs-fast PR check).
        for idx, ev in enumerate(("workflow_dispatch", "schedule"), start=20):
            escape_api = _MockGitHubApi()
            escape_api.add_run(
                _make_run(idx, pr_docs_over_unverified, "pull_request"),
                docs_fast_pr_jobs(pr_docs_over_unverified),
            )
            escape_api.add_run(
                _make_run(idx + 100, m_docs_over_unverified, ev),
                full_worker_jobs(m_docs_over_unverified),
            )
            res = verify_release_ci(
                repo="open-reunion/open-reunion",
                commit=m_docs_over_unverified,
                api_get_json=escape_api,
                cwd=repo,
            )
            assert res == VerificationResult(
                m_docs_over_unverified, m_docs_over_unverified, idx + 100, ev, 0
            )

        # Scenario 7: Ancestor merge commit whose PR run aged out, but has schedule / workflow_dispatch full run.
        for idx, ev in enumerate(("schedule", "workflow_dispatch"), start=30):
            aged_api = _MockGitHubApi()
            aged_api.add_run(
                _make_run(idx, pr_changelog, "pull_request"),
                docs_fast_pr_jobs(pr_changelog),
            )
            # Zero PR runs for pr_code (simulating 90-day Actions retention expiry),
            # but full run exists on merge commit m_code itself.
            aged_api.add_run(
                _make_run(idx + 100, m_code, ev),
                full_worker_jobs(m_code),
            )
            res = verify_release_ci(
                repo="open-reunion/open-reunion",
                commit=m_changelog,
                api_get_json=aged_api,
                cwd=repo,
            )
            assert res == VerificationResult(m_changelog, m_code, idx + 100, ev, 1)

        # Scenario 8: Unverified code commit + docs PR reject.
        unverified_api = _MockGitHubApi()
        unverified_api.add_run(
            _make_run(40, pr_docs_over_unverified, "pull_request"),
            docs_fast_pr_jobs(pr_docs_over_unverified),
        )
        _assert_rejected(
            commit=m_docs_over_unverified,
            api=unverified_api,
            repo_dir=repo,
            expected_substring="unverified ancestor",
        )
        # Even if the unverified code commit had a bogus docs-fast run, walking past it fails on code diff!
        unverified_api.add_run(
            _make_run(41, pr_unverified_code, "pull_request"),
            docs_fast_pr_jobs(pr_unverified_code),
        )
        _assert_rejected(
            commit=m_docs_over_unverified,
            api=unverified_api,
            repo_dir=repo,
            expected_substring="non-docs-only",
        )

        # Scenario 9: Missing DCO or missing Docs & Guardrail Check reject.
        no_dco_api = _MockGitHubApi()
        no_dco_api.add_run(
            _make_run(50, pr_code, "pull_request"),
            [j for j in full_pr_jobs(pr_code) if j["name"] != "DCO Sign-off"],
        )
        _assert_rejected(
            commit=m_code, api=no_dco_api, repo_dir=repo, expected_substring="pull_request"
        )

        no_docs_worker_api = _MockGitHubApi()
        no_docs_worker_api.add_run(
            _make_run(51, pr_changelog, "pull_request"),
            [_make_job(name, pr_changelog) for name in REQUIRED_PR_GATES],
        )
        _assert_rejected(
            commit=m_changelog,
            api=no_docs_worker_api,
            repo_dir=repo,
            expected_substring="Docs & Guardrail Check",
        )

        # Scenario 10: Tampered gate-only pass with skipped Full Test (windows-x86_64) reject.
        tampered_api = _MockGitHubApi()
        tampered_jobs = [
            _make_job(
                name,
                pr_code,
                conclusion="skipped" if name == "Full Test (windows-x86_64)" else "success",
            )
            for name in REQUIRED_FULL_PR_JOBS
        ]
        tampered_api.add_run(_make_run(60, pr_code, "pull_request"), tampered_jobs)
        _assert_rejected(
            commit=m_code, api=tampered_api, repo_dir=repo, expected_substring="pull_request"
        )

        # Scenario 11: Duplicate job name (len != 1) reject.
        dup_api = _MockGitHubApi()
        dup_api.add_run(
            _make_run(61, pr_code, "pull_request"),
            full_pr_jobs(pr_code) + [_make_job("Full Test (windows-x86_64)", pr_code)],
        )
        _assert_rejected(
            commit=m_code, api=dup_api, repo_dir=repo, expected_substring="pull_request"
        )

        # Scenario 12: Non-merge commit without workflow_dispatch reject (both at M_0 and at ancestor).
        root_api = _MockGitHubApi()
        root_api.add_run(
            _make_run(70, root_sha, "workflow_dispatch"), full_worker_jobs(root_sha)
        )
        # M_0 itself MUST be a 2-parent merge commit even if workflow_dispatch passed.
        _assert_rejected(
            commit=root_sha, api=root_api, repo_dir=repo, expected_substring="2-parent merge"
        )
        # Ancestor non-merge without workflow_dispatch fails.
        no_wd_root_api = _MockGitHubApi()
        no_wd_root_api.add_run(
            _make_run(71, pr_docs_over_root, "pull_request"),
            docs_fast_pr_jobs(pr_docs_over_root),
        )
        _assert_rejected(
            commit=m_docs_over_root,
            api=no_wd_root_api,
            repo_dir=repo,
            expected_substring="not a valid 2-parent up-to-date merge",
        )
        # Ancestor non-merge WITH workflow_dispatch passes.
        root_api.add_run(
            _make_run(72, pr_docs_over_root, "pull_request"),
            docs_fast_pr_jobs(pr_docs_over_root),
        )
        res = verify_release_ci(
            repo="open-reunion/open-reunion", commit=m_docs_over_root, api_get_json=root_api, cwd=repo
        )
        assert res == VerificationResult(m_docs_over_root, root_sha, 70, "workflow_dispatch", 1)

        # Scenario 13: Stale, evil, octopus merges, and docs symlink rejected.
        empty_api = _MockGitHubApi()
        _assert_rejected(
            commit=m_stale, api=empty_api, repo_dir=repo, expected_substring="not up to date"
        )
        _assert_rejected(
            commit=m_evil, api=empty_api, repo_dir=repo, expected_substring="does not match"
        )
        _assert_rejected(
            commit=m_octopus, api=empty_api, repo_dir=repo, expected_substring="2-parent merge"
        )
        symlink_api = _MockGitHubApi()
        symlink_api.add_run(_make_run(80, pr_code, "pull_request"), full_pr_jobs(pr_code))
        symlink_api.add_run(
            _make_run(81, pr_symlink, "pull_request"), docs_fast_pr_jobs(pr_symlink)
        )
        _assert_rejected(
            commit=m_symlink, api=symlink_api, repo_dir=repo, expected_substring="non-docs-only"
        )

        # Scenario 14: Verify per-run jobs cache prevents duplicate job queries.
        cache_api = _MockGitHubApi()
        cache_api.add_run(_make_run(90, pr_code, "pull_request"), full_pr_jobs(pr_code))
        cache_api.add_run(
            _make_run(91, pr_changelog, "pull_request"), docs_fast_pr_jobs(pr_changelog)
        )
        res = verify_release_ci(
            repo="open-reunion/open-reunion", commit=m_changelog, api_get_json=cache_api, cwd=repo
        )
        assert res == VerificationResult(m_changelog, m_code, 90, "pull_request", 1)
        assert cache_api.job_query_counts == {90: 1, 91: 1}

        # Scenario 15 (M1): Rogue non-main PR base branch rejected; main and empty fork PR list accepted.
        rogue_base_api = _MockGitHubApi()
        rogue_base_api.add_run(
            _make_run(
                92,
                pr_code,
                "pull_request",
                pull_requests=[{"base": {"ref": "other-branch"}, "head": {"sha": pr_code}}],
            ),
            full_pr_jobs(pr_code),
        )
        _assert_rejected(
            commit=m_code, api=rogue_base_api, repo_dir=repo, expected_substring="pull_request"
        )

        fork_pr_api = _MockGitHubApi()
        fork_pr_api.add_run(
            _make_run(93, pr_code, "pull_request", pull_requests=[]),
            full_pr_jobs(pr_code),
        )
        res = verify_release_ci(
            repo="open-reunion/open-reunion", commit=m_code, api_get_json=fork_pr_api, cwd=repo
        )
        assert res == VerificationResult(m_code, m_code, 93, "pull_request", 0)

        # Scenario 16 (M2): M_0 with zero PR runs (aged-out) + workflow_dispatch/schedule passes with DCO,
        # and rejects when DCO Signed-off-by trailer is missing.
        for idx, ev in enumerate(("workflow_dispatch", "schedule"), start=94):
            m0_aged_api = _MockGitHubApi()
            m0_aged_api.add_run(_make_run(idx, m_code, ev), full_worker_jobs(m_code))
            res = verify_release_ci(
                repo="open-reunion/open-reunion", commit=m_code, api_get_json=m0_aged_api, cwd=repo
            )
            assert res == VerificationResult(m_code, m_code, idx, ev, 0)

        unsigned_api = _MockGitHubApi()
        unsigned_api.add_run(
            _make_run(96, m_unsigned, "workflow_dispatch"), full_worker_jobs(m_unsigned)
        )
        _assert_rejected(
            commit=m_unsigned,
            api=unsigned_api,
            repo_dir=repo,
            expected_substring="Signed-off-by",
        )

        # Scenario 17 (M3): Missing or None head_sha on a required job fails closed.
        missing_sha_jobs = full_pr_jobs(pr_code)
        del missing_sha_jobs[0]["head_sha"]
        missing_sha_api = _MockGitHubApi()
        missing_sha_api.add_run(_make_run(97, pr_code, "pull_request"), missing_sha_jobs)
        _assert_rejected(
            commit=m_code, api=missing_sha_api, repo_dir=repo, expected_substring="pull_request"
        )

        none_sha_jobs = full_pr_jobs(pr_code)
        none_sha_jobs[0]["head_sha"] = None
        none_sha_api = _MockGitHubApi()
        none_sha_api.add_run(_make_run(98, pr_code, "pull_request"), none_sha_jobs)
        _assert_rejected(
            commit=m_code, api=none_sha_api, repo_dir=repo, expected_substring="pull_request"
        )

    print("verify_release_ci.py self-test: all checks passed.")


def main(argv: list[str] | None = None) -> int:
    args_list = list(sys.argv[1:] if argv is None else argv)
    if args_list == ["self-test"]:
        run_self_tests()
        return 0

    parser = argparse.ArgumentParser(
        description="Verify green full 3-OS CI coverage for a tagged release merge commit."
    )
    parser.add_argument("--repo", required=True, help="GitHub repository in owner/name format.")
    parser.add_argument("--commit", required=True, help="Tagged merge commit SHA or ref.")
    parser.add_argument(
        "--max-hops",
        type=int,
        default=MAX_DOCS_ANCESTOR_HOPS,
        help=f"Maximum docs-only ancestor hops (default: {MAX_DOCS_ANCESTOR_HOPS}).",
    )
    args = parser.parse_args(args_list)

    try:
        result = verify_release_ci(repo=args.repo, commit=args.commit, max_hops=args.max_hops)
    except (VerificationError, RuntimeError, ValueError) as exc:
        sys.stderr.write(f"Error: {exc}\n")
        return 1

    if result.hops == 0:
        print(
            f"Verified green full 3-OS ci.yml {result.event} run {result.run_id} "
            f"for release commit {result.tagged_commit}."
        )
    else:
        print(
            f"Verified docs-only release commit {result.tagged_commit} via {result.hops} "
            f"verified docs-only merge hop(s) to ancestor {result.verified_commit} "
            f"(ci.yml {result.event} run {result.run_id})."
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
