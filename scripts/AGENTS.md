# Automation work

These notes also apply to [workflows](../.github/workflows) and [Compose](../docker-compose.yaml).

- Trace callers in [CI](../.github/workflows/ci.yml) before changing script arguments or outputs. Keep actions pinned, write permissions scoped to publishing jobs and signing secrets away from PR verification.
- Preserve the [release sequence and recovery path](../docs/ci-cd.md#publication-and-recovery). Test retries, mismatched tags, out-of-order builds and provider failures with stubs or a disposable local registry. Never use live releases as test fixtures.
- Run the [automation checks](../CONTRIBUTING.md#build-and-test). For packaging changes run [integration checks](../CONTRIBUTING.md#integration-checks). Use the wiki publisher's default dry run when checking documentation.
