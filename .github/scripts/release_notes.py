#!/usr/bin/env python3
"""Validate and render concise GitHub Release notes for Open Reunion.

Uses only the Python 3 standard library and fails closed on missing release
notes, missing or malformed ``CHANGELOG.md`` sections for stable releases,
disallowed H1/H2 headings (ATX or Setext), broken relative links or anchors,
symlinks, path traversal, BOMs, or incomplete bundled runtime metadata.
"""

from __future__ import annotations

import argparse
import contextlib
import io
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import urllib.parse

sys.dont_write_bytecode = True

PLATFORMS: tuple[str, ...] = ("linux-x86_64", "windows-x86_64", "macos-arm64")
DEFAULT_REPO = "open-reunion/open-reunion"
RENDERED_ANCHORS: frozenset[str] = frozenset(
    {"whats-changed", "downloads", "notes", "source--licensing"}
)

_SEMVER_RE = re.compile(r"^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$")
_NOTES_FILENAME_RE = re.compile(r"^v([0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z.-]+)?)\.md$")
_HEX40_RE = re.compile(r"^[0-9a-f]{40}$")
_REPO_RE = re.compile(r"^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
_BACKTICK_OPEN_RE = re.compile(r"^[ ]{0,3}(`{3,})([^`]*)$")
_TILDE_OPEN_RE = re.compile(r"^[ ]{0,3}(~{3,})(.*)$")
_H1_H2_ATX_RE = re.compile(r"^[ ]{0,3}#{1,2}(?:[ \t]|$)")
_H3_H6_ATX_RE = re.compile(r"^[ ]{0,3}#{3,6}[ \t]+(.+?)[ \t]*(?:#+[ \t]*)?$")
_SETEXT_UNDERLINE_RE = re.compile(r"^[ ]{0,3}(?:=+|-+)[ \t]*$")
_LIST_ITEM_RE = re.compile(r"^[ ]{0,3}(?:[-+*]|\d+[.)])[ \t]+")
_HTML_COMMENT_RE = re.compile(r"<!--.*?-->", re.DOTALL)
_CHANGELOG_VERSION_HEADING_RE = re.compile(
    r"^##[ \t]+\[([0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z.-]+)?)\](?:[ \t]+-[ \t]+\d{4}-\d{2}-\d{2})?[ \t]*$"
)
_CHANGELOG_ANY_H2_RE = re.compile(r"^##(?:[ \t]|$)")
_REF_DEF_RE = re.compile(r"^([ ]{0,3}\[[^\]]+\]:[ \t]*)(.+)$")
_COMPARE_RANGE_RE = re.compile(r"/compare/([^\s/?#)\]]+)")
_ASCII_PUNCT = set("!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~")


class ReleaseNotesError(RuntimeError):
    """Raised when release notes, changelog entries, or metadata fail validation."""


def _validate_version(version: str) -> str:
    if not isinstance(version, str) or not _SEMVER_RE.match(version):
        raise ReleaseNotesError(
            f"Invalid version {version!r}. Expected SemVer without leading 'v' (e.g. 1.0.1 or 1.0.1-rc1)."
        )
    return version


def _validate_commit(commit: str) -> str:
    if not isinstance(commit, str) or not _HEX40_RE.match(commit):
        raise ReleaseNotesError(f"Invalid commit SHA {commit!r}. Expected 40 lowercase hex characters.")
    return commit


def _validate_repo(repo: str) -> str:
    if not isinstance(repo, str) or not _REPO_RE.match(repo):
        raise ReleaseNotesError(f"Invalid repository {repo!r}. Expected 'owner/name'.")
    return repo


def _is_prerelease(version: str) -> bool:
    return "-" in version


def _read_regular_utf8(path: Path, resolved_root: Path, label: str) -> str:
    """Read a non-symlink regular UTF-8 file inside ``resolved_root``, rejecting BOMs."""
    if path.is_symlink():
        raise ReleaseNotesError(f"{label} must not be a symlink: {path}")
    if not os.path.lexists(path):
        raise ReleaseNotesError(f"Missing {label}: {path}")
    if not path.is_file():
        raise ReleaseNotesError(f"{label} is not a regular file: {path}")
    resolved = path.resolve()
    if not resolved.is_relative_to(resolved_root):
        raise ReleaseNotesError(f"{label} escapes repository root: {path}")
    try:
        text = path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as exc:
        raise ReleaseNotesError(f"Failed reading UTF-8 {label} {path}: {exc}") from exc
    if text.startswith("\ufeff"):
        raise ReleaseNotesError(f"{label} must not begin with a UTF-8 BOM: {path}")
    return text.replace("\r\n", "\n").replace("\r", "\n")


def _md_cell(value: str) -> str:
    return (
        value.replace("\\", "\\\\")
        .replace("|", "\\|")
        .replace("`", "\\`")
        .replace("[", "\\[")
        .replace("]", "\\]")
        .replace("\r", " ")
        .replace("\n", " ")
    )


def _slugify_heading(raw_heading: str) -> str:
    slug = raw_heading.strip().lower()
    slug = re.sub(r"[^a-z0-9 -]", "", slug)
    return slug.replace(" ", "-")


def _match_fence_open(line: str) -> tuple[str, int] | None:
    bt_match = _BACKTICK_OPEN_RE.match(line)
    if bt_match:
        marker = bt_match.group(1)
        return marker[0], len(marker)
    td_match = _TILDE_OPEN_RE.match(line)
    if td_match:
        marker = td_match.group(1)
        return marker[0], len(marker)
    return None


def _is_fence_close(line: str, fence_char: str, fence_len: int) -> bool:
    close_re = re.compile(rf"^[ ]{{0,3}}{re.escape(fence_char)}{{{fence_len},}}[ \t]*$")
    return bool(close_re.match(line))


def _is_indented_code(line: str) -> bool:
    return line.startswith("    ") or line.startswith("\t")


def _strip_comments_and_space(text: str) -> str:
    return _HTML_COMMENT_RE.sub("", text).strip()


def _iter_changelog_non_fenced_lines(changelog_text: str):
    fence_char: str | None = None
    fence_len = 0
    for line_no, line in enumerate(changelog_text.splitlines(), start=1):
        if fence_char is None:
            opened = _match_fence_open(line)
            if opened is not None:
                fence_char, fence_len = opened
                continue
            yield line_no, line
        elif _is_fence_close(line, fence_char, fence_len):
            fence_char = None
            fence_len = 0


def _parse_changelog(changelog_text: str, version: str, repo: str) -> tuple[str | None, str | None]:
    """Return ``(section_body, ref_url)`` for ``version``, rejecting duplicates and bad refs."""
    matching_heading_lines: list[int] = []
    heading_re = re.compile(
        rf"^##[ \t]+\[{re.escape(version)}\](?:[ \t]+-[ \t]+\d{{4}}-\d{{2}}-\d{{2}})?[ \t]*$"
    )
    ref_def_re = re.compile(rf"^\[{re.escape(version)}\]:[ \t]*(\S+)[ \t]*$")

    non_fenced = list(_iter_changelog_non_fenced_lines(changelog_text))
    for idx, (line_no, line) in enumerate(non_fenced):
        if heading_re.match(line):
            matching_heading_lines.append(idx)
    if len(matching_heading_lines) > 1:
        lines_str = ", ".join(str(non_fenced[i][0]) for i in matching_heading_lines)
        raise ReleaseNotesError(
            f"Duplicate '## [{version}]' headings found in CHANGELOG.md (lines {lines_str})."
        )

    section_body: str | None = None
    if matching_heading_lines:
        start_idx = matching_heading_lines[0] + 1
        body_lines: list[str] = []
        for _, line in non_fenced[start_idx:]:
            if _CHANGELOG_ANY_H2_RE.match(line) or _REF_DEF_RE.match(line):
                break
            body_lines.append(line)
        section_body = _strip_comments_and_space("\n".join(body_lines))

    ref_matches: list[tuple[int, str]] = []
    for line_no, line in non_fenced:
        ref_match = ref_def_re.match(line)
        if ref_match:
            ref_matches.append((line_no, ref_match.group(1).strip()))
    if len(ref_matches) > 1:
        lines_str = ", ".join(str(item[0]) for item in ref_matches)
        raise ReleaseNotesError(
            f"Duplicate '[{version}]:' reference link definitions found in CHANGELOG.md (lines {lines_str})."
        )

    ref_url: str | None = None
    if ref_matches:
        ref_url = ref_matches[0][1]
        expected_re = re.compile(
            rf"^https://github\.com/{re.escape(repo)}/"
            rf"(?:compare/[^\s)\]]+\.\.\.v{re.escape(version)}|releases/tag/v{re.escape(version)})$"
        )
        if not expected_re.match(ref_url):
            raise ReleaseNotesError(
                f"Invalid CHANGELOG.md reference URL for [{version}]: {ref_url!r}. "
                f"Expected https://github.com/{repo}/compare/<base>...v{version} "
                f"or https://github.com/{repo}/releases/tag/v{version}."
            )
    return section_body, ref_url


def _extract_stable_changelog_versions(changelog_text: str) -> set[str]:
    versions: set[str] = set()
    for _, line in _iter_changelog_non_fenced_lines(changelog_text):
        match = _CHANGELOG_VERSION_HEADING_RE.match(line)
        if match:
            ver = match.group(1)
            if not _is_prerelease(ver):
                versions.add(ver)
    return versions


def _split_destination_and_suffix(raw_inner: str) -> tuple[str, str]:
    """Split a Markdown link destination from optional trailing title text."""
    i = 0
    n = len(raw_inner)
    while i < n and raw_inner[i] in " \t":
        i += 1
    if i >= n:
        return "", ""
    if raw_inner[i] == "<":
        end = raw_inner.find(">", i + 1)
        if end != -1:
            return raw_inner[i + 1 : end], raw_inner[end + 1 :]
    start = i
    paren_depth = 0
    while i < n:
        ch = raw_inner[i]
        if ch == "\\" and i + 1 < n and raw_inner[i + 1] in _ASCII_PUNCT:
            i += 2
            continue
        if ch == "(":
            paren_depth += 1
        elif ch == ")":
            if paren_depth == 0:
                break
            paren_depth -= 1
        elif ch in " \t" and paren_depth == 0:
            break
        i += 1
    return raw_inner[start:i], raw_inner[i:]


def _resolve_relative_link(target_path: str, notes_file: Path, repo_root: Path) -> Path:
    resolved_root = repo_root.resolve()
    if "\\" in target_path:
        raise ReleaseNotesError(
            f"Backslash path separator is not allowed in {notes_file}: {target_path!r}. Use forward slashes."
        )
    if target_path.startswith("/"):
        raise ReleaseNotesError(
            f"Root-absolute link {target_path!r} is not allowed in {notes_file}; use a file-relative path."
        )
    decoded_path = urllib.parse.unquote(target_path)
    if "\\" in decoded_path:
        raise ReleaseNotesError(
            f"Encoded backslash path separator is not allowed in {notes_file}: {target_path!r}."
        )
    if decoded_path.startswith("/"):
        raise ReleaseNotesError(
            f"Encoded root-absolute link is not allowed in {notes_file}: {target_path!r}."
        )
    candidate = (notes_file.parent / decoded_path).resolve()
    if not candidate.is_relative_to(resolved_root):
        raise ReleaseNotesError(
            f"Relative link {target_path!r} in {notes_file} escapes repository root."
        )
    rel_parts = candidate.relative_to(resolved_root).parts
    if ".git" in rel_parts:
        raise ReleaseNotesError(
            f"Relative link {target_path!r} in {notes_file} must not reference .git internals."
        )
    if not candidate.is_file():
        raise ReleaseNotesError(
            f"Broken relative link {target_path!r} in {notes_file}: target file does not exist."
        )
    return candidate


def _split_url_parts(destination: str) -> tuple[str, str, str]:
    """Return ``(path_part, query_part, anchor_part)``."""
    if "#" in destination:
        before_hash, frag = destination.split("#", 1)
        anchor = "#" + frag
    else:
        before_hash, anchor = destination, ""
    if "?" in before_hash:
        path_part, q = before_hash.split("?", 1)
        query = "?" + q
    else:
        path_part, query = before_hash, ""
    return path_part, query, anchor


def _transform_destination(
    destination: str,
    is_image: bool,
    notes_file: Path,
    repo_root: Path,
    allowed_anchors: frozenset[str],
    check_relative_links: bool,
    repo: str | None,
    commit: str | None,
) -> str:
    if not destination:
        return destination
    lower_dest = destination.lower()
    if (
        lower_dest.startswith("http://")
        or lower_dest.startswith("https://")
        or lower_dest.startswith("mailto:")
    ):
        return destination
    if destination.startswith("#"):
        slug = destination[1:]
        if slug not in allowed_anchors:
            raise ReleaseNotesError(
                f"Broken section anchor {destination!r} in {notes_file} "
                f"(allowed: {sorted(allowed_anchors)})."
            )
        return destination
    if not check_relative_links:
        if "\\" in destination:
            raise ReleaseNotesError(
                f"Backslash path separator is not allowed in {notes_file}: {destination!r}."
            )
        if destination.startswith("/"):
            raise ReleaseNotesError(
                f"Root-absolute link {destination!r} is not allowed in {notes_file}; use a file-relative path."
            )
        return destination

    path_part, query_part, anchor_part = _split_url_parts(destination)
    if not path_part:
        return destination
    resolved_target = _resolve_relative_link(path_part, notes_file, repo_root)
    if repo is None or commit is None:
        return destination
    rel_posix = resolved_target.relative_to(repo_root.resolve()).as_posix()
    encoded_rel = urllib.parse.quote(rel_posix, safe="/-._~")
    if is_image:
        return f"https://raw.githubusercontent.com/{repo}/{commit}/{encoded_rel}{query_part}"
    return f"https://github.com/{repo}/blob/{commit}/{encoded_rel}{query_part}{anchor_part}"


def _find_matching_backtick_span(line: str, start: int) -> int:
    """Given ``line[start] == '`'``, return index just after closing run or ``-1``."""
    n = len(line)
    end_open = start
    while end_open < n and line[end_open] == "`":
        end_open += 1
    tick_len = end_open - start
    pos = end_open
    while pos < n:
        if line[pos] == "`":
            end_close = pos
            while end_close < n and line[end_close] == "`":
                end_close += 1
            if end_close - pos == tick_len:
                return end_close
            pos = end_close
        else:
            pos += 1
    return -1


def _find_matching_bracket(line: str, open_idx: int) -> int:
    """Find closing ``]`` for ``line[open_idx] == '['``, respecting code spans, escapes, and nesting."""
    n = len(line)
    depth = 1
    pos = open_idx + 1
    while pos < n:
        ch = line[pos]
        if ch == "\\" and pos + 1 < n and line[pos + 1] in _ASCII_PUNCT:
            pos += 2
            continue
        if ch == "`":
            span_end = _find_matching_backtick_span(line, pos)
            if span_end != -1:
                pos = span_end
                continue
        if ch == "[":
            depth += 1
        elif ch == "]":
            depth -= 1
            if depth == 0:
                return pos
        pos += 1
    return -1


def _find_matching_paren(line: str, open_idx: int) -> int:
    """Find closing ``)`` for inline link destination starting at ``line[open_idx] == '('``."""
    n = len(line)
    depth = 1
    pos = open_idx + 1
    in_angle = False
    while pos < n:
        ch = line[pos]
        if ch == "\\" and pos + 1 < n and line[pos + 1] in _ASCII_PUNCT:
            pos += 2
            continue
        if in_angle:
            if ch == ">":
                in_angle = False
            pos += 1
            continue
        if ch == "<" and pos == open_idx + 1:
            in_angle = True
        elif ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return pos
        pos += 1
    return -1


def _rewrite_inline_links(
    line: str,
    notes_file: Path,
    repo_root: Path,
    allowed_anchors: frozenset[str],
    check_relative_links: bool,
    repo: str | None,
    commit: str | None,
) -> str:
    """Single-pass CommonMark-aware inline link and image rewriter."""
    out: list[str] = []
    n = len(line)
    pos = 0
    while pos < n:
        ch = line[pos]
        if ch == "\\" and pos + 1 < n and line[pos + 1] in _ASCII_PUNCT:
            out.append(line[pos : pos + 2])
            pos += 2
            continue
        if ch == "`":
            span_end = _find_matching_backtick_span(line, pos)
            if span_end != -1:
                out.append(line[pos:span_end])
                pos = span_end
                continue
            out.append(ch)
            pos += 1
            continue
        is_image = ch == "!" and pos + 1 < n and line[pos + 1] == "["
        if is_image or ch == "[":
            bracket_start = pos + 1 if is_image else pos
            bracket_end = _find_matching_bracket(line, bracket_start)
            if bracket_end != -1 and bracket_end + 1 < n and line[bracket_end + 1] == "(":
                paren_end = _find_matching_paren(line, bracket_end + 1)
                if paren_end != -1:
                    raw_inner = line[bracket_end + 2 : paren_end]
                    destination, suffix = _split_destination_and_suffix(raw_inner)
                    new_dest = _transform_destination(
                        destination=destination,
                        is_image=is_image,
                        notes_file=notes_file,
                        repo_root=repo_root,
                        allowed_anchors=allowed_anchors,
                        check_relative_links=check_relative_links,
                        repo=repo,
                        commit=commit,
                    )
                    if destination != new_dest:
                        stripped_lead = raw_inner[: len(raw_inner) - len(raw_inner.lstrip(" \t"))]
                        if raw_inner[len(stripped_lead) :].startswith("<"):
                            rebuilt_inner = f"{stripped_lead}<{new_dest}>{suffix}"
                        else:
                            rebuilt_inner = f"{stripped_lead}{new_dest}{suffix}"
                    else:
                        rebuilt_inner = raw_inner
                    out.append(line[pos : bracket_end + 2])
                    out.append(rebuilt_inner)
                    out.append(")")
                    pos = paren_end + 1
                    continue
        out.append(ch)
        pos += 1
    return "".join(out)


def _rewrite_ref_def(
    line: str,
    notes_file: Path,
    repo_root: Path,
    allowed_anchors: frozenset[str],
    check_relative_links: bool,
    repo: str | None,
    commit: str | None,
) -> str | None:
    match = _REF_DEF_RE.match(line)
    if not match:
        return None
    prefix, rest = match.group(1), match.group(2)
    destination, suffix = _split_destination_and_suffix(rest)
    if not destination:
        return line
    new_dest = _transform_destination(
        destination=destination,
        is_image=False,
        notes_file=notes_file,
        repo_root=repo_root,
        allowed_anchors=allowed_anchors,
        check_relative_links=check_relative_links,
        repo=repo,
        commit=commit,
    )
    if new_dest == destination:
        return line
    if rest.lstrip(" \t").startswith("<"):
        return f"{prefix}<{new_dest}>{suffix}"
    return f"{prefix}{new_dest}{suffix}"


def _validate_and_rewrite_notes(
    notes_text: str,
    notes_file: Path,
    repo_root: Path,
    check_relative_links: bool = True,
    repo: str | None = None,
    commit: str | None = None,
) -> str:
    if not _strip_comments_and_space(notes_text):
        raise ReleaseNotesError(f"Release notes file is empty: {notes_file}")

    lines = notes_text.splitlines()
    heading_slugs: set[str] = set()

    # Pass 1: validate ATX/Setext headings with exact 1-based line numbers and collect ###-###### slugs.
    fence_char: str | None = None
    fence_len = 0
    in_indented_code = False
    prev_was_blank = True
    prev_is_paragraph = False
    non_code_indices: set[int] = set()

    for idx, line in enumerate(lines):
        line_no = idx + 1
        if fence_char is not None:
            if _is_fence_close(line, fence_char, fence_len):
                fence_char = None
                fence_len = 0
                prev_was_blank = False
                prev_is_paragraph = False
            continue

        if in_indented_code:
            if _is_indented_code(line) or not line.strip():
                prev_was_blank = not line.strip()
                prev_is_paragraph = False
                continue
            in_indented_code = False

        if not line.strip():
            prev_was_blank = True
            prev_is_paragraph = False
            continue

        opened = _match_fence_open(line)
        if opened is not None:
            fence_char, fence_len = opened
            prev_was_blank = False
            prev_is_paragraph = False
            continue

        if prev_was_blank and _is_indented_code(line):
            in_indented_code = True
            prev_was_blank = False
            prev_is_paragraph = False
            continue

        if prev_is_paragraph and _SETEXT_UNDERLINE_RE.match(line):
            raise ReleaseNotesError(
                f"Disallowed Setext H1/H2 heading in {notes_file}:{line_no}: {line.strip()!r}. "
                "Use plain paragraphs, bullet lists, or ### subheadings."
            )
        if _H1_H2_ATX_RE.match(line):
            raise ReleaseNotesError(
                f"Disallowed H1/H2 heading in {notes_file}:{line_no}: {line.strip()!r}. "
                "Use plain paragraphs, bullet lists, or ### subheadings."
            )

        non_code_indices.add(idx)
        sub_match = _H3_H6_ATX_RE.match(line)
        if sub_match:
            heading_slugs.add(_slugify_heading(sub_match.group(1)))
            prev_is_paragraph = False
        elif _LIST_ITEM_RE.match(line) or line.lstrip().startswith((">", "|", "<!--")):
            prev_is_paragraph = False
        elif _REF_DEF_RE.match(line):
            prev_is_paragraph = False
        else:
            prev_is_paragraph = True
        prev_was_blank = False

    allowed_anchors = RENDERED_ANCHORS | heading_slugs

    # Pass 2: validate and rewrite inline links, images, and reference link definitions outside code blocks.
    output_lines: list[str] = []
    for idx, line in enumerate(lines):
        if idx not in non_code_indices:
            output_lines.append(line)
            continue
        rewritten_ref = _rewrite_ref_def(
            line=line,
            notes_file=notes_file,
            repo_root=repo_root,
            allowed_anchors=allowed_anchors,
            check_relative_links=check_relative_links,
            repo=repo,
            commit=commit,
        )
        if rewritten_ref is not None:
            output_lines.append(rewritten_ref)
        else:
            output_lines.append(
                _rewrite_inline_links(
                    line=line,
                    notes_file=notes_file,
                    repo_root=repo_root,
                    allowed_anchors=allowed_anchors,
                    check_relative_links=check_relative_links,
                    repo=repo,
                    commit=commit,
                )
            )
    return "\n".join(output_lines).strip()


def validate_inputs(
    version: str,
    repo_root: Path,
    repo: str = DEFAULT_REPO,
    changelog_rel: str = "CHANGELOG.md",
    notes_dir_rel: str = "docs/releases",
    check_relative_links: bool = True,
    commit: str | None = None,
) -> tuple[str, str | None]:
    """Validate release notes and changelog entry; return ``(notes_body, compare_url)``."""
    _validate_version(version)
    _validate_repo(repo)
    if commit is not None:
        _validate_commit(commit)
    resolved_root = repo_root.resolve()
    if not resolved_root.is_dir():
        raise ReleaseNotesError(f"Repository root is not a directory: {repo_root}")

    prerelease = _is_prerelease(version)
    changelog_path = resolved_root / changelog_rel
    changelog_text = ""
    if os.path.lexists(changelog_path):
        changelog_text = _read_regular_utf8(changelog_path, resolved_root, "CHANGELOG file")
    elif not prerelease:
        raise ReleaseNotesError(f"Missing CHANGELOG file: {changelog_path}")

    ref_url: str | None = None
    if changelog_text:
        section, ref_url = _parse_changelog(changelog_text, version, repo)
        if not prerelease:
            if section is None:
                raise ReleaseNotesError(
                    f"Missing '## [{version}]' section in {changelog_path} for stable release v{version}."
                )
            if not section:
                raise ReleaseNotesError(
                    f"Empty '## [{version}]' section in {changelog_path} for stable release v{version}."
                )
            if ref_url is None:
                raise ReleaseNotesError(
                    f"Missing '[{version}]:' compare/tag reference link in {changelog_path} "
                    f"for stable release v{version}."
                )

    compare_url = ref_url if (ref_url and "/compare/" in ref_url) else None

    notes_dir = resolved_root / notes_dir_rel
    if os.path.lexists(notes_dir):
        if notes_dir.is_symlink() or not notes_dir.is_dir():
            raise ReleaseNotesError(f"Release notes directory must be a non-symlink directory: {notes_dir}")
        if not notes_dir.resolve().is_relative_to(resolved_root):
            raise ReleaseNotesError(f"Release notes directory escapes repository root: {notes_dir}")

    notes_file = notes_dir / f"v{version}.md"
    if os.path.lexists(notes_file):
        raw_notes = _read_regular_utf8(notes_file, resolved_root, "release notes file")
        notes_body = _validate_and_rewrite_notes(
            raw_notes,
            notes_file,
            resolved_root,
            check_relative_links=check_relative_links,
            repo=repo,
            commit=commit,
        )
        return notes_body, compare_url
    if prerelease:
        return (
            f"Pre-release build of Open Reunion {version}. See the full changelog for details.",
            compare_url,
        )
    raise ReleaseNotesError(
        f"Missing concise release notes file for stable release v{version}: {notes_dir_rel}/v{version}.md"
    )


def _format_runtime_table(runtime_meta_dir: Path | None, placeholder: bool) -> str:
    rows: list[str] = []
    for platform in PLATFORMS:
        if placeholder:
            runtime_version = "25.0.0+0-LTS"
            implementor = "Eclipse Adoptium"
            impl_version = "Temurin-25.0.0+0 (preview placeholder)"
            source_rev = ".:git:000000000000"
        else:
            assert runtime_meta_dir is not None
            meta_file = runtime_meta_dir / f"runtime-{platform}.json"
            if not meta_file.is_file():
                raise ReleaseNotesError(f"Missing runtime metadata file: {meta_file}")
            try:
                data = json.loads(meta_file.read_text(encoding="utf-8"))
            except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
                raise ReleaseNotesError(f"Invalid runtime metadata JSON in {meta_file}: {exc}") from exc
            if not isinstance(data, dict):
                raise ReleaseNotesError(f"Runtime metadata in {meta_file} must be a JSON object.")
            fields: dict[str, str] = {}
            for key in ("java_runtime_version", "implementor", "implementor_version", "source"):
                val = data.get(key)
                if not isinstance(val, str) or not val.strip():
                    raise ReleaseNotesError(
                        f"Incomplete runtime metadata in {meta_file}: field {key!r} must be a non-empty string."
                    )
                fields[key] = val.strip()
            runtime_version = fields["java_runtime_version"]
            implementor = fields["implementor"]
            impl_version = fields["implementor_version"]
            source_rev = fields["source"]

        if "adoptium" in implementor.lower():
            tag_version = runtime_version[:-4] if runtime_version.endswith("-LTS") else runtime_version
            tag_name = f"jdk-{tag_version}"
            encoded_tag = urllib.parse.quote(tag_name, safe="-._~")
            tag_url = f"https://github.com/adoptium/temurin25-binaries/releases/tag/{encoded_tag}"
            tag_cell = f"[`{_md_cell(tag_name)}`]({tag_url})"
        else:
            sys.stderr.write(f"Warning: Non-Adoptium runtime implementor for {platform}: {implementor!r}\n")
            tag_cell = "—"
        rows.append(
            f"| {_md_cell(platform)} | {_md_cell(implementor)} | `{_md_cell(runtime_version)}` "
            f"| `{_md_cell(impl_version)}` | `{_md_cell(source_rev)}` | {tag_cell} |"
        )
    return "\n".join(
        [
            "| Platform | `IMPLEMENTOR` | `JAVA_RUNTIME_VERSION` | `IMPLEMENTOR_VERSION` | `SOURCE` | Adoptium Tag |",
            "| --- | --- | --- | --- | --- | --- |",
            *rows,
        ]
    )


def render_release_notes(
    version: str,
    commit: str,
    repo: str,
    runtime_meta_dir: Path | None,
    repo_root: Path,
    changelog_rel: str = "CHANGELOG.md",
    notes_dir_rel: str = "docs/releases",
    placeholder_runtime_meta: bool = False,
) -> str:
    """Validate inputs and render the full GitHub Release Markdown body."""
    _validate_version(version)
    _validate_commit(commit)
    _validate_repo(repo)
    notes_body, compare_url = validate_inputs(
        version=version,
        repo_root=repo_root,
        repo=repo,
        changelog_rel=changelog_rel,
        notes_dir_rel=notes_dir_rel,
        check_relative_links=True,
        commit=commit,
    )
    runtime_table = _format_runtime_table(runtime_meta_dir, placeholder=placeholder_runtime_meta)
    changelog_posix = changelog_rel.replace("\\", "/")
    encoded_changelog = urllib.parse.quote(changelog_posix, safe="/-._~")
    changelog_url = f"https://github.com/{repo}/blob/{commit}/{encoded_changelog}"
    notices_url = f"https://github.com/{repo}/blob/{commit}/THIRD-PARTY-NOTICES.txt"
    source_tree_url = f"https://github.com/{repo}/tree/{commit}"

    changelog_line = f"Full changelog: [CHANGELOG.md]({changelog_url})"
    if compare_url:
        range_match = _COMPARE_RANGE_RE.search(compare_url)
        label = range_match.group(1) if range_match else "compare"
        changelog_line += f" · [{label}]({compare_url})"

    return "\n".join(
        [
            f"# Open Reunion {version}",
            "",
            "Open-source engine reimplementation for *Reunion* (1994). Running the game requires your own read-only copy of the original DOS release (Floppy or Official English CD); no proprietary game assets are included.",
            "",
            "## What's Changed",
            "",
            notes_body,
            "",
            changelog_line,
            "",
            "## Downloads",
            "",
            "| Platform | Bundled Java 25 Runtime | System Java 25+ Required (`no-jre`) |",
            "| --- | --- | --- |",
            f"| Windows x86-64 | `open-reunion-{version}-windows-x86_64-setup.exe` | `open-reunion-{version}-windows-x86_64-no-jre.7z` |",
            f"| macOS ARM64 | `open-reunion-{version}-macos-arm64.dmg` | `open-reunion-{version}-macos-arm64-no-jre.dmg` |",
            f"| Linux x86-64 | `open-reunion-{version}-linux-x86_64.tar.xz` | `open-reunion-{version}-linux-x86_64-no-jre.tar.xz` |",
            "",
            "Verify downloads against `SHA256SUMS.txt`.",
            "",
            "## Notes",
            "",
            "- **Java requirement:** `no-jre` packages require Java 25 or newer installed locally (ARM64 Java 25+ on Apple Silicon macOS).",
            "- **Unsigned binaries:**",
            '  - Windows: SmartScreen may prompt once ("More info" -> "Run anyway").',
            '  - macOS: Drag `Open Reunion.app` to `Applications`, then run `xattr -cr "/Applications/Open Reunion.app"` before first launch.',
            f"- **Built from commit:** `{commit}`",
            "",
            "## Source & Licensing",
            "",
            f"Open Reunion (`GPL-3.0-or-later`) source: {source_tree_url}.",
            f"Complete third-party licences, pinned upstream corresponding-source links, and the 3-year Written Offer are included in each archive's [`THIRD-PARTY-NOTICES.txt`]({notices_url}) (Section C).",
            "",
            "<details>",
            "<summary>Bundled Java 25 runtime metadata (Eclipse Temurin 25)</summary>",
            "",
            "Bundled runtime editions include Eclipse Temurin 25 (`GPL-2.0-only` with Classpath Exception). Exact build metadata is also recorded inside each bundle's `runtime/release` file:",
            "",
            runtime_table,
            "",
            "</details>",
            "",
        ]
    )


def _git_output(repo_root: Path, args: list[str], allow_missing: bool = False) -> str | None:
    try:
        proc = subprocess.run(
            ["git", "-C", str(repo_root), *args],
            capture_output=True,
            text=True,
            encoding="utf-8",
            check=False,
        )
    except OSError as exc:
        raise ReleaseNotesError(f"Failed executing git {' '.join(args)}: {exc}") from exc
    if proc.returncode != 0:
        if allow_missing:
            return None
        raise ReleaseNotesError(f"git {' '.join(args)} failed: {proc.stderr.strip()}")
    return proc.stdout


def validate_pr(
    repo_root: Path,
    repo: str = DEFAULT_REPO,
    base_sha: str | None = None,
    head_sha: str | None = None,
    changelog_rel: str = "CHANGELOG.md",
    notes_dir_rel: str = "docs/releases",
) -> int:
    """Validate ``docs/releases/`` filenames and changed/new release entries."""
    _validate_repo(repo)
    if (base_sha is None) != (head_sha is None):
        raise ReleaseNotesError("Both --base-sha and --head-sha must be provided together.")
    if base_sha is not None and head_sha is not None:
        _validate_commit(base_sha)
        _validate_commit(head_sha)

    resolved_root = repo_root.resolve()
    notes_dir = resolved_root / notes_dir_rel
    dir_versions: list[str] = []
    if os.path.lexists(notes_dir):
        if notes_dir.is_symlink() or not notes_dir.is_dir():
            raise ReleaseNotesError(f"Release notes directory must be a non-symlink directory: {notes_dir}")
        for entry in sorted(notes_dir.iterdir(), key=lambda p: p.name):
            if entry.is_symlink() or not entry.is_file():
                raise ReleaseNotesError(
                    f"Unexpected non-regular entry in {notes_dir_rel}/: {entry.name}"
                )
            match = _NOTES_FILENAME_RE.match(entry.name)
            if not match:
                raise ReleaseNotesError(
                    f"Invalid release notes filename in {notes_dir_rel}/: {entry.name!r}. "
                    "Expected 'v<SemVer>.md' (e.g. 'v1.0.1.md')."
                )
            dir_versions.append(match.group(1))

    if base_sha is None:
        for version in dir_versions:
            validate_inputs(
                version=version,
                repo_root=resolved_root,
                repo=repo,
                changelog_rel=changelog_rel,
                notes_dir_rel=notes_dir_rel,
                check_relative_links=False,
            )
        return len(dir_versions)

    assert head_sha is not None
    versions_to_validate: set[str] = set()
    diff_out = _git_output(
        resolved_root,
        ["diff", "--no-renames", "--name-status", base_sha, head_sha, "--", notes_dir_rel],
    )
    assert diff_out is not None
    notes_prefix = notes_dir_rel.replace("\\", "/").rstrip("/") + "/"
    for line in diff_out.splitlines():
        if not line.strip():
            continue
        parts = line.split("\t", 1)
        if len(parts) != 2:
            continue
        status, rel_path = parts
        if status not in ("A", "M", "T"):
            continue
        if rel_path.startswith(notes_prefix):
            name = rel_path[len(notes_prefix) :]
            match = _NOTES_FILENAME_RE.match(name)
            if not match:
                raise ReleaseNotesError(
                    f"Invalid release notes filename in PR diff: {rel_path!r}. "
                    "Expected 'v<SemVer>.md'."
                )
            versions_to_validate.add(match.group(1))

    changelog_posix = changelog_rel.replace("\\", "/")
    changelog_path = resolved_root / changelog_rel
    if os.path.lexists(changelog_path):
        current_changelog = _read_regular_utf8(changelog_path, resolved_root, "CHANGELOG file")
        current_versions = _extract_stable_changelog_versions(current_changelog)
        base_changelog = _git_output(resolved_root, ["show", f"{base_sha}:{changelog_posix}"], allow_missing=True)
        base_versions = _extract_stable_changelog_versions(base_changelog) if base_changelog else set()
        versions_to_validate.update(current_versions - base_versions)

    for version in sorted(versions_to_validate):
        validate_inputs(
            version=version,
            repo_root=resolved_root,
            repo=repo,
            changelog_rel=changelog_rel,
            notes_dir_rel=notes_dir_rel,
            check_relative_links=True,
        )
    return len(versions_to_validate)


def _write_runtime_meta(
    meta_dir: Path,
    platform: str,
    runtime_version: str | None = "25.0.5.1+2-LTS",
    implementor: str | None = "Eclipse Adoptium",
    impl_version: str | None = "Temurin-25.0.5.1+2",
    source: str | None = ".:git:abcdef012345",
) -> None:
    meta_dir.mkdir(parents=True, exist_ok=True)
    payload = {
        "platform": platform,
        "java_runtime_version": runtime_version,
        "implementor": implementor,
        "implementor_version": impl_version,
        "source": source,
    }
    (meta_dir / f"runtime-{platform}.json").write_text(json.dumps(payload), encoding="utf-8")


def _expect_error(fn, substr: str) -> None:
    try:
        fn()
    except ReleaseNotesError as exc:
        if substr not in str(exc):
            raise AssertionError(f"Expected error containing {substr!r}, got {str(exc)!r}") from exc
        return
    raise AssertionError(f"Expected ReleaseNotesError containing {substr!r}, but call succeeded")


def run_self_test() -> None:
    """Exercise validation, link rewriting, CommonMark edge cases, runtime metadata, and PR checks."""
    commit = "0123456789abcdef0123456789abcdef01234567"
    repo = DEFAULT_REPO

    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp) / "repo"
        (root / "docs" / "releases").mkdir(parents=True)
        (root / "docs" / "features.md").write_text("# Features\n", encoding="utf-8")
        (root / "docs" / "my guide (1).md").write_text("# Guide\n", encoding="utf-8")
        (root / "docs" / "preview.png").write_bytes(b"png")
        (root / ".git").mkdir()
        (root / ".git" / "config").write_text("[core]\n", encoding="utf-8")

        valid_changelog = "\n".join(
            [
                "# Changelog",
                "",
                "## [Unreleased]",
                "",
                "## [1.0.1] - 2027-01-03",
                "",
                "### Fixed",
                "",
                "- Fixed defensive space combat roster collection.",
                "",
                "[Unreleased]: https://github.com/open-reunion/open-reunion/compare/v1.0.1...HEAD",
                "[1.0.1]: https://github.com/open-reunion/open-reunion/compare/v1.0.0...v1.0.1",
                "",
            ]
        )
        (root / "CHANGELOG.md").write_text(valid_changelog, encoding="utf-8")

        valid_notes = "\n".join(
            [
                "",
                "Bugfix release improving defensive space combat reliability.",
                "",
                "### Highlights & Details",
                "",
                "- Fixed a roster bug; see [`docs/features.md`](../features.md#details) and [Fix [1.0]](../features.md).",
                "- Balanced parens and spaces: [guide](../my%20guide%20(1).md) and ![preview](../preview.png).",
                "- Reference link: [features][feat-ref].",
                "- External [link](https://example.com) and anchors [here](#notes), [sub](#highlights--details).",
                "- Inline ``a ` b`` and `[code](nonexistent.md)` stay verbatim.",
                "```markdown",
                "# Ignored H1 inside fence",
                "[ignored](missing.md)",
                "```text",
                "# Still inside fence",
                "```",
                "",
                "    # 4-space indented code",
                "    arr[idx](missing.md)",
                "",
                "[feat-ref]: ../features.md",
                "",
            ]
        )
        (root / "docs" / "releases" / "v1.0.1.md").write_text(valid_notes, encoding="utf-8")

        meta_dir = Path(tmp) / "runtime-meta"
        for plat in PLATFORMS:
            _write_runtime_meta(meta_dir, plat)

        validate_inputs("1.0.1", root, repo=repo)
        rendered = render_release_notes("1.0.1", commit, repo, meta_dir, root)
        assert "# Open Reunion 1.0.1" in rendered
        assert "## What's Changed" in rendered
        assert f"[`docs/features.md`](https://github.com/{repo}/blob/{commit}/docs/features.md#details)" in rendered
        assert f"[Fix [1.0]](https://github.com/{repo}/blob/{commit}/docs/features.md)" in rendered
        assert f"[guide](https://github.com/{repo}/blob/{commit}/docs/my%20guide%20%281%29.md)" in rendered
        assert f"![preview](https://raw.githubusercontent.com/{repo}/{commit}/docs/preview.png)" in rendered
        assert f"[feat-ref]: https://github.com/{repo}/blob/{commit}/docs/features.md" in rendered
        assert "https://example.com" in rendered
        assert "[here](#notes)" in rendered
        assert "[sub](#highlights--details)" in rendered
        assert "``a ` b``" in rendered
        assert "`[code](nonexistent.md)`" in rendered
        assert "# Ignored H1 inside fence" in rendered
        assert "# Still inside fence" in rendered
        assert "arr[idx](missing.md)" in rendered
        assert (
            f"Full changelog: [CHANGELOG.md](https://github.com/{repo}/blob/{commit}/CHANGELOG.md) "
            f"· [v1.0.0...v1.0.1](https://github.com/{repo}/compare/v1.0.0...v1.0.1)"
        ) in rendered
        assert "## Source & Licensing" in rendered
        assert f"https://github.com/{repo}/tree/{commit}" in rendered
        assert f"https://github.com/{repo}/blob/{commit}/THIRD-PARTY-NOTICES.txt" in rendered
        assert "<details>" in rendered
        assert "<summary>Bundled Java 25 runtime metadata (Eclipse Temurin 25)</summary>" in rendered
        assert "GPL-2.0-only" in rendered
        assert "https://github.com/adoptium/temurin25-binaries/releases/tag/jdk-25.0.5.1%2B2" in rendered
        assert "logback-classic-" not in rendered
        assert "openal-soft/tree/" not in rendered
        assert "jlayer-gdx" not in rendered
        assert "jorbis-" not in rendered
        assert "Nuked-OPL3" not in rendered

        # Placeholder preview mode works without runtime metadata JSON files.
        preview = render_release_notes("1.0.1", commit, repo, None, root, placeholder_runtime_meta=True)
        assert "preview placeholder" in preview

        # Non-Adoptium runtime metadata falls back cleanly and escapes Markdown cells.
        alt_meta = Path(tmp) / "alt-meta"
        for plat in PLATFORMS:
            _write_runtime_meta(
                alt_meta,
                plat,
                runtime_version="25.0.6+1",
                implementor="Custom|JDK`[1]",
                impl_version="Custom-25",
                source=".:git:1234",
            )
        stderr_buf = io.StringIO()
        with contextlib.redirect_stderr(stderr_buf):
            alt_rendered = render_release_notes("1.0.1", commit, repo, alt_meta, root)
        assert "Custom\\|JDK\\`\\[1\\]" in alt_rendered
        assert "| — |" in alt_rendered
        assert "Non-Adoptium runtime implementor" in stderr_buf.getvalue()

        # Runtime metadata rejects null fields, non-object JSON, malformed JSON, and missing files.
        null_meta = Path(tmp) / "null-meta"
        for plat in PLATFORMS:
            _write_runtime_meta(null_meta, plat, source=None)
        _expect_error(
            lambda: render_release_notes("1.0.1", commit, repo, null_meta, root),
            "must be a non-empty string",
        )
        list_meta = Path(tmp) / "list-meta"
        list_meta.mkdir()
        for plat in PLATFORMS:
            (list_meta / f"runtime-{plat}.json").write_text("[]", encoding="utf-8")
        _expect_error(
            lambda: render_release_notes("1.0.1", commit, repo, list_meta, root),
            "must be a JSON object",
        )
        bad_json_meta = Path(tmp) / "bad-json-meta"
        bad_json_meta.mkdir()
        (bad_json_meta / "runtime-linux-x86_64.json").write_text("{broken", encoding="utf-8")
        _expect_error(
            lambda: render_release_notes("1.0.1", commit, repo, bad_json_meta, root),
            "Invalid runtime metadata JSON",
        )
        missing_meta = Path(tmp) / "missing-meta"
        _write_runtime_meta(missing_meta, "linux-x86_64")
        _expect_error(
            lambda: render_release_notes("1.0.1", commit, repo, missing_meta, root),
            "Missing runtime metadata file",
        )

        # Inline backtick-link pointing outside repo MUST fail closed (no bypass!).
        notes_path = root / "docs" / "releases" / "v1.0.1.md"
        notes_path.write_text("See [`evil`](../../../etc/passwd).\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "escapes repository root")

        # Repo-root-relative links are rejected (must be file-relative).
        notes_path.write_text("See [f](docs/features.md).\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Broken relative link")

        # Reference link to missing target fails closed.
        notes_path.write_text("[a][b]\n\n[b]: ../nope.md\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Broken relative link")

        # Unknown bare anchor fails closed.
        notes_path.write_text("See [x](#does-not-exist).\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Broken section anchor")

        # Backslash path separator and .git reference fail closed.
        notes_path.write_text("See [x](..\\features.md).\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Backslash path separator")
        notes_path.write_text("See [x](../../.git/config).\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), ".git internals")

        # Inline triple backticks at line start must NOT silence H1/H2 validation below them.
        notes_path.write_text("\n\n```inline```\n# Forbidden H1\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), ":4:")

        # Setext H1 and H2 fail closed.
        notes_path.write_text("Heading\n===\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Disallowed Setext")
        notes_path.write_text("Heading\n---\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Disallowed Setext")

        # UTF-8 BOM fails closed.
        notes_path.write_text("\ufeff- Note.\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "UTF-8 BOM")

        # Comment-only notes file fails closed.
        notes_path.write_text("<!-- only comment -->\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "empty")

        # Root-absolute link fails closed.
        notes_path.write_text("See [x](/etc/passwd).\n", encoding="utf-8")
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Root-absolute link")

        # Broken symlink and escaping symlink fail closed (even for prereleases!).
        outside_file = Path(tmp) / "outside.md"
        outside_file.write_text("- Outside.\n", encoding="utf-8")
        sym_notes = root / "docs" / "releases" / "v1.0.1-rc9.md"
        sym_notes.symlink_to(outside_file)
        _expect_error(lambda: validate_inputs("1.0.1-rc9", root, repo=repo), "symlink")
        sym_notes.unlink()
        sym_notes.symlink_to(Path(tmp) / "missing-target.md")
        _expect_error(lambda: validate_inputs("1.0.1-rc9", root, repo=repo), "symlink")
        sym_notes.unlink()

        # CHANGELOG edge cases: empty final section before footer refs, duplicates, bad/missing ref.
        (root / "docs" / "releases" / "v1.0.1.md").write_text("- OK.\n", encoding="utf-8")
        (root / "CHANGELOG.md").write_text(
            "# Changelog\n\n## [1.0.1] - 2027-01-03\n\n"
            "[1.0.1]: https://github.com/open-reunion/open-reunion/compare/v1.0.0...v1.0.1\n",
            encoding="utf-8",
        )
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Empty '## [1.0.1]'")

        (root / "CHANGELOG.md").write_text(
            "# Changelog\n\n## [1.0.1] - 2027-01-03\n\n- A.\n\n## [1.0.1] - 2027-01-03\n\n- B.\n"
            "[1.0.1]: https://github.com/open-reunion/open-reunion/compare/v1.0.0...v1.0.1\n",
            encoding="utf-8",
        )
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Duplicate '## [1.0.1]'")

        (root / "CHANGELOG.md").write_text(
            "# Changelog\n\n## [1.0.1] - 2027-01-03\n\n- A.\n\n"
            "[1.0.1]: https://github.com/other/repo/compare/v1.0.0...v1.0.1\n",
            encoding="utf-8",
        )
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Invalid CHANGELOG.md reference URL")

        (root / "CHANGELOG.md").write_text(
            "# Changelog\n\n## [1.0.1] - 2027-01-03\n\n- A.\n\n"
            "[1.0.1]: https://github.com/open-reunion/open-reunion/compare/v1.0.0...v1.0.0\n",
            encoding="utf-8",
        )
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Invalid CHANGELOG.md reference URL")

        (root / "CHANGELOG.md").write_text(
            "# Changelog\n\n## [1.0.1] - 2027-01-03\n\n- A.\n",
            encoding="utf-8",
        )
        _expect_error(lambda: validate_inputs("1.0.1", root, repo=repo), "Missing '[1.0.1]:'")

        # Prerelease fallback works without notes or CHANGELOG section.
        pre_rendered = render_release_notes("1.0.2-rc1", commit, repo, meta_dir, root)
        assert "Pre-release build of Open Reunion 1.0.2-rc1." in pre_rendered
        assert f"Full changelog: [CHANGELOG.md](https://github.com/{repo}/blob/{commit}/CHANGELOG.md)" in pre_rendered

        # Prerelease with notes file uses it and validates it.
        (root / "docs" / "releases" / "v1.0.2-rc2.md").write_text("- Release candidate note.\n", encoding="utf-8")
        pre_notes = render_release_notes("1.0.2-rc2", commit, repo, meta_dir, root)
        assert "- Release candidate note." in pre_notes

        # Invalid SemVer, commit SHA, and repo strings fail closed.
        _expect_error(lambda: validate_inputs("v1.0.1", root, repo=repo), "Invalid version")
        _expect_error(lambda: render_release_notes("1.0.1", "abc", repo, meta_dir, root), "Invalid commit SHA")
        _expect_error(lambda: render_release_notes("1.0.1", commit, "badrepo", meta_dir, root), "Invalid repository")

        # validate-pr checks in a temporary Git repo.
        git_repo = Path(tmp) / "gitrepo"
        (git_repo / "docs" / "releases").mkdir(parents=True)
        (git_repo / "docs" / "features.md").write_text("# Features\n", encoding="utf-8")
        (git_repo / "CHANGELOG.md").write_text(
            "# Changelog\n\n## [1.0.0] - 2026-12-31\n\n- Initial.\n\n"
            "[1.0.0]: https://github.com/open-reunion/open-reunion/releases/tag/v1.0.0\n",
            encoding="utf-8",
        )
        for cmd in (
            ["init"],
            ["config", "user.email", "test@example.com"],
            ["config", "user.name", "Test"],
            ["add", "."],
            ["commit", "-m", "base"],
        ):
            _git_output(git_repo, cmd)
        base_sha = (_git_output(git_repo, ["rev-parse", "HEAD"]) or "").strip()

        # Bad filename in docs/releases/ fails closed.
        (git_repo / "docs" / "releases" / "1.0.1.md").write_text("- Typo.\n", encoding="utf-8")
        _expect_error(
            lambda: validate_pr(git_repo, repo=repo, base_sha=base_sha, head_sha=base_sha),
            "Invalid release notes filename",
        )
        (git_repo / "docs" / "releases" / "1.0.1.md").unlink()

        # Adding ## [1.0.1] in CHANGELOG.md without docs/releases/v1.0.1.md fails closed.
        (git_repo / "CHANGELOG.md").write_text(
            valid_changelog, encoding="utf-8"
        )
        _git_output(git_repo, ["add", "CHANGELOG.md"])
        _git_output(git_repo, ["commit", "-m", "changelog only"])
        head_bad = (_git_output(git_repo, ["rev-parse", "HEAD"]) or "").strip()
        _expect_error(
            lambda: validate_pr(git_repo, repo=repo, base_sha=base_sha, head_sha=head_bad),
            "Missing concise release notes file",
        )

        # Adding valid docs/releases/v1.0.1.md passes both PR mode and repo-wide structural mode.
        (git_repo / "docs" / "releases" / "v1.0.1.md").write_text(
            "- Fixed roster collection; see [features](../features.md).\n", encoding="utf-8"
        )
        _git_output(git_repo, ["add", "docs/releases/v1.0.1.md"])
        _git_output(git_repo, ["commit", "-m", "add notes"])
        head_ok = (_git_output(git_repo, ["rev-parse", "HEAD"]) or "").strip()
        assert validate_pr(git_repo, repo=repo, base_sha=base_sha, head_sha=head_ok) == 1
        assert validate_pr(git_repo, repo=repo) == 1

    print("release_notes.py self-test OK")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Validate and render concise Open Reunion GitHub Release notes.")
    subparsers = parser.add_subparsers(dest="command", required=True)

    validate_cmd = subparsers.add_parser("validate", help="Validate concise release notes and CHANGELOG.md entry.")
    validate_cmd.add_argument("--version", required=True, help="Release version without leading 'v'.")
    validate_cmd.add_argument("--repo", default=DEFAULT_REPO, help="GitHub repository slug ('owner/name').")
    validate_cmd.add_argument("--repo-root", default=".", help="Path to repository root.")
    validate_cmd.add_argument("--changelog", default="CHANGELOG.md", help="Relative path to CHANGELOG.md.")
    validate_cmd.add_argument("--notes-dir", default="docs/releases", help="Relative directory for release notes.")

    validate_pr_cmd = subparsers.add_parser(
        "validate-pr", help="Validate docs/releases/ filenames and changed/new release entries."
    )
    validate_pr_cmd.add_argument("--repo", default=DEFAULT_REPO, help="GitHub repository slug ('owner/name').")
    validate_pr_cmd.add_argument("--repo-root", default=".", help="Path to repository root.")
    validate_pr_cmd.add_argument("--base-sha", default=None, help="PR base commit SHA (40 hex).")
    validate_pr_cmd.add_argument("--head-sha", default=None, help="PR head commit SHA (40 hex).")
    validate_pr_cmd.add_argument("--changelog", default="CHANGELOG.md", help="Relative path to CHANGELOG.md.")
    validate_pr_cmd.add_argument("--notes-dir", default="docs/releases", help="Relative directory for release notes.")

    render_cmd = subparsers.add_parser("render", help="Render full GitHub Release Markdown body.")
    render_cmd.add_argument("--version", required=True, help="Release version without leading 'v'.")
    render_cmd.add_argument("--commit", required=True, help="40-character lowercase Git commit SHA.")
    render_cmd.add_argument("--repo", default=DEFAULT_REPO, help="GitHub repository slug ('owner/name').")
    meta_group = render_cmd.add_mutually_exclusive_group(required=True)
    meta_group.add_argument("--runtime-meta-dir", help="Directory holding runtime-<platform>.json files.")
    meta_group.add_argument(
        "--placeholder-runtime-meta",
        action="store_true",
        help="Use placeholder Temurin metadata for local preview only (never used in release CI).",
    )
    render_cmd.add_argument("--output", required=True, help="Output Markdown path, or '-' for stdout.")
    render_cmd.add_argument("--repo-root", default=".", help="Path to repository root.")
    render_cmd.add_argument("--changelog", default="CHANGELOG.md", help="Relative path to CHANGELOG.md.")
    render_cmd.add_argument("--notes-dir", default="docs/releases", help="Relative directory for release notes.")

    subparsers.add_parser("self-test", help="Run built-in unit checks.")

    args = parser.parse_args(argv)
    try:
        if args.command == "self-test":
            run_self_test()
            return 0
        if args.command == "validate":
            validate_inputs(
                version=args.version,
                repo_root=Path(args.repo_root),
                repo=args.repo,
                changelog_rel=args.changelog,
                notes_dir_rel=args.notes_dir,
            )
            print(f"Release notes validated for Open Reunion {args.version}.")
            return 0
        if args.command == "validate-pr":
            count = validate_pr(
                repo_root=Path(args.repo_root),
                repo=args.repo,
                base_sha=args.base_sha,
                head_sha=args.head_sha,
                changelog_rel=args.changelog,
                notes_dir_rel=args.notes_dir,
            )
            print(f"Release notes PR check passed ({count} version(s) validated).")
            return 0
        if args.command == "render":
            rendered = render_release_notes(
                version=args.version,
                commit=args.commit,
                repo=args.repo,
                runtime_meta_dir=Path(args.runtime_meta_dir) if args.runtime_meta_dir else None,
                repo_root=Path(args.repo_root),
                changelog_rel=args.changelog,
                notes_dir_rel=args.notes_dir,
                placeholder_runtime_meta=args.placeholder_runtime_meta,
            )
            if args.output == "-":
                sys.stdout.write(rendered)
                print(f"Rendered release notes preview for Open Reunion {args.version}.", file=sys.stderr)
            else:
                out_path = Path(args.output)
                out_path.parent.mkdir(parents=True, exist_ok=True)
                with open(out_path, "w", encoding="utf-8", newline="\n") as fh:
                    fh.write(rendered)
                print(f"Rendered release notes for Open Reunion {args.version} to {out_path}.")
            return 0
    except ReleaseNotesError as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
