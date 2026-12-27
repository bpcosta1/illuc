# CI and releases

The [Verify and release workflow](../.github/workflows/ci.yml) runs on pull requests and pushes to `main`. Backend, frontend, and Android checks run in parallel. The smoke job uses the backend distribution and web bundle produced by those jobs. It validates both Compose configurations, runs the Chromium map tests, and exercises the packaged app with browser and PostgreSQL smoke tests.

CI calls three reusable workflows. [Edge](../.github/workflows/edge.yml) publishes development images. [Release Please](../.github/workflows/release-please.yml) manages the version PR and draft. [Publish release](../.github/workflows/release.yml) signs the APK and publishes verified assets.

Every successful `main` verification publishes a Linux amd64 and arm64 image to GHCR with the tag `sha-<first 12 characters of the commit SHA>`. Development images report the base version with `+sha.<short SHA>` build metadata. The `edge` tag follows the most recent successfully verified main commit. A slower or retried run cannot move `edge` back. For production installation and update instructions, see [Deployment](deployment.md).

## GitHub setup

1. After the new workflow has run, require `backend`, `frontend`, `android`, and `smoke` to pass on up-to-date PRs into `main`. Apply equivalent protections to any `release/*` maintenance branches. If tag rules restrict creation of `v*`, allow the release workflow to create tags and restrict updates and deletion. For squash merges, use the PR title and description as the commit message.
2. In **Settings > Actions > General > Workflow permissions**, keep the default token read-only and enable **Allow GitHub Actions to create and approve pull requests**. Release Please uses the built-in token to create and update PRs. It never approves or merges them. If GitHub asks for approval to run checks on a bot-created PR, select **Approve workflows to run** before merging. See [GitHub's workflow trigger rules](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/trigger-a-workflow).
3. Set the Actions secrets `ILLUC_ANDROID_KEYSTORE_BASE64` and `ILLUC_ANDROID_KEYSTORE_PASSWORD`. Supply the existing PKCS#12 release key with alias `illuc` to preserve Android update compatibility.
4. Give this repository access to write its GHCR package. After its first publish, set the package visibility to public for anonymous pulls. Enable GitHub immutable releases if available.
5. Keep the bootstrap tag `v0.2.1` at commit `105e6e924295ac1d33981331863fbb999a83b708`. The first run uses it as the previous release boundary.

## Commits and version bumps

Use Conventional Commit titles such as `feat(web): add trip filters` and `fix(android): retain the selected trip`. Put release-relevant details in the squash description. Use `!` after the type and scope, or a `BREAKING CHANGE:` footer, for breaking changes. During 0.x, features and breaking changes bump the minor version and fixes bump the patch version. Starting at 1.0, breaking changes propose a major bump.

Use a `Release-As: 1.0.0` footer in a reviewed commit's squash description to propose 1.0. Use the same footer with the intended version to request another explicit version. Maintainers must deliberately approve the 1.0 release PR and each subsequent major release PR. Review the version, migration and backup notes, and supported Android versions before approving. The release PR updates [VERSION](../VERSION), [the web package version](../web/package.json), the Release Please manifest, and the changelog. Make release-note corrections in the PR before merging.

## Publication and recovery

1. Merge the reviewed release PR into `main`. After the merged commit passes verification, Release Please creates the `vX.Y.Z` tag and GitHub draft. Publication verifies that the tag points to the exact commit CI tested and matches its `VERSION`.
2. The workflow assembles and verifies the signed `illuc-android.apk`, publishes the exact multiarchitecture image, and uploads the APK, `docker-compose.yaml`, and `illuc.env.example` to the draft. The example environment file pins the exact image by digest. Stable releases include `illuc-version.json` for the server update check.
3. Under a publication lock, [the release tag rules](../scripts/release-tags.py) advance the applicable minor, major, and `latest` aliases using completed stable releases. The workflow also checks the live alias version before updating it. Prereleases publish only their exact image and omit the stable update metadata. Once the images and assets are ready, the workflow makes the GitHub draft public and sets it as latest only if it advances the stable latest channel.

If Release Please failed before creating the tag and draft, fix the failure and rerun the original main workflow. If a draft and tag exist, rerun failed jobs while their build artifacts are retained, or dispatch **Verify and release** on `main` with that tag. A dispatch reruns verification against the tagged commit, uses the existing draft and exact image when available, and leaves `edge` on its main CI path. A published release is skipped. Fix image provenance or tag mismatches before trying again. Verify the draft and the reported commit before intervening manually.

For a prerelease or maintenance backport outside the rolling PR, review and merge the version and release notes on `main` or a protected `release/*` branch that contains the CI scripts. Create the tag and a draft GitHub release for that commit. Use a [supported Android prerelease suffix](../android/README.md#build-and-verify) such as `-rc.1` or select the prerelease flag on the draft. Dispatch the workflow from `main` with the tag. The same verification, signing, and publishing steps apply.

Check the draft, exact image and assets in the failed run before recovery. If publication stopped after moving a floating image tag, retry the same draft to complete the GitHub release.
