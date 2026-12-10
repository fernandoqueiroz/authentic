package br.com.i9core.auth.client;

import java.net.URI;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ClientService {
    private final RegisteredClientRepository clients;
    private final PasswordEncoder encoder;
    private final JdbcTemplate jdbc;

    public ClientService(RegisteredClientRepository clients, PasswordEncoder encoder, JdbcTemplate jdbc) {
        this.clients = clients;
        this.encoder = encoder;
        this.jdbc = jdbc;
    }

    public RegisteredClient create(String clientId, String clientSecret, boolean interactive, boolean refreshTokens,
                                   Set<String> redirectUris, Set<String> scopes) {
        if (clients.findByClientId(clientId) != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Client already exists");
        RegisteredClient client = build(clientId, clientSecret, interactive, refreshTokens, redirectUris, scopes, UUID.randomUUID().toString());
        clients.save(client);
        return client;
    }

    public RegisteredClient update(String clientId, String clientSecret, boolean interactive, boolean refreshTokens,
                                   Set<String> redirectUris, Set<String> scopes) {
        RegisteredClient current = get(clientId);
        RegisteredClient updated = build(clientId, clientSecret, interactive, refreshTokens, redirectUris, scopes, current.getId());
        clients.save(updated);
        return updated;
    }

    public RegisteredClient get(String clientId) {
        RegisteredClient client = clients.findByClientId(clientId);
        if (client == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return client;
    }

    @Transactional
    public void delete(String clientId) {
        RegisteredClient client = get(clientId);
        jdbc.update("delete from oauth2_authorization where registered_client_id=?", client.getId());
        jdbc.update("delete from oauth2_authorization_consent where registered_client_id=?", client.getId());
        jdbc.update("delete from oauth2_registered_client where id=?", client.getId());
    }

    private RegisteredClient build(String clientId, String clientSecret, boolean interactive, boolean refreshTokens,
                                   Set<String> redirectUris, Set<String> scopes, String id) {
        if (interactive && (redirectUris == null || redirectUris.isEmpty())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Redirect URI required");
        if (!interactive && refreshTokens) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Refresh token requires interactive client");
        if (redirectUris != null) redirectUris.forEach(ClientService::validateRedirect);

        var builder = RegisteredClient.withId(id).clientId(clientId)
            .clientSecret(encoder.encode(clientSecret)).clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .clientSettings(ClientSettings.builder().requireProofKey(interactive).requireAuthorizationConsent(interactive).build())
            .tokenSettings(TokenSettings.builder().accessTokenTimeToLive(Duration.ofMinutes(10)).reuseRefreshTokens(false)
                .refreshTokenTimeToLive(Duration.ofDays(7)).build());
        scopes.forEach(builder::scope);
        if (interactive) {
            builder.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE);
            if (refreshTokens) builder.authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN);
            redirectUris.forEach(builder::redirectUri);
        } else {
            builder.authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS);
        }
        return builder.build();
    }

    private static void validateRedirect(String value) {
        try {
            URI uri = URI.create(value);
            boolean local = "http".equals(uri.getScheme()) && ("localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost()));
            if ((!"https".equals(uri.getScheme()) && !local) || uri.getHost() == null || uri.getFragment() != null || uri.getUserInfo() != null)
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid redirect URI");
        }
    }
}
