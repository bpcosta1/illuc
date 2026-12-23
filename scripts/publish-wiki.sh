#!/usr/bin/env bash
# Sync checked-in wiki/*.md files to the repository's GitHub Wiki git repository.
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

if [[ ! -d wiki ]] || ! compgen -G "wiki/*.md" > /dev/null; then
  echo "error: no markdown files found under wiki/." >&2
  exit 1
fi

if [[ -z "$repo_url" ]]; then
  if [[ -z "$repo_slug" ]]; then
    origin_url=$(git remote get-url origin 2>/dev/null || true)
    if [[ "$origin_url" =~ github\.com[:/]([^/]+/[^/.]+)(\.git)?$ ]]; then
      repo_slug="${BASH_REMATCH[1]}"
    fi
  fi
  if [[ -z "$repo_slug" ]]; then
    if [[ "$push_changes" -eq 0 ]]; then
      echo "Dry run: no git remote configured and no --repo supplied."
      echo "Wiki source files ready to publish:"
      ls -1 wiki/*.md
      echo "When the GitHub repository and Wiki are created, run:"
      echo "  ./scripts/publish-wiki.sh --repo <owner>/<repo> --push"
      exit 0
    fi
    echo "error: no origin remote found. Pass --repo OWNER/REPO or --repo-url URL." >&2
    exit 1
  fi
  repo_url="https://github.com/${repo_slug}.wiki.git"
fi

if [[ "$push_changes" -eq 0 ]]; then
  echo "Dry run: would sync the following files to ${repo_url}:"
  ls -1 wiki/*.md
  echo "Re-run with --push to clone, commit, and push to the wiki repository."
  exit 0
fi

tmpdir=$(mktemp -d /tmp/illuc-wiki-publish.XXXXXX)
trap 'rm -rf "$tmpdir"' EXIT

git clone "$repo_url" "$tmpdir/wiki-repo"
find "$tmpdir/wiki-repo" -maxdepth 1 -type f -name '*.md' -delete
cp wiki/*.md "$tmpdir/wiki-repo/"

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

git commit -m "Sync wiki from repository wiki/ source"
git push origin HEAD
