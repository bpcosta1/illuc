"""Build the wiki from its navigation and the canonical operator guide."""

from pathlib import Path
import re
import sys
from urllib.parse import urljoin

ROOT = Path(__file__).resolve().parents[1]
GUIDE = ROOT / "docs/deployment.md"
NAVIGATION = ROOT / "wiki"
LINK = re.compile(r"\]\((<[^>]+>|[^\s)]+)\)")


def pages(repository):
    base = f"https://github.com/{repository}/blob/main/docs/"

    def resolve(match):
        target = match[1].strip("<>")
        if target.startswith(("#", "https://", "http://")):
            return match[0]
        return f"]({urljoin(base, target)})"

    rendered = {"Self-Hosting.md": LINK.sub(resolve, GUIDE.read_text())}
    for path in sorted(NAVIGATION.glob("*.md")):
        if path.name == "AGENTS.md":
            continue
        if path.name in rendered:
            raise ValueError(f"Edit {GUIDE} instead of duplicating {path.name}")
        rendered[path.name] = path.read_text().replace("bpcosta1/illuc", repository)
    return rendered


if __name__ == "__main__":
    output = Path(sys.argv[1])
    for name, body in pages(sys.argv[2]).items():
        (output / name).write_text(body)
        print(name)
