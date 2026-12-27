# Working in Illuc

Start with `git status --short`. Preserve existing changes, including untracked mockups. Read the closest instructions before editing a subtree, even when starting from the repository root.

| Work area | Read first |
| --- | --- |
| Ktor, migrations, API | [backend/AGENTS.md](backend/AGENTS.md) |
| React, browser tests | [web/AGENTS.md](web/AGENTS.md) |
| Compose UI, Room, offline maps | [android/AGENTS.md](android/AGENTS.md) |
| Workflows, release and operator scripts | [scripts/AGENTS.md](scripts/AGENTS.md) |

## Plan the change

- Use [ARCHITECTURE.md](ARCHITECTURE.md) to trace ownership and [CONTRIBUTING.md](CONTRIBUTING.md) to choose commands. Work from the repository root unless a command specifies a module. Avoid concurrent Gradle runs against the same project's build directory.
- Treat [OpenAPI](backend/openapi.yaml) as the HTTP contract. For a wire change, follow the [client update steps](web/README.md#api-changes) and test both clients. Keep existing installations and older clients in mind.
- Follow [DESIGN.md](DESIGN.md) for shared UI decisions. Mockups and the historical trip review are reference material. Use synthetic data for captures. Preserve [asset notices](assets/ui/PROVENANCE.md).
- Read [deployment](docs/deployment.md) for operator behavior and [CI and releases](docs/ci-cd.md) for automation. Leave version bumps to Release Please. Keep credentials, private trips and ticket originals out of fixtures, logs and commits.

## Finish

Run focused tests first, then the [affected module checks](CONTRIBUTING.md#build-and-test) and relevant [integration checks](CONTRIBUTING.md#integration-checks). Use the isolated smoke scripts for Compose testing. Avoid deleting persistent volumes or publishing externally during verification.

Update the owning guide when behavior changes. Link to it instead of copying instructions into another guide. Check `git diff --check`, inspect new files and report what passed, what was skipped and any remaining risk.
