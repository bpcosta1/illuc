#!/usr/bin/env python3
"""Unit tests for semver-aware GHCR release tag resolution."""

from __future__ import annotations

import importlib.util
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT_PATH = Path(__file__).resolve().parent / "release-tags.py"
SPEC = importlib.util.spec_from_file_location("release_tags", SCRIPT_PATH)
assert SPEC and SPEC.loader
release_tags = importlib.util.module_from_spec(SPEC)
sys.modules["release_tags"] = release_tags
SPEC.loader.exec_module(release_tags)


def make_release(
    tag_name: str,
    *,
    draft: bool = False,
    prerelease: bool = False,
    published_at: str | None = "2026-12-20T10:00:00Z",
    has_version_asset: bool = True,
    asset_state: str | None = "uploaded",
) -> dict:
    assets = [{"name": "docker-compose.yaml", "state": "uploaded"}]
    if has_version_asset:
        asset: dict = {"name": "illuc-version.json"}
        if asset_state is not None:
            asset["state"] = asset_state
        assets.append(asset)
    return {
        "tag_name": tag_name,
        "draft": draft,
        "prerelease": prerelease,
        "published_at": published_at,
        "assets": assets,
    }


class ReleaseTagsTest(unittest.TestCase):
    def test_first_pre_1_0_release_publishes_major_zero_minor_and_latest(self) -> None:
        plan = release_tags.resolve_release_plan("v0.1.0", False, [])
        self.assertEqual(plan["version"], "0.1.0")
        self.assertEqual(plan["floating_tags"], ["0.1", "0", "latest"])
        self.assertEqual(plan["all_tags"], ["0.1.0", "0.1", "0", "latest"])
        self.assertFalse(plan["is_prerelease"])
        self.assertTrue(plan["publish_version_metadata"])

    def test_pre_1_0_patch_advances_minor_major_zero_and_latest(self) -> None:
        existing = [
            make_release("v0.1.0"),
            make_release("v0.1.1"),
            make_release("v0.1.2", has_version_asset=False),
        ]
        plan = release_tags.resolve_release_plan("v0.1.2", False, existing)
        self.assertEqual(plan["floating_tags"], ["0.1", "0", "latest"])

    def test_pre_1_0_maintenance_patch_does_not_roll_back_zero_or_latest(self) -> None:
        existing = [
            make_release("v0.1.2"),
            make_release("v0.2.0"),
            make_release("v0.1.3", has_version_asset=False),
        ]
        plan = release_tags.resolve_release_plan("v0.1.3", False, existing)
        self.assertEqual(plan["exact_tag"], "0.1.3")
        self.assertEqual(plan["floating_tags"], ["0.1"])
        self.assertTrue(plan["publish_version_metadata"])

    def test_pre_1_0_maintenance_after_1_0_moves_minor_and_zero_but_not_latest(self) -> None:
        existing = [
            make_release("v0.2.0"),
            make_release("v1.0.0"),
            make_release("v0.2.1", has_version_asset=False),
        ]
        plan = release_tags.resolve_release_plan("v0.2.1", False, existing)
        self.assertEqual(plan["exact_tag"], "0.2.1")
        self.assertEqual(plan["floating_tags"], ["0.2", "0"])
        self.assertTrue(plan["publish_version_metadata"])

    def test_first_1_0_release_enables_major_one_channel_and_advances_latest(self) -> None:
        existing = [
            make_release("v0.2.0"),
            make_release("v0.9.5"),
            make_release("v1.0.0", has_version_asset=False),
        ]
        plan = release_tags.resolve_release_plan("v1.0.0", False, existing)
        self.assertEqual(plan["floating_tags"], ["1.0", "1", "latest"])

    def test_standard_1_2_0_release_floats_minor_major_and_latest(self) -> None:
        existing = [make_release("v1.0.0"), make_release("v1.1.4"), make_release("v1.2.0")]
        plan = release_tags.resolve_release_plan("v1.2.0", False, existing)
        self.assertEqual(plan["all_tags"], ["1.2.0", "1.2", "1", "latest"])
        self.assertTrue(plan["publish_version_metadata"])

    def test_older_minor_maintenance_release_never_rolls_back_major_or_latest(self) -> None:
        existing = [make_release("v1.1.0"), make_release("v1.2.0"), make_release("v1.1.9")]
        plan = release_tags.resolve_release_plan("v1.1.9", False, existing)
        self.assertEqual(plan["exact_tag"], "1.1.9")
        self.assertEqual(plan["floating_tags"], ["1.1"])

    def test_older_patch_never_rolls_back_minor_major_or_latest(self) -> None:
        existing = [make_release("v1.2.0"), make_release("v1.2.1")]
        plan = release_tags.resolve_release_plan("v1.2.0", False, existing)
        self.assertEqual(plan["exact_tag"], "1.2.0")
        self.assertEqual(plan["floating_tags"], [])

    def test_older_major_maintenance_release_moves_major_and_minor_but_not_latest(self) -> None:
        existing = [
            make_release("v1.2.0"),
            make_release("v2.0.0"),
            make_release("v1.2.1"),
        ]
        plan = release_tags.resolve_release_plan("v1.2.1", False, existing)
        self.assertEqual(plan["floating_tags"], ["1.2", "1"])

    def test_older_major_and_older_minor_moves_only_its_minor(self) -> None:
        existing = [
            make_release("v1.1.0"),
            make_release("v1.2.0"),
            make_release("v2.0.0"),
            make_release("v1.1.1"),
        ]
        plan = release_tags.resolve_release_plan("v1.1.1", False, existing)
        self.assertEqual(plan["floating_tags"], ["1.1"])

    def test_prerelease_tag_suffix_never_floats_or_publishes_metadata(self) -> None:
        existing = [make_release("v1.2.0")]
        plan = release_tags.resolve_release_plan("v1.3.0-rc.1", False, existing)
        self.assertEqual(plan["exact_tag"], "1.3.0-rc.1")
        self.assertEqual(plan["floating_tags"], [])
        self.assertTrue(plan["is_prerelease"])
        self.assertFalse(plan["publish_version_metadata"])

    def test_github_prerelease_flag_prevents_floating_even_without_suffix(self) -> None:
        plan = release_tags.resolve_release_plan("v1.3.0", True, [make_release("v1.2.0")])
        self.assertEqual(plan["exact_tag"], "1.3.0")
        self.assertEqual(plan["floating_tags"], [])
        self.assertTrue(plan["is_prerelease"])
        self.assertFalse(plan["publish_version_metadata"])

    def test_existing_drafts_prereleases_failed_and_unpublished_releases_are_ignored(self) -> None:
        existing = [
            make_release("v2.0.0", draft=True),
            make_release("v2.0.0-rc.1", prerelease=True),
            make_release("v9.9.9", prerelease=True),
            make_release("v3.0.0-alpha.1", prerelease=False),
            make_release("v1.9.0", published_at=None),
            make_release("v1.8.0", published_at="   "),
            make_release("v1.7.0", has_version_asset=False),
            make_release("v1.6.0", asset_state="starter"),
            make_release("nightly"),
            make_release("v1.1.0"),
            make_release("v1.2.0"),
        ]
        plan = release_tags.resolve_release_plan("v1.2.0", False, existing)
        self.assertEqual(plan["floating_tags"], ["1.2", "1", "latest"])

    def test_failed_higher_0_x_release_does_not_block_0_x_promotion(self) -> None:
        existing = [
            make_release("v0.1.0"),
            make_release("v0.2.0", has_version_asset=False),
            make_release("v0.1.1", has_version_asset=False),
        ]
        plan = release_tags.resolve_release_plan("v0.1.1", False, existing)
        self.assertEqual(plan["floating_tags"], ["0.1", "0", "latest"])

    def test_rejects_invalid_tags(self) -> None:
        for invalid in [
            "1.2.0",
            "v1.2",
            "v01.2.0",
            "v1.02.0",
            "v1.2.03",
            "v1.2.0+build.1",
            "v1.2.0_beta",
            "v1.2.0;rm -rf /",
        ]:
            with self.subTest(invalid=invalid):
                with self.assertRaises(ValueError):
                    release_tags.parse_semver_tag(invalid)

    def test_cli_handles_slurped_paginated_json_and_github_output(self) -> None:
        slurped = [
            [make_release("v1.0.0"), make_release("v1.1.0")],
            [make_release("v1.2.0")],
        ]
        with tempfile.TemporaryDirectory(prefix="illuc-tag-test-") as tmpdir:
            releases_file = Path(tmpdir) / "releases.json"
            output_file = Path(tmpdir) / "github_output.txt"
            releases_file.write_text(json.dumps(slurped), encoding="utf-8")

            proc = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPT_PATH),
                    "--tag",
                    "v1.2.0",
                    "--prerelease",
                    "false",
                    "--existing-releases-json",
                    str(releases_file),
                    "--image-repo",
                    "ghcr.io/BpCosta1/Illuc",
                    "--github-output",
                    str(output_file),
                ],
                check=True,
                capture_output=True,
                text=True,
            )
            payload = json.loads(proc.stdout)
            self.assertEqual(payload["image_repo"], "ghcr.io/bpcosta1/illuc")
            self.assertEqual(payload["exact_image"], "ghcr.io/bpcosta1/illuc:1.2.0")
            self.assertEqual(payload["floating_tags"], ["1.2", "1", "latest"])

            gh_out = dict(
                line.split("=", 1)
                for line in output_file.read_text(encoding="utf-8").splitlines()
                if "=" in line
            )
            self.assertEqual(gh_out["version"], "1.2.0")
            self.assertEqual(gh_out["floating_tags"], "1.2 1 latest")
            self.assertEqual(gh_out["publish_version_metadata"], "true")


if __name__ == "__main__":
    unittest.main()
