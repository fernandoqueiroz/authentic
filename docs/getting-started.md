# Install and operate Authentic

[Back to the project overview](../README.md) · [Integration guide](integration.md)

## Start locally

You need a Java 21 JDK with `keytool`, Maven 3.6.3 or later, and Docker with the Compose plugin. Run the commands from the repository root. [Spring Boot build requirements](https://docs.spring.io/spring-boot/3.5/system-requirements.html)

### 1. Configure the installation

```sh
cp .env.example .env
chmod 600 .env
```

Fill in every empty secret. Use a distinct secret for each credential and use the same value for `AUTH_KEYSTORE_PASSWORD` and `AUTH_KEY_PASSWORD`, which both refer to the same PKCS#12 file. Use an ASCII password of 12–72 characters for the initial user and an ASCII secret of 24–72 characters for the initial client. Set `AUTHENTIC_BOOTSTRAP_REDIRECT_URI` to the exact callback URL of your backend. The example assumes your backend listens on port 3000.

### 2. Create the signing key

```sh
mkdir -p secrets
keytool -genkeypair -alias authentic-signing -keyalg RSA -keysize 3072 \
  -storetype PKCS12 -keystore secrets/signing.p12 \
  -dname 'CN=Authentic' -validity 3650
```

At the prompt, enter the password configured in `.env`. If you changed the alias or path, use the values from `AUTH_KEY_ALIAS` and `AUTH_KEYSTORE_PATH`. Compose mounts the file read-only. Keep `.env` and the keystore private.

### 3. Build and start

```sh
mvn clean package
docker compose up --build -d
docker compose logs -f webserver
```

Once the web server has started, press Ctrl+C to stop following logs. The stack keeps running. Check that discovery returns JSON with `issuer` set to `http://localhost:8085` for the example configuration.

```sh
curl --fail --silent --show-error \
  http://localhost:8085/.well-known/openid-configuration
```

Flyway creates the schema and bootstrap provisions the initial administrator and a confidential client with the `openid`, `profile` and `admin` scopes. To access the management API, complete [OIDC sign-in](integration.md#sign-in-with-openid-connect) with that client, request `openid admin` and sign in as the administrator. Use the resulting access token as a bearer token.

### 4. Disable bootstrap

After confirming the first login, set `AUTHENTIC_BOOTSTRAP_ENABLED=false` in `.env`, remove the five `AUTHENTIC_BOOTSTRAP_*` credential and client settings below it, and recreate the web service.

```sh
docker compose up -d --force-recreate webserver
```

MySQL keeps the provisioned records. Bootstrap skips users and clients whose identifiers already exist.

## Operate the installation

- **Issuer and TLS.** Set `AUTH_ISSUER` to the public HTTPS URL of the server when deploying behind a TLS proxy. Clients must use that exact issuer URL. The example HTTP issuer is for local development.
- **Persistence.** MySQL stays on the Compose network and stores data in the `mysql_data` volume. `docker compose down` preserves the volume. `docker compose down -v` deletes it.
- **Backups.** Back up the database and signing keystore separately. A restart keeps the same signing identity when the keystore and its active alias stay the same.
- **Signing key rotation.** Add a new RSA key to the keystore under a new alias. Keep the previous public certificate under its original alias, set `AUTH_KEY_ALIAS` to the new alias and recreate the web service. Verify that `/oauth2/jwks` lists both key IDs. Remove the retired certificate after all tokens signed with it have expired.
- **Startup errors.** Check `docker compose ps` and `docker compose logs webserver db`. If the Docker build cannot find the JAR, run `mvn clean package` first. If the app cannot load the signing key, check the file path, alias and both passwords.
