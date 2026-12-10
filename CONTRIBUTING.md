# Contributing to Authentic

Thanks for your interest in improving Authentic, an OAuth 2.0 authorization server and OpenID Connect provider. Contributions that fix bugs, improve security, clarify documentation, or add focused features are welcome.

## Development setup

Install JDK 21 and Maven 3.6.3 or newer. Run the test suite from the repository root.

```sh
mvn test
```

The integration tests use an in-memory H2 database by default, so no database service is needed. They generate temporary signing keys as part of test setup.

To run the suite against MySQL, use a fresh database reserved for tests. Set `TEST_DATABASE_URL`, `TEST_DATABASE_USER` and `TEST_DATABASE_PASSWORD` in the test process environment. The suite applies Flyway migrations and writes test records.

## Project structure

Application code is organized by feature under `src/main/java/br/com/i9core/auth`:

- `client` contains client management endpoints and service logic.
- `user` contains user management endpoints and service logic.
- `oauth` contains OAuth/OIDC security configuration and bootstrap setup.

Database migrations are in `src/main/resources/db/migration`, and integration tests are in `src/test/java/br/com/i9core/auth`.

## Changes and pull requests

Keep changes focused and follow the existing style and feature package layout. Add or update tests when behavior changes and update the relevant guide when setup or API behavior changes. Before opening a pull request, run `mvn test` and describe what changed, how you verified it and any effects on configuration or migrations. Link related issues when applicable.

For bug reports, include steps to reproduce, expected and actual behavior, and relevant logs with secrets and personal data removed. For feature proposals, explain the use case and the behavior you have in mind.
