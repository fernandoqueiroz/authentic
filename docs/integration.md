# Integrate with Authentic

[Back to the project overview](../README.md) · [Installation guide](getting-started.md)

Point your client library at the configured issuer. The examples use `http://localhost:8085`. Read discovery at `/.well-known/openid-configuration` to obtain the endpoints and signing key URL.

## Sign in with OpenID Connect

Use an OIDC library in your backend. An interactive client requires a client ID, a client secret, at least one callback URI and the `openid` scope. The callback URI must exactly match a registered value. Register HTTPS callbacks, or use HTTP on `localhost` or `127.0.0.1` during development. Callback URIs cannot contain a fragment or user information.

1. Configure Authorization Code with PKCE `S256` and the `client_secret_basic` token endpoint authentication method. Keep the client secret on the backend.
2. Redirect the browser to the authorization endpoint with the requested scopes, the PKCE challenge, and fresh `state` and `nonce` values. The user signs in and grants consent when prompted.
3. On return, verify `state` and exchange the authorization code at the token endpoint. Send the original callback URI and PKCE verifier. Validate the ID token signature, expiration, issuer, client ID as audience and the `nonce`.
4. Use the ID token to establish the application session. Use the access token as a bearer token when calling APIs or the OIDC UserInfo endpoint. If refresh is enabled, replace the stored refresh token each time the server returns a new one.

See [OpenID Connect Core](https://openid.net/specs/openid-connect-core-1_0.html#CodeFlowAuth) and the [OAuth 2.0 Security Best Current Practice](https://www.rfc-editor.org/rfc/rfc9700.html#section-2.1.1).

## Get a service token

Register a non-interactive client with its own scopes. The [registration example](#register-a-service-client) below creates `reports-worker` with the `reports.read` scope. Run the following command and enter the client secret at the prompt.

```sh
curl --fail-with-body --silent --show-error \
  --user reports-worker \
  --data-urlencode 'grant_type=client_credentials' \
  --data-urlencode 'scope=reports.read' \
  http://localhost:8085/oauth2/token
```

This returns a JSON response containing an access token for the service identity. Resource APIs should verify the signature, expiration, issuer, configured access token audience (`authentic-api` by default) and the scopes required by each endpoint. Access tokens issued to clients registered through the API last 10 minutes.

## Check or revoke a token

Send the token as a form field called `token` to `POST /oauth2/introspect` to check its `active` status, or to `POST /oauth2/revoke` to revoke it. Authenticate the client with HTTP Basic. A resource API that validates JWTs locally can accept a revoked access token until it expires.

## Administration API

Send an access token from an interactive sign-in with both the `admin` scope and the `ROLE_ADMIN` role. The API returns HTTP `401` for missing or invalid authentication and `403` when an authenticated token lacks a required permission. Passwords and client secrets are omitted from responses.

| Route | What it does |
| --- | --- |
| `GET /api/users` | List users |
| `POST /api/users` | Create a user with `username`, `password` and `admin` |
| `GET /api/users/{username}` | Inspect a user |
| `PUT /api/users/{username}` | Set both `enabled` and `admin` |
| `PUT /api/users/{username}/password` | Set a new `password` |
| `POST /api/users/{username}/revoke-access` | End Authentic sessions and revoke stored user authorizations |
| `POST /api/clients` | Register a client |
| `GET /api/clients/{clientId}` | Inspect a client |
| `PUT /api/clients/{clientId}` | Replace the client configuration and supply its secret |
| `DELETE /api/clients/{clientId}` | Remove the client and its saved authorizations and consent |

### Register a service client

Disabling a user or resetting their password also ends their Authentic sessions and revokes stored user authorizations. The administration API checks whether the bearer token remains active. Other resource servers validating JWTs locally can accept an already issued access token until it expires.

Send the following JSON to `POST /api/clients` with `Content-Type: application/json` and `Authorization: Bearer <access-token>`. Replace the sample secret with a unique ASCII secret of 24–72 characters. A successful registration returns HTTP `201`.

```json
{
  "clientId": "reports-worker",
  "clientSecret": "REPLACE_WITH_A_UNIQUE_SECRET",
  "interactive": false,
  "refreshTokens": false,
  "redirectUris": [],
  "postLogoutRedirectUris": [],
  "scopes": ["reports.read"]
}
```

For a web application, set `interactive` to `true`, supply its callback URI in `redirectUris`, and optionally supply allowed logout return URIs in `postLogoutRedirectUris`. Both URI sets use the same validation rules: HTTPS is required except for HTTP localhost or 127.0.0.1, and fragments and user info are rejected. Include `openid` in `scopes`, and set `refreshTokens` to `true` if the backend needs refresh tokens. `postLogoutRedirectUris` is optional and may be omitted when no logout return URI is needed.
