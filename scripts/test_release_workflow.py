"""Regression tests for draft selection and stable publication ordering."""

import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


SCRIPTS = Path(__file__).resolve().parent


class ReleaseWorkflowTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.directory = Path(temporary.name)
        self.output = self.directory / "outputs"
        self.calls = self.directory / "calls"
        self.env = {
            **os.environ,
            "PATH": f"{self.directory}:{os.environ['PATH']}",
            "GITHUB_OUTPUT": str(self.output),
            "CALLS": str(self.calls),
        }
        (self.directory / "scripts").mkdir()
        shutil.copy(SCRIPTS / "release-tags.py", self.directory / "scripts")
        (self.directory / "VERSION").write_text("0.3.0\n")
        self.stub("git", """case "$*" in
  'rev-parse HEAD') echo verified-sha ;;
  'rev-parse --verify refs/tags/v0.3.0^{commit}') echo "$TAG_SHA" ;;
  *) exit 1 ;;
esac
""")
        self.stub("gh", 'echo "gh $*" >> "$CALLS"\n')

    def stub(self, name, commands):
        executable = self.directory / name
        executable.write_text("#!/usr/bin/env bash\nset -eu\n" + commands)
        executable.chmod(0o755)

    def run_script(self, name, *args):
        return subprocess.run(
            [SCRIPTS / name, *args],
            cwd=self.directory,
            env=self.env,
            capture_output=True,
            text=True,
            check=False,
        )

    def select_draft(self, *, draft=True, tag_sha="verified-sha", required="true"):
        (self.directory / "releases.json").write_text(
            json.dumps([[{"tag_name": "v0.3.0", "draft": draft}]])
        )
        self.env["TAG_SHA"] = tag_sha
        return self.run_script("release-draft.sh", "v0.3.0", "releases.json", required)

    def test_existing_draft_is_selected_on_retry(self):
        result = self.select_draft()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.output.read_text(), "tag=v0.3.0\n")

    def test_another_commit_cannot_publish_the_draft(self):
        result = self.select_draft(tag_sha="other-sha")
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse(self.output.exists())

    def test_intervening_main_commit_skips_the_draft(self):
        result = self.select_draft(tag_sha="other-sha", required="false")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertFalse(self.output.exists())

    def test_published_release_is_skipped(self):
        result = self.select_draft(draft=False)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertFalse(self.output.exists())

    def test_backport_cannot_replace_alias_moved_by_a_newer_draft(self):
        self.stub("docker", """case "$*" in
  *inspect*latest) echo '{"annotations":{"org.opencontainers.image.version":"0.4.0"}}' ;;
  *inspect*) echo 'manifest unknown' >&2; exit 1 ;;
  *create*) echo "docker $*" >> "$CALLS" ;;
  *) exit 1 ;;
esac
""")
        result = self.run_script(
            "publish-release.sh", "v0.3.0", "ghcr.io/test/illuc", "sha256:digest",
            "0.3 0 latest", "false",
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(
            self.calls.read_text().splitlines(),
            [
                "docker buildx imagetools create --tag ghcr.io/test/illuc:0.3 "
                "--tag ghcr.io/test/illuc:0 ghcr.io/test/illuc@sha256:digest",
                "gh release edit v0.3.0 --verify-tag --draft=false --prerelease=false --latest=false",
            ],
        )

    def test_registry_failure_keeps_release_draft(self):
        self.stub("docker", "echo 'service unavailable' >&2\nexit 1\n")
        result = self.run_script(
            "publish-release.sh", "v0.3.0", "ghcr.io/test/illuc", "sha256:digest",
            "latest", "false",
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse(self.calls.exists())

    def test_prerelease_publishes_without_promoting_aliases(self):
        self.stub("docker", "exit 1\n")
        result = self.run_script(
            "publish-release.sh", "v0.3.0-rc.1", "ghcr.io/test/illuc", "sha256:digest",
            "", "true",
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(
            self.calls.read_text(),
            "gh release edit v0.3.0-rc.1 --verify-tag --draft=false --prerelease=true --latest=false\n",
        )

    def test_edge_promotion_only_moves_forward(self):
        old = "1" * 40
        newer = "2" * 40
        unrelated = "3" * 40
        self.stub("git", f"""case "$*" in
  'merge-base --is-ancestor HEAD {newer}'|'merge-base --is-ancestor {old} HEAD') exit 0 ;;
  *) exit 1 ;;
esac
""")
        self.stub("docker", """case "$*" in
  *inspect*) echo "$MANIFEST" ;;
  *create*) echo "docker $*" >> "$CALLS" ;;
  *) exit 1 ;;
esac
""")
        for revision, success, promote in [
            (old, True, True),
            (newer, True, False),
            (unrelated, False, False),
            ("", False, False),
        ]:
            with self.subTest(revision=revision):
                self.calls.unlink(missing_ok=True)
                self.env["MANIFEST"] = json.dumps({
                    "annotations": {"org.opencontainers.image.revision": revision}
                })
                result = self.run_script("promote-edge.sh", "ghcr.io/test/illuc", "sha256:digest")
                self.assertEqual(result.returncode == 0, success, result.stderr)
                self.assertEqual(self.calls.exists(), promote)
                if promote:
                    self.assertIn("--tag ghcr.io/test/illuc:edge ghcr.io/test/illuc@sha256:digest", self.calls.read_text())
