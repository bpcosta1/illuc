#!/usr/bin/env bash
set -euo pipefail

image=$1
digest=$2
inspect_error=$(mktemp)
trap 'rm -f "$inspect_error"' EXIT

if manifest=$(docker buildx imagetools inspect --raw "$image:edge" 2> "$inspect_error"); then
  edge_sha=$(jq -er '.annotations["org.opencontainers.image.revision"] | select(test("^[0-9a-f]{40}$"))' <<< "$manifest")
  if git merge-base --is-ancestor HEAD "$edge_sha"; then
    echo "Edge already points to this commit or a newer main commit."
    exit 0
  fi
  if ! git merge-base --is-ancestor "$edge_sha" HEAD; then
    echo "Edge points to a commit outside the verified main history: $edge_sha" >&2
    exit 1
  fi
elif ! grep -Eiq 'manifest unknown|: not found$' "$inspect_error"; then
  cat "$inspect_error" >&2
  exit 1
fi

docker buildx imagetools create --tag "$image:edge" "$image@$digest"
