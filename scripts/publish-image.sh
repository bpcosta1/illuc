#!/usr/bin/env bash
# Build the image index from the already-tested backend and frontend distributions.
set -euo pipefail

image=$1
version=$2
revision=$(git rev-parse HEAD)
source_url="$GITHUB_SERVER_URL/$GITHUB_REPOSITORY"
metadata=$(mktemp)
trap 'rm -f "$metadata"' EXIT

docker buildx build \
  --platform linux/amd64,linux/arm64 \
  --push \
  --annotation "index:org.opencontainers.image.revision=$revision" \
  --annotation "index:org.opencontainers.image.version=$version" \
  --label "org.opencontainers.image.source=$source_url" \
  --label "org.opencontainers.image.revision=$revision" \
  --label "org.opencontainers.image.version=$version" \
  --build-arg "VERSION=$version" \
  --build-arg "REPOSITORY=$GITHUB_REPOSITORY" \
  --metadata-file "$metadata" \
  --tag "$image" . >&2
jq -er '."containerimage.digest" | select(test("^sha256:[0-9a-f]{64}$"))' "$metadata"
