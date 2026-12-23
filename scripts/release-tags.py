#!/usr/bin/env python3
"""Resolve semver-aware GHCR image tags for Illuc releases.

Rules:
- Git release tags must match vX.Y.Z or vX.Y.Z-prerelease (no leading zeros, no '+' metadata).
- Container tags use numeric versions without the leading 'v' (for example :1.2.0 or :0.1.0).
- Prereleases (tag suffix or GitHub prerelease flag) publish only their exact tag
  and never move floating tags or publish stable update metadata (illuc-version.json).
- Stable releases publish:
  - exact tag :<major>.<minor>.<patch>
  - :<major>.<minor> if no higher published stable patch exists in the same minor line
  - :<major> (including :0 for 0.x releases) if no higher published stable release exists in the same major line
  - :latest if no higher published stable release exists overall
- Only completed, published stable releases (not draft, not prerelease, non-empty published_at,
  and an uploaded illuc-version.json asset) count as existing releases that can block floating
  tag promotion, so failed or unpublished release records never block promotion.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Iterable

SEMVER_TAG_RE = re.compile(
    r"^v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)"
    r"(?:-((?:0|[1-9][0-9]*|[0-9]*[A-Za-z-][0-9A-Za-z-]*)"
    r"(?:\.(?:0|[1-9][0-9]*|[0-9]*[A-Za-z-][0-9A-Za-z-]*))*))?$"
)


@dataclass(frozen=True)
class ParsedVersion:
    major: int
    minor: int
    patch: int
    prerelease: str | None

    @property
    def numeric(self) -> str:
        base = f"{self.major}.{self.minor}.{self.patch}"
        return f"{base}-{self.prerelease}" if self.prerelease else base

    @property
    def core_tuple(self) -> tuple[int, int, int]:
        return (self.major, self.minor, self.patch)


def parse_semver_tag(tag: str) -> ParsedVersion:
    match = SEMVER_TAG_RE.fullmatch(tag.strip())
    if not match:
        raise ValueError(
            f"Release tag {tag!r} must match vX.Y.Z or vX.Y.Z-prerelease without leading zeros."
        )
    return ParsedVersion(
        major=int(match.group(1)),
        minor=int(match.group(2)),
        patch=int(match.group(3)),
        prerelease=match.group(4),
    )


def flatten_releases(raw: Any) -> list[dict[str, Any]]:
    if raw is None:
        return []
    if not isinstance(raw, list):
        raise ValueError("Existing releases JSON must be a JSON array.")
    items: list[dict[str, Any]] = []
    for entry in raw:
        if isinstance(entry, list):
            for sub in entry:
                if isinstance(sub, dict):
                    items.append(sub)
        elif isinstance(entry, dict):
            items.append(entry)
    return items


VERSION_ASSET_NAME = "illuc-version.json"


def has_published_version_asset(release: dict[str, Any]) -> bool:
    assets = release.get("assets")
    if not isinstance(assets, list):
        return False
    for asset in assets:
        if not isinstance(asset, dict):
            continue
        if asset.get("name") != VERSION_ASSET_NAME:
            continue
        state = asset.get("state")
        if state is None or (isinstance(state, str) and state.strip().lower() == "uploaded"):
            return True
    return False


def collect_stable_versions(releases: Iterable[dict[str, Any]]) -> set[tuple[int, int, int]]:
    stable: set[tuple[int, int, int]] = set()
    for release in releases:
        if release.get("draft") or release.get("prerelease"):
            continue
        published_at = release.get("published_at")
        if not isinstance(published_at, str) or not published_at.strip():
            continue
        if not has_published_version_asset(release):
            continue
        tag_name = release.get("tag_name")
        if not isinstance(tag_name, str):
            continue
        try:
            parsed = parse_semver_tag(tag_name)
        except ValueError:
            continue
        if parsed.prerelease is not None:
            continue
        stable.add(parsed.core_tuple)
    return stable


def resolve_release_plan(
    tag: str,
    prerelease_flag: bool,
    existing_releases: Iterable[dict[str, Any]],
    image_repo: str | None = None,
) -> dict[str, Any]:
    parsed = parse_semver_tag(tag)
    is_prerelease = prerelease_flag or (parsed.prerelease is not None)
    exact_tag = parsed.numeric

    floating_tags: list[str] = []
    if not is_prerelease:
        stable_versions = collect_stable_versions(existing_releases)
        current = parsed.core_tuple

        has_newer_patch = any(
            m == parsed.major and n == parsed.minor and p > parsed.patch
            for (m, n, p) in stable_versions
        )
        if not has_newer_patch:
            floating_tags.append(f"{parsed.major}.{parsed.minor}")

        has_newer_in_major = any(
            m == parsed.major and (n, p) > (parsed.minor, parsed.patch)
            for (m, n, p) in stable_versions
        )
        if not has_newer_in_major:
            floating_tags.append(str(parsed.major))

        has_newer_overall = any(v > current for v in stable_versions)
        if not has_newer_overall:
            floating_tags.append("latest")

    plan: dict[str, Any] = {
        "tag": tag.strip(),
        "version": exact_tag,
        "exact_tag": exact_tag,
        "floating_tags": floating_tags,
        "all_tags": [exact_tag, *floating_tags],
        "is_prerelease": is_prerelease,
        "publish_version_metadata": not is_prerelease,
    }
    if image_repo:
        normalized_repo = image_repo.strip().lower()
        plan["image_repo"] = normalized_repo
        plan["exact_image"] = f"{normalized_repo}:{exact_tag}"
        plan["floating_images"] = [f"{normalized_repo}:{t}" for t in floating_tags]
    return plan


def parse_bool(value: str) -> bool:
    lowered = value.strip().lower()
    if lowered in {"true", "1", "yes"}:
        return True
    if lowered in {"false", "0", "no", ""}:
        return False
    raise argparse.ArgumentTypeError(f"Invalid boolean value: {value!r}")


def write_github_output(path: Path, plan: dict[str, Any]) -> None:
    lines = [
        f"version={plan['version']}",
        f"exact_tag={plan['exact_tag']}",
        f"floating_tags={' '.join(plan['floating_tags'])}",
        f"is_prerelease={'true' if plan['is_prerelease'] else 'false'}",
        f"publish_version_metadata={'true' if plan['publish_version_metadata'] else 'false'}",
    ]
    if "image_repo" in plan:
        lines.append(f"image_repo={plan['image_repo']}")
        lines.append(f"exact_image={plan['exact_image']}")
    with path.open("a", encoding="utf-8") as fh:
        for line in lines:
            fh.write(line + "\n")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Resolve GHCR release tags for Illuc.")
    parser.add_argument("--tag", required=True, help="Git release tag (for example v1.2.0)")
    parser.add_argument(
        "--prerelease",
        type=parse_bool,
        default=False,
        help="Whether the GitHub release is marked as a prerelease (true/false)",
    )
    parser.add_argument(
        "--existing-releases-json",
        type=Path,
        help="Path to JSON file containing existing GitHub releases (array or slurped pages)",
    )
    parser.add_argument(
        "--image-repo",
        help="Container image repository (for example ghcr.io/bpcosta1/illuc)",
    )
    parser.add_argument(
        "--github-output",
        type=Path,
        help="Optional GITHUB_OUTPUT file path to append resolved outputs",
    )
    args = parser.parse_args(argv)

    existing: list[dict[str, Any]] = []
    if args.existing_releases_json:
        raw = json.loads(args.existing_releases_json.read_text(encoding="utf-8"))
        existing = flatten_releases(raw)

    try:
        plan = resolve_release_plan(
            tag=args.tag,
            prerelease_flag=args.prerelease,
            existing_releases=existing,
            image_repo=args.image_repo,
        )
    except ValueError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1

    if args.github_output:
        write_github_output(args.github_output, plan)

    print(json.dumps(plan, separators=(",", ":")))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
