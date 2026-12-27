#!/usr/bin/env bash
set -euo pipefail

release_tag=$1
version=$2
exact_image=$3
digest=$4
publish_version_metadata=$5
image_repo=${exact_image%:*}
out_dir=$(mktemp -d)
trap 'rm -rf "$out_dir"' EXIT

sed "s|ghcr\.io/bpcosta1/illuc|$image_repo|g" docker-compose.yaml > "$out_dir/docker-compose.yaml"
sed \
  -e "s|ghcr\.io/bpcosta1/illuc|$image_repo|g" \
  -e "s|^#\? *ILLUC_IMAGE=.*|ILLUC_IMAGE=$exact_image@$digest|" \
  -e "s|^# ILLUC_UPDATE_REPOSITORY=.*|# ILLUC_UPDATE_REPOSITORY=$GITHUB_REPOSITORY|" \
  .env.example > "$out_dir/illuc.env.example"

assets=("$out_dir/docker-compose.yaml" "$out_dir/illuc.env.example" illuc-android.apk)
if [[ "$publish_version_metadata" == true ]]; then
  jq -nc --arg version "$version" '{version: $version}' > "$out_dir/illuc-version.json"
  assets+=("$out_dir/illuc-version.json")
fi
gh release upload "$release_tag" "${assets[@]}" --clobber
