package br.com.i9core.auth.client;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/clients")
public class ClientController {
    private final RegisteredClientRepository clients;
    private final PasswordEncoder encoder;
    private final JdbcTemplate jdbc;
    public ClientController(RegisteredClientRepository clients, PasswordEncoder encoder, JdbcTemplate jdbc) {
        this.clients = clients; this.encoder = encoder; this.jdbc = jdbc;
    }

    public record ClientRequest(@NotBlank @Size(max=100) String clientId, @NotBlank @Size(min=24,max=72) String clientSecret,
                                boolean interactive, boolean refreshTokens, Set<String> redirectUris, @NotEmpty Set<@NotBlank String> scopes) {}
    public record ClientResponse(String clientId, boolean interactive, boolean refreshTokens, Set<String> redirectUris, Set<String> scopes) {}

    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public ClientResponse create(@Valid @RequestBody ClientRequest request) {
        if (clients.findByClientId(request.clientId()) != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Client already exists");
        RegisteredClient client = build(request, UUID.randomUUID().toString());
        clients.save(client);
        return response(client);
    }

    @PutMapping("/{clientId}")
    public ClientResponse update(@PathVariable String clientId, @Valid @RequestBody ClientRequest request) {
        RegisteredClient current = clients.findByClientId(clientId);
        if (current == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (!clientId.equals(request.clientId())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Client ID cannot be changed");
        RegisteredClient updated = build(request, current.getId());
        clients.save(updated);
        return response(updated);
    }

    @DeleteMapping("/{clientId}") @ResponseStatus(HttpStatus.NO_CONTENT) @Transactional
    public void delete(@PathVariable String clientId) {
        RegisteredClient client = clients.findByClientId(clientId);
        if (client == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        jdbc.update("delete from oauth2_authorization where registered_client_id=?", client.getId());
        jdbc.update("delete from oauth2_authorization_consent where registered_client_id=?", client.getId());
        jdbc.update("delete from oauth2_registered_client where id=?", client.getId());
    }

    private RegisteredClient build(ClientRequest request, String id) {
        if (request.interactive() && (request.redirectUris() == null || request.redirectUris().isEmpty())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Redirect URI required");
        if (!request.interactive() && request.refreshTokens()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Refresh token requires interactive client");
        if (request.redirectUris() != null) request.redirectUris().forEach(ClientController::validateRedirect);
        var builder = RegisteredClient.withId(id).clientId(request.clientId())
            .clientSecret(encoder.encode(request.clientSecret())).clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
            .clientSettings(ClientSettings.builder().requireProofKey(request.interactive()).requireAuthorizationConsent(request.interactive()).build())
            .tokenSettings(TokenSettings.builder().accessTokenTimeToLive(Duration.ofMinutes(10)).reuseRefreshTokens(false).refreshTokenTimeToLive(Duration.ofDays(7)).build());
        request.scopes().forEach(builder::scope);
        if (request.interactive()) {
            builder.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE);
            if (request.refreshTokens()) builder.authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN);
            request.redirectUris().forEach(builder::redirectUri);
        }
        return builder.build();
    }

    @GetMapping("/{clientId}")
    public ClientResponse get(@PathVariable String clientId) {
        RegisteredClient client = clients.findByClientId(clientId);
        if (client == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return response(client);
    }

    private static ClientResponse response(RegisteredClient client) {
        return new ClientResponse(client.getClientId(), client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.AUTHORIZATION_CODE),
            client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.REFRESH_TOKEN), client.getRedirectUris(), client.getScopes());
    }

    private static void validateRedirect(String value) {
        try {
            URI uri = URI.create(value);
            boolean local = "http".equals(uri.getScheme()) && ("localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost()));
            if ((!"https".equals(uri.getScheme()) && !local) || uri.getHost() == null || uri.getFragment() != null || uri.getUserInfo() != null) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid redirect URI"); }
    }
}
