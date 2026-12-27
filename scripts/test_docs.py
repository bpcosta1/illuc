"""Validate Illuc's inline Markdown links and generated wiki without network access."""

from pathlib import Path
import re
import subprocess
import unittest
from urllib.parse import unquote, urlsplit

from wiki_pages import GUIDE, LINK, ROOT, pages


def headings(markdown):
    # Project guides use ATX headings and fenced examples.
    text = re.sub(r"(?ms)^ *```.*?^ *``` *$", "", markdown)
    return {
        re.sub(r"[^\w -]", "", title.lower()).replace(" ", "-")
        for title in re.findall(r"^#{1,6} +(.+)$", text, re.MULTILINE)
    }


class DocumentationTest(unittest.TestCase):
    def test_local_links(self):
        names = subprocess.check_output(
            ["git", "ls-files", "-co", "--exclude-standard", "--", "*.md"],
            cwd=ROOT, text=True,
        ).splitlines()
        for name in names:
            source = ROOT / name
            if not source.exists() or name.startswith("wiki/"):
                continue
            for link in LINK.findall(source.read_text()):
                url = urlsplit(link.strip("<>"))
                if url.scheme or url.netloc:
                    continue
                target = source.parent / unquote(url.path) if url.path else source
                with self.subTest(source=name, link=link):
                    self.assertTrue(target.exists(), f"Missing target: {target}")
                    if url.fragment and target.suffix == ".md":
                        self.assertIn(unquote(url.fragment), headings(target.read_text()))

    def test_wiki(self):
        rendered = pages("example/illuc")
        self.assertIn("Home.md", rendered)
        self.assertIn("_Sidebar.md", rendered)
        guide = rendered["Self-Hosting.md"]
        self.assertEqual(headings(guide), headings(GUIDE.read_text()))
        self.assertIn("https://github.com/example/illuc/blob/main/docs/regional-maps.md", guide)
        self.assertIn("https://github.com/example/illuc/blob/main/android/MAPS.md", guide)
        for name, page in rendered.items():
            for link in LINK.findall(page):
                url = urlsplit(link.strip("<>"))
                if url.scheme:
                    continue
                target = f"{url.path}.md" if url.path else name
                with self.subTest(page=name, link=link):
                    self.assertIn(target, rendered)
                    if url.fragment:
                        self.assertIn(url.fragment, headings(rendered[target]))


if __name__ == "__main__":
    unittest.main()
