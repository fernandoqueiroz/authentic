package br.com.i9core.auth.client;

import java.net.URI;
import java.time.Duration;
import java.util.Set;
import java.util.List;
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
    public record ClientPage(List<RegisteredClient> content, int page, int size, long totalElements,
                             int totalPages) {}

    private final RegisteredClientRepository clients;
    private final PasswordEncoder encoder;
    private final JdbcTemplate jdbc;

    public ClientService(RegisteredClientRepository clients, PasswordEncoder encoder, JdbcTemplate jdbc) {
        this.clients = clients;
        this.encoder = encoder;
        this.jdbc = jdbc;
    }

    public RegisteredClient create(String clientId, String clientSecret, boolean interactive, boolean refreshTokens,
                                   Set<String> redirectUris, Set<String> postLogoutRedirectUris, Set<String> scopes) {
        if (clients.findByClientId(clientId) != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Client already exists");
        RegisteredClient client = build(clientId, clientSecret, interactive, refreshTokens, redirectUris,
            postLogoutRedirectUris, scopes, UUID.randomUUID().toString());
        clients.save(client);
        return client;
    }

    public RegisteredClient update(String clientId, String clientSecret, boolean interactive, boolean refreshTokens,
                                   Set<String> redirectUris, Set<String> postLogoutRedirectUris, Set<String> scopes) {
        RegisteredClient current = get(clientId);
        RegisteredClient updated = build(clientId, clientSecret, interactive, refreshTokens, redirectUris,
            postLogoutRedirectUris, scopes, current.getId());
        clients.save(updated);
        return updated;
    }

    public RegisteredClient get(String clientId) {
        RegisteredClient client = clients.findByClientId(clientId);
        if (client == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return client;
    }

    public ClientPage list(String identifier, int page, int requestedSize) {
        if (page < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be non-negative");
        int size = Math.max(1, Math.min(requestedSize, 100));
        String filter = identifier == null ? "" : identifier.trim();
        boolean filtered = !filter.isEmpty();
        String where = filtered ? " where client_id like ?" : "";
        Object[] filterArgs = filtered ? new Object[] {"%" + filter + "%"} : new Object[0];
        Long total = jdbc.queryForObject("select count(*) from oauth2_registered_client" + where,
            Long.class, filterArgs);
        long offset = (long) page * size;
        Object[] pageArgs = filtered
            ? new Object[] {"%" + filter + "%", size, offset}
            : new Object[] {size, offset};
        List<String> clientIds = jdbc.query(
            "select client_id from oauth2_registered_client" + where + " order by client_id limit ? offset ?",
            (rs, rowNum) -> rs.getString("client_id"), pageArgs);
        List<RegisteredClient> results = clientIds.stream().map(clients::findByClientId)
            .filter(java.util.Objects::nonNull).toList();
        long totalElements = total == null ? 0 : total;
        int totalPages = totalElements == 0 ? 0 : (int) ((totalElements + size - 1) / size);
        return new ClientPage(results, page, size, totalElements, totalPages);
    }

    @Transactional
    public void delete(String clientId) {
        RegisteredClient client = get(clientId);
        jdbc.update("delete from oauth2_authorization where registered_client_id=?", client.getId());
        jdbc.update("delete from oauth2_authorization_consent where registered_client_id=?", client.getId());
        jdbc.update("delete from oauth2_registered_client where id=?", client.getId());
    }

    private RegisteredClient build(String clientId, String clientSecret, boolean interactive, boolean refreshTokens,
                                   Set<String> redirectUris, Set<String> postLogoutRedirectUris,
                                   Set<String> scopes, String id) {
        if (interactive && (redirectUris == null || redirectUris.isEmpty())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Redirect URI required");
        if (!interactive && refreshTokens) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Refresh token requires interactive client");
        if (redirectUris != null) redirectUris.forEach(ClientService::validateRedirect);
        if (postLogoutRedirectUris != null) postLogoutRedirectUris.forEach(ClientService::validateRedirect);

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
        if (postLogoutRedirectUris != null) postLogoutRedirectUris.forEach(builder::postLogoutRedirectUri);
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
