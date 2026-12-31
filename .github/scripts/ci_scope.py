#!/usr/bin/env python3
"""Shared CI path classification, raw Git diff parsing, and merge verification.

Single source of truth imported by both ``.github/workflows/ci.yml`` and
``.github/scripts/verify_release_ci.py``. Uses only the Python 3 standard
library and fails closed on ambiguous, malformed, or unexpected repository
changes.
"""

from __future__ import annotations

import argparse
import contextlib
from dataclasses import dataclass
import io
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile

ALLOWED_DOCS_MODES: frozenset[str] = frozenset({"000000", "100644"})

DOCS_ONLY_EXACT_PATHS: frozenset[str] = frozenset(
    {
        "README.md",
        "CHANGELOG.md",
        "CONTRIBUTING.md",
        "AGENTS.md",
        ".gitignore",
        ".github/PULL_REQUEST_TEMPLATE.md",
        ".github/SECURITY.md",
    }
)

DOCS_ONLY_DIR_EXTENSIONS: tuple[tuple[str, tuple[str, ...], bool], ...] = (
    ("docs/", (".md",), True),
    (".github/ISSUE_TEMPLATE/", (".yml", ".yaml", ".md"), False),
)

PACKAGING_EXACT_PATHS: frozenset[str] = frozenset(
    {
        "build.gradle",
        "settings.gradle",
        "gradle.properties",
        "gradlew",
        "gradlew.bat",
        ".gitattributes",
        "LICENSE",
        "NOTICE",
        "THIRD-PARTY-NOTICES.txt",
        "lwjgl3/src/smoke/java/org/openreunion/desktop/ReleaseSmokeProbe.java",
        "lwjgl3/src/test/sh/linux-desktop.sh",
    }
)

PACKAGING_DIR_PREFIXES: tuple[str, ...] = (
    "gradle/",
    "lwjgl3/src/release/",
    "lwjgl3/src/main/resources/org/openreunion/desktop/icons/",
    ".github/workflows/",
    ".github/actions/",
    ".github/scripts/",
)

MODULE_GRADLE_RE = re.compile(r"^[^/]+/build\.gradle$")

_HEX40_RE = re.compile(r"^[0-9a-f]{40}$")
_HEX40_CASE_RE = re.compile(r"^[0-9a-fA-F]{40}$")
_MODE_RE = re.compile(r"^[0-7]{6}$")
_DIFF_SHA_RE = re.compile(r"^[0-9a-f]{4,64}(?:\.\.\.)?$")
_ALLOWED_DIFF_STATUSES: frozenset[str] = frozenset({"A", "D", "M", "T"})


@dataclass(frozen=True)
class DiffEntry:
    """Single parsed entry from ``git diff --no-renames --raw -z``."""

    old_mode: str
    new_mode: str
    old_sha: str
    new_sha: str
    status: str
    path: str


def is_safe_relative_path(path: str) -> bool:
    """Return True iff *path* is a normalised POSIX repository-relative path."""
    if not isinstance(path, str) or not path:
        return False
    if path.startswith("/") or path.endswith("/"):
        return False
    if "\\" in path or "\x00" in path or "\r" in path or "\n" in path:
        return False
    segments = path.split("/")
    for segment in segments:
        if segment in ("", ".", ".."):
            return False
    return True


def is_docs_only_path(path: str) -> bool:
    """Return True iff *path* is on the strict fail-closed docs-only allowlist."""
    if not is_safe_relative_path(path):
        return False
    if path in DOCS_ONLY_EXACT_PATHS:
        return True
    for prefix, extensions, recursive in DOCS_ONLY_DIR_EXTENSIONS:
        if path.startswith(prefix):
            remainder = path[len(prefix) :]
            if not recursive and "/" in remainder:
                return False
            filename = remainder.rsplit("/", 1)[-1]
            return any(filename.endswith(ext) and len(filename) > len(ext) for ext in extensions)
    return False


def is_packaging_path(path: str) -> bool:
    """Return True iff *path* triggers the 3-OS packaging dry-run."""
    if not is_safe_relative_path(path):
        return False
    if path in PACKAGING_EXACT_PATHS:
        return True
    if path.startswith(PACKAGING_DIR_PREFIXES):
        return True
    return bool(MODULE_GRADLE_RE.match(path))


def parse_raw_diff_z(raw: bytes) -> list[DiffEntry]:
    """Parse raw NUL-delimited ``git diff --no-renames --raw -z`` output strictly."""
    if not raw:
        return []
    if not raw.endswith(b"\x00"):
        raise ValueError("Truncated raw NUL-delimited git diff output (missing trailing NUL).")

    tokens = raw[:-1].split(b"\x00")
    entries: list[DiffEntry] = []
    idx = 0
    while idx < len(tokens):
        header_bytes = tokens[idx]
        try:
            header = header_bytes.decode("utf-8", errors="strict")
        except UnicodeDecodeError as exc:
            raise ValueError(f"Non-UTF-8 header in raw git diff output: {exc}") from exc

        if not header.startswith(":"):
            raise ValueError(f"Malformed raw git diff header (missing leading ':'): {header!r}")

        parts = header[1:].split(" ")
        if len(parts) != 5:
            raise ValueError(f"Malformed raw git diff header (expected 5 fields): {header!r}")

        old_mode, new_mode, old_sha, new_sha, status = parts
        if not _MODE_RE.fullmatch(old_mode) or not _MODE_RE.fullmatch(new_mode):
            raise ValueError(f"Malformed file mode in raw git diff header: {header!r}")
        if not _DIFF_SHA_RE.fullmatch(old_sha) or not _DIFF_SHA_RE.fullmatch(new_sha):
            raise ValueError(f"Malformed object SHA in raw git diff header: {header!r}")
        if status.startswith(("R", "C")):
            raise ValueError(
                f"Rename or copy diff status {status!r} is forbidden; invoke git diff with --no-renames."
            )
        if status not in _ALLOWED_DIFF_STATUSES:
            raise ValueError(f"Unsupported raw git diff status {status!r} in header: {header!r}")

        if idx + 1 >= len(tokens):
            raise ValueError(f"Missing path token after raw git diff header: {header!r}")

        path_bytes = tokens[idx + 1]
        try:
            path = path_bytes.decode("utf-8", errors="strict")
        except UnicodeDecodeError as exc:
            raise ValueError(f"Non-UTF-8 path in raw git diff output: {exc}") from exc
        if not is_safe_relative_path(path):
            raise ValueError(f"Unsafe relative path in raw git diff output: {path!r}")

        entries.append(
            DiffEntry(
                old_mode=old_mode,
                new_mode=new_mode,
                old_sha=old_sha,
                new_sha=new_sha,
                status=status,
                path=path,
            )
        )
        idx += 2

    return entries


def classify_entries(entries: list[DiffEntry], *, allow_empty: bool) -> tuple[bool, bool]:
    """Classify diff entries into ``(run_full_tests, run_packaging)``."""
    if not entries:
        return (not allow_empty, False)

    for entry in entries:
        if not is_safe_relative_path(entry.path):
            raise ValueError(f"Unsafe relative path in diff entry: {entry.path!r}")
        if is_docs_only_path(entry.path) and is_packaging_path(entry.path):
            raise RuntimeError(
                f"Disjointness invariant violated: path matches both docs-only and packaging: {entry.path!r}"
            )

    run_packaging = any(is_packaging_path(entry.path) for entry in entries)
    all_docs = all(
        entry.old_mode in ALLOWED_DOCS_MODES
        and entry.new_mode in ALLOWED_DOCS_MODES
        and is_docs_only_path(entry.path)
        for entry in entries
    )
    run_full_tests = (not all_docs) or run_packaging

    if run_packaging and not run_full_tests:
        raise RuntimeError(
            "Invariant violated: run_packaging cannot be True when run_full_tests is False."
        )
    return (run_full_tests, run_packaging)


def _validate_rev_arg(rev: str) -> str:
    if not isinstance(rev, str) or not rev or rev.startswith("-"):
        raise ValueError(f"Invalid Git revision argument: {rev!r}")
    return rev


def _run_git_bytes(args: list[str], *, cwd: Path | None = None) -> bytes:
    proc = subprocess.run(
        ["git", *args],
        cwd=str(cwd) if cwd is not None else None,
        capture_output=True,
    )
    if proc.returncode != 0:
        stderr = proc.stderr.decode("utf-8", errors="replace").strip()
        raise RuntimeError(f"git {' '.join(args)} failed (exit {proc.returncode}): {stderr}")
    return proc.stdout


def _run_git_text(args: list[str], *, cwd: Path | None = None) -> str:
    return _run_git_bytes(args, cwd=cwd).decode("utf-8", errors="strict")


def diff_entries(
    rev_a: str,
    rev_b: str | None = None,
    *,
    cwd: Path | None = None,
) -> list[DiffEntry]:
    """Run ``git diff --no-renames --raw -z`` and return parsed ``DiffEntry`` records."""
    args = ["diff", "--no-renames", "--no-ext-diff", "--raw", "-z", _validate_rev_arg(rev_a)]
    if rev_b is not None:
        args.append(_validate_rev_arg(rev_b))
    args.append("--")
    raw = _run_git_bytes(args, cwd=cwd)
    return parse_raw_diff_z(raw)


def rev_parse_commit(commit: str, *, cwd: Path | None = None) -> str:
    """Resolve *commit* to its canonical 40-character hexadecimal commit SHA."""
    rev = _validate_rev_arg(commit)
    sha = _run_git_text(["rev-parse", "--verify", f"{rev}^{{commit}}"], cwd=cwd).strip()
    if not _HEX40_RE.fullmatch(sha):
        raise RuntimeError(f"Unexpected commit SHA returned for {commit!r}: {sha!r}")
    return sha


def git_parents(commit: str, *, cwd: Path | None = None) -> list[str]:
    """Return the ordered parent commit SHAs of *commit*."""
    rev = _validate_rev_arg(commit)
    line = _run_git_text(["rev-list", "--parents", "-n", "1", rev], cwd=cwd).strip()
    tokens = line.split()
    if not tokens or not all(_HEX40_RE.fullmatch(tok) for tok in tokens):
        raise RuntimeError(f"Unexpected output from git rev-list --parents for {commit!r}: {line!r}")
    return tokens[1:]


def verify_up_to_date_merge(commit: str, *, cwd: Path | None = None) -> tuple[str, str]:
    """Verify *commit* is a strict 2-parent up-to-date merge whose tree equals ``commit^2^{tree}``.

    Returns ``(main_parent, pr_head)`` on success; raises ``ValueError`` with a
    clear diagnostic if any merge invariant fails.
    """
    try:
        commit_sha = rev_parse_commit(commit, cwd=cwd)
    except RuntimeError as exc:
        raise ValueError(f"Unable to resolve commit {commit!r}: {exc}") from exc

    parents = git_parents(commit_sha, cwd=cwd)
    if len(parents) != 2:
        raise ValueError(
            f"Commit {commit_sha} must be a 2-parent merge commit from a pull request "
            f"(found {len(parents)} parent(s))."
        )

    main_parent, pr_head = parents
    proc = subprocess.run(
        ["git", "merge-base", "--is-ancestor", main_parent, pr_head],
        cwd=str(cwd) if cwd is not None else None,
        capture_output=True,
    )
    if proc.returncode == 1:
        raise ValueError(
            f"Merge commit {commit_sha} is not up to date with base "
            f"(first parent {main_parent} is not an ancestor of second parent {pr_head})."
        )
    if proc.returncode != 0:
        stderr = proc.stderr.decode("utf-8", errors="replace").strip()
        raise RuntimeError(
            f"git merge-base --is-ancestor failed (exit {proc.returncode}): {stderr}"
        )

    commit_tree = _run_git_text(["rev-parse", "--verify", f"{commit_sha}^{{tree}}"], cwd=cwd).strip()
    pr_tree = _run_git_text(["rev-parse", "--verify", f"{pr_head}^{{tree}}"], cwd=cwd).strip()
    if commit_tree != pr_tree:
        raise ValueError(
            f"Merge commit {commit_sha} tree ({commit_tree}) does not match "
            f"PR head {pr_head} tree ({pr_tree})."
        )

    return (main_parent, pr_head)


def commit_timestamp(commit: str = "HEAD", *, cwd: Path | None = None) -> str:
    """Return the Unix commit timestamp (digits) for *commit*."""
    epoch = _run_git_text(["show", "-s", "--format=%ct", _validate_rev_arg(commit)], cwd=cwd).strip()
    if not epoch or not epoch.isdigit():
        raise RuntimeError(f"Invalid commit timestamp for {commit!r}: {epoch!r}")
    return epoch


def _validate_sha40(value: str, label: str) -> str:
    cleaned = value.strip()
    if not _HEX40_CASE_RE.fullmatch(cleaned):
        raise ValueError(f"Invalid 40-character hexadecimal {label}: {value!r}")
    return cleaned.lower()


def classify_ci_scope(
    *,
    event_name: str,
    base_sha: str = "",
    head_sha: str = "",
    dispatch_run_packaging: str = "",
    cwd: Path | None = None,
) -> tuple[bool, bool, str, list[str]]:
    """Evaluate CI execution scope for a GitHub Actions event.

    Returns ``(run_full_tests, run_packaging, source_date_epoch, notes)``.
    """
    source_date_epoch = commit_timestamp("HEAD", cwd=cwd)
    event = event_name.strip()
    notes: list[str] = []

    if event == "pull_request":
        valid_base = _validate_sha40(base_sha, "BASE_SHA")
        valid_head = _validate_sha40(head_sha, "HEAD_SHA")
        pr_entries = diff_entries(f"{valid_base}...{valid_head}", cwd=cwd)
        parents = git_parents("HEAD", cwd=cwd)

        if len(parents) == 2 and parents[1] == valid_head:
            merge_entries = diff_entries(parents[0], "HEAD", cwd=cwd)
            combined = pr_entries + merge_entries
            run_full_tests, run_packaging = classify_entries(combined, allow_empty=False)
            if not pr_entries:
                run_full_tests = True
            unique_paths = sorted({e.path for e in combined})
            if not pr_entries or not unique_paths:
                notes.append("Empty pull request diff; failing closed to full verification.")
            elif not run_full_tests:
                notes.append(
                    f"Docs-only pull request ({len(unique_paths)} file(s)); enabling fast path."
                )
            elif run_packaging:
                matched_pkg = sorted({e.path for e in combined if is_packaging_path(e.path)})
                notes.append(
                    f"Full verification and packaging dry-run triggered by: {', '.join(matched_pkg)}"
                )
            else:
                notes.append(
                    f"Non-documentation changes across {len(unique_paths)} file(s); running full verification."
                )
        else:
            sys.stderr.write(
                f"Warning: HEAD is not the expected 2-parent merge commit for pull_request head "
                f"{valid_head} (found {len(parents)} parent(s): {parents}); "
                f"failing closed to run_full_tests=true.\n"
            )
            try:
                head_entries = diff_entries(valid_base, "HEAD", cwd=cwd)
            except (ValueError, RuntimeError) as exc:
                sys.stderr.write(
                    f"Warning: Failed to diff {valid_base}..HEAD on non-merge checkout ({exc}); "
                    f"failing closed to run_packaging=true.\n"
                )
                run_packaging = True
            else:
                _, run_packaging = classify_entries(pr_entries + head_entries, allow_empty=False)
            run_full_tests = True
            notes.append(
                f"Unexpected non-merge checkout; failed closed to full verification "
                f"(run_packaging={str(run_packaging).lower()})."
            )
    elif event == "schedule":
        # Keep packaging dry-run disabled on weekly schedule while the repository is private.
        run_full_tests = True
        run_packaging = False
        notes.append("Scheduled verification run: full 3-OS checks enabled, packaging dry-run disabled.")
    elif event == "workflow_dispatch":
        run_full_tests = True
        run_packaging = dispatch_run_packaging.strip().lower() == "true"
        notes.append(
            f"Manual workflow_dispatch run: full 3-OS checks enabled, "
            f"run_packaging={str(run_packaging).lower()}."
        )
    else:
        raise ValueError(f"Unsupported EVENT_NAME {event!r}.")

    if run_packaging and not run_full_tests:
        raise RuntimeError(
            "Invariant violated: run_packaging cannot be True when run_full_tests is False."
        )

    return (run_full_tests, run_packaging, source_date_epoch, notes)


def _cmd_classify_ci() -> int:
    try:
        run_full_tests, run_packaging, source_date_epoch, notes = classify_ci_scope(
            event_name=os.environ.get("EVENT_NAME", ""),
            base_sha=os.environ.get("BASE_SHA", ""),
            head_sha=os.environ.get("HEAD_SHA", ""),
            dispatch_run_packaging=os.environ.get("DISPATCH_RUN_PACKAGING", ""),
        )
    except (ValueError, RuntimeError) as exc:
        sys.stderr.write(f"Error: {exc}\n")
        return 1

    output_path = os.environ.get("GITHUB_OUTPUT", "").strip()
    if not output_path:
        sys.stderr.write("Error: GITHUB_OUTPUT environment variable is not set.\n")
        return 1

    full_str = "true" if run_full_tests else "false"
    pkg_str = "true" if run_packaging else "false"
    with open(output_path, "a", encoding="utf-8", newline="\n") as fh:
        fh.write(f"run_full_tests={full_str}\n")
        fh.write(f"run_packaging={pkg_str}\n")
        fh.write(f"source_date_epoch={source_date_epoch}\n")

    for note in notes:
        print(note)
    print(
        f"Scope summary: event={os.environ.get('EVENT_NAME', '').strip()} "
        f"run_full_tests={full_str} run_packaging={pkg_str} "
        f"source_date_epoch={source_date_epoch}"
    )
    return 0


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


def run_self_tests() -> None:
    """Run built-in unit and temporary-repository checks for CI scope rules."""
    # 1. Disjointness across all declared paths and synthetic probes.
    probe_paths = set(DOCS_ONLY_EXACT_PATHS) | set(PACKAGING_EXACT_PATHS)
    for prefix, extensions, _recursive in DOCS_ONLY_DIR_EXTENSIONS:
        for ext in extensions:
            probe_paths.add(f"{prefix}sample{ext}")
            probe_paths.add(f"{prefix}nested/sample{ext}")
        probe_paths.add(f"{prefix}build.gradle")
        probe_paths.add(f"{prefix}script.sh")
        probe_paths.add(f"{prefix}image.png")
    for prefix in PACKAGING_DIR_PREFIXES:
        probe_paths.add(f"{prefix}README.md")
        probe_paths.add(f"{prefix}config.yml")
        probe_paths.add(f"{prefix}build.gradle")
    probe_paths.update(
        {
            "core/build.gradle",
            "lwjgl3/build.gradle",
            "docs/build.gradle",
            ".github/CODEOWNERS",
        }
    )
    for path in probe_paths:
        assert not (is_docs_only_path(path) and is_packaging_path(path)), (
            f"Disjointness violated for {path!r}"
        )

    # 2. Allowlist positives and negatives.
    docs_positives = [
        "README.md",
        "CHANGELOG.md",
        "CONTRIBUTING.md",
        "AGENTS.md",
        ".gitignore",
        ".github/PULL_REQUEST_TEMPLATE.md",
        ".github/SECURITY.md",
        "docs/development.md",
        "docs/nested/guide.md",
        "docs/guide with spaces.md",
        "docs/caf\u00e9.md",
        ".github/ISSUE_TEMPLATE/bug_report.yml",
        ".github/ISSUE_TEMPLATE/feature.yaml",
        ".github/ISSUE_TEMPLATE/README.md",
    ]
    for path in docs_positives:
        assert is_docs_only_path(path), f"Expected docs-only positive: {path!r}"
        assert not is_packaging_path(path), f"Expected non-packaging: {path!r}"

    docs_negatives = [
        ".gitattributes",
        "LICENSE",
        "NOTICE",
        "THIRD-PARTY-NOTICES.txt",
        ".github/CODEOWNERS",
        ".github/workflows/ci.yml",
        ".github/scripts/ci_scope.py",
        ".github/actions/setup-java-gradle/action.yml",
        ".github/ISSUE_TEMPLATE/run.sh",
        ".github/ISSUE_TEMPLATE/.yml",
        ".github/ISSUE_TEMPLATE/nested/sample.yml",
        ".github/ISSUE_TEMPLATE/nested/sample.md",
        "docs/foo.png",
        "docs/run.sh",
        "docs/README.MD",
        "docs/.md",
        "docs/../build.gradle",
        "docs/./development.md",
        "/README.md",
        "docs\\development.md",
        "docs//development.md",
        "core/src/main/java/Foo.java",
        "build.gradle",
        "",
    ]
    for path in docs_negatives:
        assert not is_docs_only_path(path), f"Expected docs-only negative: {path!r}"

    packaging_positives = [
        "build.gradle",
        "settings.gradle",
        "gradle.properties",
        "gradlew",
        "gradlew.bat",
        ".gitattributes",
        "LICENSE",
        "NOTICE",
        "THIRD-PARTY-NOTICES.txt",
        "lwjgl3/src/smoke/java/org/openreunion/desktop/ReleaseSmokeProbe.java",
        "lwjgl3/src/test/sh/linux-desktop.sh",
        "gradle/wrapper/gradle-wrapper.properties",
        "lwjgl3/src/release/README.txt",
        "lwjgl3/src/main/resources/org/openreunion/desktop/icons/icon-256.png",
        ".github/workflows/ci.yml",
        ".github/actions/setup-java-gradle/action.yml",
        ".github/scripts/ci_scope.py",
        "core/build.gradle",
        "lwjgl3/build.gradle",
    ]
    for path in packaging_positives:
        assert is_packaging_path(path), f"Expected packaging positive: {path!r}"

    # 3. Mode gating (only 000000 and 100644 permitted for docs-only fast path).
    for bad_mode in ("120000", "160000", "100755"):
        entry_new = DiffEntry("000000", bad_mode, "0" * 40, "a" * 40, "A", "docs/test.md")
        assert classify_entries([entry_new], allow_empty=False) == (True, False), (
            f"Expected bad new_mode {bad_mode} to require full tests"
        )
        entry_old = DiffEntry(bad_mode, "000000", "a" * 40, "0" * 40, "D", "docs/test.md")
        assert classify_entries([entry_old], allow_empty=False) == (True, False), (
            f"Expected bad old_mode {bad_mode} to require full tests"
        )

    assert classify_entries([], allow_empty=False) == (True, False)
    assert classify_entries([], allow_empty=True) == (False, False)

    # 4. Raw NUL-delimited parser tests (spaces, UTF-8, rename/copy rejection, unsafe path rejection).
    sample_raw = (
        b":100644 100644 1111111 2222222 M\x00docs/guide with spaces.md\x00"
        + b":000000 100644 0000000 3333333 A\x00docs/caf\xc3\xa9.md\x00"
    )
    parsed = parse_raw_diff_z(sample_raw)
    assert len(parsed) == 2
    assert parsed[0].path == "docs/guide with spaces.md"
    assert parsed[1].path == "docs/caf\u00e9.md"
    assert classify_entries(parsed, allow_empty=False) == (False, False)

    for bad_raw in (
        b":100644 100644 1111111 2222222 R100\x00Foo.java\x00docs/Foo.md\x00",
        b":100644 100644 1111111 2222222 C100\x00Foo.java\x00docs/Foo.md\x00",
        b":100644 100644 1111111 2222222 M\x00docs/../build.gradle\x00",
        b":100644 100644 1111111 2222222 M\x00/etc/passwd\x00",
        b":100644 100644 1111111 2222222 M\x00docs/bad\xff.md\x00",
        b":100644 100644 1111111 2222222 M\x00docs/unterminated.md",
    ):
        try:
            parse_raw_diff_z(bad_raw)
        except ValueError:
            pass
        else:
            raise AssertionError(f"Expected ValueError for malformed raw diff: {bad_raw!r}")

    # 5. Real temporary Git repository checks (rename, deletion, symlink, executable, evil merge).
    with tempfile.TemporaryDirectory(prefix="ci-scope-selftest-") as tmp:
        repo = Path(tmp)
        _git_test_cmd(repo, "init", "-b", "main")
        (repo / "docs").mkdir()
        (repo / "core").mkdir()
        (repo / "docs" / "guide.md").write_text("# Guide\n", encoding="utf-8")
        (repo / "core" / "App.java").write_text("class App {}\n", encoding="utf-8")
        _git_test_cmd(repo, "add", ".")
        _git_test_cmd(repo, "commit", "-m", "Initial commit")
        base_sha = _git_test_cmd(repo, "rev-parse", "HEAD")

        # 5a. Rename Foo.java -> docs/App.md must emit D + A with --no-renames and fail closed.
        _git_test_cmd(repo, "checkout", "-b", "pr-rename", base_sha)
        _git_test_cmd(repo, "mv", "core/App.java", "docs/App.md")
        _git_test_cmd(repo, "commit", "-m", "Rename java file into docs")
        rename_entries = diff_entries(base_sha, "HEAD", cwd=repo)
        assert {e.path for e in rename_entries} == {"core/App.java", "docs/App.md"}
        assert {e.status for e in rename_entries} == {"D", "A"}
        assert classify_entries(rename_entries, allow_empty=False) == (True, False)

        # 5b. Deletion of non-doc file fails closed; deletion of doc file is docs-only.
        _git_test_cmd(repo, "checkout", "-b", "pr-doc-delete", base_sha)
        _git_test_cmd(repo, "rm", "docs/guide.md")
        _git_test_cmd(repo, "commit", "-m", "Remove old doc")
        doc_del_entries = diff_entries(base_sha, "HEAD", cwd=repo)
        assert classify_entries(doc_del_entries, allow_empty=False) == (False, False)

        # 5c. Symlink under docs/ fails closed (mode 120000).
        _git_test_cmd(repo, "checkout", "-b", "pr-symlink", base_sha)
        (repo / "docs" / "link.md").symlink_to("../core/App.java")
        _git_test_cmd(repo, "add", "docs/link.md")
        _git_test_cmd(repo, "commit", "-m", "Add symlink in docs")
        symlink_entries = diff_entries(base_sha, "HEAD", cwd=repo)
        assert symlink_entries[0].new_mode == "120000"
        assert classify_entries(symlink_entries, allow_empty=False) == (True, False)

        # 5d. Executable bit on docs/ file fails closed (mode 100755).
        _git_test_cmd(repo, "checkout", "-b", "pr-exec", base_sha)
        (repo / "docs" / "guide.md").chmod(0o755)
        _git_test_cmd(repo, "add", "docs/guide.md")
        _git_test_cmd(repo, "commit", "-m", "Mark doc executable")
        exec_entries = diff_entries(base_sha, "HEAD", cwd=repo)
        assert exec_entries[0].new_mode == "100755"
        assert classify_entries(exec_entries, allow_empty=False) == (True, False)

        # 5e. Clean docs-only PR merge vs evil merge vs non-merge checkout.
        _git_test_cmd(repo, "checkout", "-b", "pr-docs", base_sha)
        (repo / "docs" / "guide.md").write_text("# Guide updated\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "docs/guide.md")
        _git_test_cmd(repo, "commit", "-m", "Update docs")
        docs_head = _git_test_cmd(repo, "rev-parse", "HEAD")

        # Non-merge checkout fails closed to run_full_tests=True and logs a warning to stderr.
        stderr_capture = io.StringIO()
        with contextlib.redirect_stderr(stderr_capture):
            non_merge_full, non_merge_pkg, _, _ = classify_ci_scope(
                event_name="pull_request",
                base_sha=base_sha,
                head_sha=docs_head,
                cwd=repo,
            )
        assert (non_merge_full, non_merge_pkg) == (True, False)
        assert "failing closed" in stderr_capture.getvalue()

        # Non-merge checkout at a HEAD that also touches packaging-sensitive files triggers run_packaging=True.
        _git_test_cmd(repo, "checkout", "-b", "non-merge-pkg-head", base_sha)
        (repo / "LICENSE").write_text("GPL\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "LICENSE")
        _git_test_cmd(repo, "commit", "-m", "Touch LICENSE on non-merge HEAD")
        stderr_capture_pkg = io.StringIO()
        with contextlib.redirect_stderr(stderr_capture_pkg):
            nm_pkg_full, nm_pkg_run, _, _ = classify_ci_scope(
                event_name="pull_request",
                base_sha=base_sha,
                head_sha=docs_head,
                cwd=repo,
            )
        assert (nm_pkg_full, nm_pkg_run) == (True, True)
        assert "failing closed" in stderr_capture_pkg.getvalue()

        # Clean merge passes fast path and verify_up_to_date_merge.
        _git_test_cmd(repo, "checkout", "main")
        _git_test_cmd(repo, "merge", "--no-ff", "--no-edit", "pr-docs")
        clean_merge = _git_test_cmd(repo, "rev-parse", "HEAD")
        assert verify_up_to_date_merge(clean_merge, cwd=repo) == (base_sha, docs_head)
        clean_full, clean_pkg, _, _ = classify_ci_scope(
            event_name="pull_request",
            base_sha=base_sha,
            head_sha=docs_head,
            cwd=repo,
        )
        assert (clean_full, clean_pkg) == (False, False)

        # Evil merge (PR branch only touched docs, merge commit smuggles code edit).
        _git_test_cmd(repo, "checkout", "-b", "evil-merge-branch", base_sha)
        _git_test_cmd(repo, "merge", "--no-ff", "--no-commit", "pr-docs")
        (repo / "core" / "App.java").write_text("class App { int evil; }\n", encoding="utf-8")
        _git_test_cmd(repo, "add", "core/App.java")
        _git_test_cmd(repo, "commit", "-m", "Evil merge smuggling code change")
        evil_merge = _git_test_cmd(repo, "rev-parse", "HEAD")
        evil_full, evil_pkg, _, _ = classify_ci_scope(
            event_name="pull_request",
            base_sha=base_sha,
            head_sha=docs_head,
            cwd=repo,
        )
        assert (evil_full, evil_pkg) == (True, False)
        try:
            verify_up_to_date_merge(evil_merge, cwd=repo)
        except ValueError:
            pass
        else:
            raise AssertionError("Expected verify_up_to_date_merge to reject evil merge.")

        # Schedule and workflow_dispatch checks.
        sched_full, sched_pkg, _, _ = classify_ci_scope(event_name="schedule", cwd=repo)
        assert (sched_full, sched_pkg) == (True, False)
        disp_f_full, disp_f_pkg, _, _ = classify_ci_scope(
            event_name="workflow_dispatch", dispatch_run_packaging="false", cwd=repo
        )
        assert (disp_f_full, disp_f_pkg) == (True, False)
        disp_t_full, disp_t_pkg, _, _ = classify_ci_scope(
            event_name="workflow_dispatch", dispatch_run_packaging="true", cwd=repo
        )
        assert (disp_t_full, disp_t_pkg) == (True, True)
        try:
            classify_ci_scope(event_name="push", cwd=repo)
        except ValueError:
            pass
        else:
            raise AssertionError("Expected unsupported event_name 'push' to raise ValueError.")

    print("ci_scope.py self-test: all checks passed.")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="CI change scope classifier and self-test suite.")
    subparsers = parser.add_subparsers(dest="command", required=True)
    subparsers.add_parser("classify-ci", help="Classify CI scope from GitHub Actions environment.")
    subparsers.add_parser("self-test", help="Run built-in scope and Git diff self-tests.")
    args = parser.parse_args(argv)

    if args.command == "classify-ci":
        return _cmd_classify_ci()
    if args.command == "self-test":
        run_self_tests()
        return 0
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
