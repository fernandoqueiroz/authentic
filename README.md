# Authentic

Authentic is a self-hosted OAuth 2.0 authorization server and OpenID Connect provider. Give web applications a shared sign-in and issue scoped access tokens to backend services from a single installation.

| If you are building… | Use |
| --- | --- |
| A web application with a backend | OpenID Connect with Authorization Code and PKCE (`S256`) |
| A service that calls another API | OAuth 2.0 Client Credentials |

Authentic uses Java 21, Spring Boot and Spring Authorization Server. MySQL persists users, clients, authorizations and consent. Flyway applies the schema at startup, and a PKCS#12 keystore holds the signing key.

## Get started

Start with the [installation guide](docs/getting-started.md) to configure the signing key, provision the first administrator and launch the Docker Compose stack. Check the local issuer once it is running.

```sh
curl --fail --silent --show-error \
  http://localhost:8085/.well-known/openid-configuration
```

- [Installation and operations](docs/getting-started.md) covers local setup, bootstrap, shutdown and signing key rotation.
- [Integrate an application or service](docs/integration.md) covers OIDC sign-in, service tokens and the administration API.
- [Contributing](CONTRIBUTING.md) covers the package layout, build and development workflow.

## Scope

Each installation serves one organization and can register multiple applications. Administrators manage accounts and clients through the API. The current release supports confidential clients and administrator managed accounts. Self-service registration, account recovery and MFA are outside its current scope.

## License

Distributed under the GNU General Public License v3. See [LICENSE](LICENSE).
