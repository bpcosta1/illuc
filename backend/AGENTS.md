# Backend work

- Follow a request from [Application.kt](src/main/kotlin/app/illuc/backend/Application.kt) through the relevant route, service and repository. Use the existing transaction helpers and structured errors. Preserve the [edit and ownership rules](../ARCHITECTURE.md#follow-an-edit).
- Add a new numbered [Flyway migration](src/main/resources/db/migration) for schema changes. Keep applied migrations intact. Exercise upgrades with representative existing rows and check ownership, ordering and revision changes after reload.
- Add behavior tests beside the [backend tests](src/test/kotlin/app/illuc/backend). Cover unauthorized and stale writes, omitted versus null fields and any change to snapshot visibility. Use fixtures for external providers. See [map integration](maps-contract.md).
- Run the [backend checks](../CONTRIBUTING.md#build-and-test). For API changes, verify the [client updates](../web/README.md#api-changes). For configuration changes compare [standalone defaults](README.md) with Compose and the operator guide.
