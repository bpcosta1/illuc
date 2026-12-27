#!/usr/bin/env bash
# Called with the release publication lock held, after the draft assets are uploaded.
set -euo pipefail

release_tag=$1
image_repo=$2
digest=$3
floating_tags=$4
prerelease=$5
version=${release_tag#v}
inspect_error=$(mktemp)
trap 'rm -f "$inspect_error"' EXIT

latest=false
tag_args=()
read -r -a aliases <<< "$floating_tags"
for alias in "${aliases[@]}"; do
  image="$image_repo:$alias"
  if manifest=$(docker buildx imagetools inspect --raw "$image" 2> "$inspect_error"); then
    # Protect a newer alias even if its draft has yet to become public.
    live_version=$(jq -er '
      .annotations["org.opencontainers.image.version"] // "" |
      if . == "" or test("^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)$") then .
      else error("Invalid version annotation on stable image alias") end
    ' <<< "$manifest")
    if [[ -n "$live_version" && "$live_version" != "$version" ]] &&
      [[ $(printf '%s\n' "$version" "$live_version" | sort -V | tail -n 1) == "$live_version" ]]; then
      echo "$image already points to newer version $live_version"
      continue
    fi
  elif ! grep -Eiq 'manifest unknown|: not found$' "$inspect_error"; then
    cat "$inspect_error" >&2
    exit 1
  fi
  tag_args+=(--tag "$image")
  if [[ "$alias" == latest ]]; then
    latest=true
  fi
done

if (( ${#tag_args[@]} )); then
  docker buildx imagetools create "${tag_args[@]}" "$image_repo@$digest"
fi
gh release edit "$release_tag" --verify-tag --draft=false --prerelease="$prerelease" --latest="$latest"
