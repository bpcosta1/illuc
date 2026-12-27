#!/usr/bin/env bash
# Publish the deployment guide and wiki navigation together.
# Runs in dry-run mode unless --push is explicitly passed.
set -euo pipefail

cd "$(dirname "$0")/.."

push_changes=0
repo_slug=""
repo_url=""

usage() {
  cat <<'EOF'
Usage: ./scripts/publish-wiki.sh [--repo OWNER/REPO | --repo-url URL] [--push]

Options:
  --repo OWNER/REPO  Target GitHub repository slug (derives https://github.com/OWNER/REPO.wiki.git).
  --repo-url URL     Explicit wiki git URL.
  --push             Commit and push synced pages to the wiki repository.
                     Without --push, shows a local dry-run summary without pushing.
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --push)
      push_changes=1
      shift
      ;;
    --repo)
      repo_slug="${2:-}"
      shift 2
      ;;
    --repo-url)
      repo_url="${2:-}"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

if [[ -z "$repo_slug" ]]; then
  repo_slug=${GITHUB_REPOSITORY:-}
fi
if [[ -z "$repo_slug" ]]; then
  origin_url=$(git remote get-url origin 2>/dev/null || true)
  if [[ "$origin_url" =~ github\.com[:/]([^/]+/[^/]+)$ ]]; then
    repo_slug="${BASH_REMATCH[1]%.git}"
  fi
fi

tmpdir=$(mktemp -d)
trap 'rm -rf "$tmpdir"' EXIT
mkdir "$tmpdir/pages"
python3 scripts/wiki_pages.py "$tmpdir/pages" "${repo_slug:-bpcosta1/illuc}"

if [[ "$push_changes" -eq 0 ]]; then
  echo "Dry run. Re-run with --push to sync these pages to the wiki."
  exit 0
fi

if [[ -z "$repo_url" ]]; then
  if [[ -z "$repo_slug" ]]; then
    echo "No GitHub remote found. Pass --repo OWNER/REPO or --repo-url URL." >&2
    exit 1
  fi
  repo_url="https://github.com/${repo_slug}.wiki.git"
fi

git clone "$repo_url" "$tmpdir/wiki-repo"
find "$tmpdir/wiki-repo" -maxdepth 1 -type f -name '*.md' -delete
cp "$tmpdir/pages/"*.md "$tmpdir/wiki-repo/"

cd "$tmpdir/wiki-repo"
git add -A
if git diff --cached --quiet; then
  echo "Wiki is already up to date."
  exit 0
fi

if ! git config user.name >/dev/null 2>&1; then
  git config user.name "github-actions[bot]"
fi
if ! git config user.email >/dev/null 2>&1; then
  git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
fi

git commit -m "Sync deployment guide and wiki navigation"
git push origin HEAD
