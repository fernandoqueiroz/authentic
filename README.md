# authentic

OAuth 2.0 Authorization Server and OpenID Connect provider built with Spring Boot 3.5 and Java 21. It issues signed JWT access tokens and stores users, registered clients, authorizations, and consent in MySQL. Flyway creates the database schema on startup.

## Requirements and build

- Java 21
- Docker Engine with the Docker Compose plugin

Build the project with Maven:

```sh
./mvnw clean package
```

## Run with Docker Compose

Create a `.env` file beside `docker-compose.yml`. Compose requires the variables marked required below; optional values have the defaults shown. Use strong, private values for every password and do not commit `.env` or the keystore.

```dotenv
MYSQL_DATABASE=authentic
MYSQL_USER=authentic
MYSQL_PASS=replace-with-a-database-password
MYSQL_ROOT_PASSWORD=replace-with-a-root-password

AUTH_ISSUER=http://localhost:8085
AUTH_AUDIENCE=authentic-api
AUTH_KEYSTORE_PATH=./secrets/signing.p12
AUTH_KEYSTORE_PASSWORD=replace-with-keystore-password
AUTH_KEY_ALIAS=authentic-signing
AUTH_KEY_PASSWORD=replace-with-keystore-password

# Only needed for the one-time initial account/client setup; details below.
AUTHENTIC_BOOTSTRAP_ENABLED=false
AUTHENTIC_BOOTSTRAP_USERNAME=
AUTHENTIC_BOOTSTRAP_PASSWORD=
AUTHENTIC_BOOTSTRAP_CLIENT_ID=
AUTHENTIC_BOOTSTRAP_CLIENT_SECRET=
AUTHENTIC_BOOTSTRAP_REDIRECT_URI=
```

`MYSQL_DATABASE`, `MYSQL_USER`, `MYSQL_PASS`, `MYSQL_ROOT_PASSWORD`, `AUTH_ISSUER`, `AUTH_KEYSTORE_PATH`, `AUTH_KEYSTORE_PASSWORD`, `AUTH_KEY_ALIAS`, and `AUTH_KEY_PASSWORD` are required by Compose. `AUTH_AUDIENCE` defaults to `authentic-api`; `AUTHENTIC_BOOTSTRAP_ENABLED` defaults to `false`; the other bootstrap values default to empty. The application listens on port 8085. Use an externally reachable HTTPS `AUTH_ISSUER` in deployments, matching the issuer clients use to validate tokens.

Generate a PKCS#12 RSA signing keystore at the path specified by `AUTH_KEYSTORE_PATH` (the example resolves to `./secrets/signing.p12`). Create the directory first, then run `keytool` with matching passwords and alias:

```sh
mkdir -p secrets
keytool -genkeypair -alias authentic-signing -keyalg RSA -keysize 3072 \
  -storetype PKCS12 -keystore secrets/signing.p12 \
  -storepass 'replace-with-keystore-password' -keypass 'replace-with-keystore-password' \
  -dname 'CN=Authentic OAuth Signing Key' -validity 3650
```

The keystore path is mounted read-only in the web container. Java PKCS#12 keystores use the same password for the store and key. Keep the private key and its password secret and back up the keystore securely. For rotation, add the replacement key under a new alias, retain the previous certificate in the keystore until its tokens expire, and set `AUTH_KEY_ALIAS` to the new alias. JWKS publishes the retained public keys.

For the initial admin user and interactive OIDC client, set `AUTHENTIC_BOOTSTRAP_ENABLED=true` and provide all five `AUTHENTIC_BOOTSTRAP_*` values. User passwords must be 12–72 characters; client secrets must be 24–72 characters. The redirect URI must use HTTPS, or HTTP on `localhost`/`127.0.0.1`, and cannot contain a fragment or user info. Start the stack once:

```sh
docker compose up --build -d
```

Bootstrap creates the user with `USER` and `ADMIN` roles and creates a client supporting authorization code, refresh tokens, and the `openid`, `profile`, and `admin` scopes. It skips records that already exist. After successful first startup, set `AUTHENTIC_BOOTSTRAP_ENABLED=false` and restart/recreate the web service. Do not leave bootstrap enabled as an account provisioning mechanism; manage subsequent accounts and clients through the protected API. MySQL data persists in the `mysql_data` volume. To stop the services, run `docker compose down`; this preserves the database volume.

## OAuth 2.0 and OpenID Connect flows

The server supports the authorization code flow with PKCE for interactive clients. Register the exact redirect URI, then send the user to `/oauth2/authorize` with `response_type=code`, `client_id`, `redirect_uri`, `scope` (including `openid` for OIDC), `code_challenge`, and `code_challenge_method=S256`. The user signs in on the server and approves consent; the browser returns an authorization code to the registered URI. Exchange it at `POST /oauth2/token` using `grant_type=authorization_code`, the code, matching `redirect_uri`, and `code_verifier`. Confidential clients authenticate with HTTP Basic using their client ID and secret. A refresh token is issued only to clients registered for that grant; refresh tokens rotate on use. The bootstrap client requires PKCE and consent.

For service-to-service access, register a client for the `client_credentials` grant and request a token from `POST /oauth2/token` with `grant_type=client_credentials` and the desired registered scopes, authenticating with HTTP Basic. This flow represents the client itself, not an end user; it cannot be used to sign in a user or access user identity claims. Access tokens last 10 minutes.

The service does not support the deprecated password grant. Configure clients and users through the API rather than relying on shared/default credentials. OAuth endpoints and standard OIDC discovery are provided by Spring Authorization Server; its public signing keys are published at `/oauth2/jwks`.

## HTTP APIs

All administration endpoints under `/api/**` require a valid bearer token with both the `ROLE_ADMIN` role and the `admin` scope. The management APIs currently provide:

- `GET /api/users` and `GET /api/users/{username}` to list and inspect users.
- `POST /api/users` to create a user; request fields are `username`, `password`, and `admin`.
- `PUT /api/users/{username}` to change `enabled` and `admin`; `PUT /api/users/{username}/password` to change the password.
- `POST /api/clients` to register a client; `GET /api/clients/{clientId}`, `PUT /api/clients/{clientId}`, and `DELETE /api/clients/{clientId}` to inspect, update, and remove clients.

Client registration takes `clientId`, `clientSecret`, `interactive`, `refreshTokens`, `redirectUris`, and `scopes`. Interactive clients use authorization code plus PKCE; non-interactive clients use client credentials. Redirect URIs must be HTTPS except for localhost development. Secrets are stored as password hashes and are not returned by the API.

Tokens include the configured issuer and audience; resource services should validate both signature and claims. This project has no self-service registration, MFA, or account recovery. Client secrets can be replaced with the client update API. Protect the administration API and database at the network layer.
