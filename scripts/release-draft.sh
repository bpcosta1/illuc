#!/usr/bin/env bash
# Resolve a draft for this checkout, including retries with no Release Please outputs.
set -euo pipefail

tag=$1
releases_file=$2
required=$3
python3 scripts/release-tags.py --tag "$tag" > /dev/null
if [[ "v$(cat VERSION)" != "$tag" ]]; then
  echo "Release tag $tag does not match VERSION" >&2
  exit 1
fi

release=$(jq -ce --arg tag "$tag" '
  [.[][] | select(.tag_name == $tag)] |
  if length > 1 then error("Multiple releases use " + $tag) else first // {} end
' "$releases_file")
if [[ $(jq -r '.draft // false' <<< "$release") != true ]]; then
  if [[ "$release" != '{}' || "$required" == false ]]; then
    echo "No unpublished draft for $tag"
    exit 0
  fi
  echo "No GitHub release found for $tag" >&2
  exit 1
fi

expected_sha=$(git rev-parse HEAD)
tag_sha=$(git rev-parse --verify "refs/tags/$tag^{commit}")
if [[ "$tag_sha" != "$expected_sha" ]]; then
  if [[ "$required" == false ]]; then
    echo "$tag belongs to $tag_sha. This run verified $expected_sha."
    exit 0
  fi
  echo "$tag belongs to $tag_sha. Expected $expected_sha." >&2
  exit 1
fi
echo "tag=$tag" >> "$GITHUB_OUTPUT"
