#!/usr/bin/env bash
# Reuse an existing exact image only when it belongs to the verified commit.
set -euo pipefail

image=$1
version=$2
revision=$(git rev-parse HEAD)
inspect_error=$(mktemp)
trap 'rm -f "$inspect_error"' EXIT

if manifest=$(docker buildx imagetools inspect --format '{{json .Manifest}}' "$image" 2> "$inspect_error"); then
  digest=$(jq -er '.digest | select(test("^sha256:[0-9a-f]{64}$"))' <<< "$manifest")
else
  cat "$inspect_error" >&2
  if ! grep -Eiq 'manifest unknown|: not found$' "$inspect_error"; then
    exit 1
  fi
  digest=$(./scripts/publish-image.sh "$image" "$version")
fi

repo=${image%:*}
docker buildx imagetools inspect --raw "$repo@$digest" | jq -e \
  --arg revision "$revision" --arg version "$version" '
  (.annotations["org.opencontainers.image.revision"] == $revision) and
  (.annotations["org.opencontainers.image.version"] == $version) and
  ([.manifests[].platform | select(.os == "linux") | .architecture] | unique == ["amd64", "arm64"])
' > /dev/null
printf '%s\n' "$digest"
