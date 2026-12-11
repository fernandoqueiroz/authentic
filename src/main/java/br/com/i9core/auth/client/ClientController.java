package br.com.i9core.auth.client;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.Set;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clients")
public class ClientController {
    private final ClientService clients;

    public ClientController(ClientService clients) {
        this.clients = clients;
    }

    public record ClientRequest(@NotBlank @Size(max = 100) String clientId,
                                @NotBlank @Size(min = 24, max = 72) String clientSecret,
                                boolean interactive, boolean refreshTokens, Set<String> redirectUris,
                                Set<String> postLogoutRedirectUris, @NotEmpty Set<@NotBlank String> scopes) {}
    public record ClientResponse(String clientId, boolean interactive, boolean refreshTokens,
                                 Set<String> redirectUris, Set<String> postLogoutRedirectUris,
                                 Set<String> scopes) {}
    public record ClientPage(List<ClientResponse> content, int page, int size, long totalElements,
                             int totalPages) {}

    @GetMapping
    public ClientPage list(@RequestParam(defaultValue = "0") int page,
                           @RequestParam(defaultValue = "20") int size,
                           @RequestParam(required = false) String identifier) {
        ClientService.ClientPage result = clients.list(identifier, page, size);
        return new ClientPage(result.content().stream().map(ClientController::response).toList(),
            result.page(), result.size(), result.totalElements(), result.totalPages());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ClientResponse create(@Valid @RequestBody ClientRequest request) {
        return response(clients.create(request.clientId(), request.clientSecret(), request.interactive(),
            request.refreshTokens(), request.redirectUris(), request.postLogoutRedirectUris(), request.scopes()));
    }

    @PutMapping("/{clientId}")
    public ClientResponse update(@PathVariable String clientId, @Valid @RequestBody ClientRequest request) {
        if (!clientId.equals(request.clientId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Client ID cannot be changed");
        }
        return response(clients.update(clientId, request.clientSecret(), request.interactive(), request.refreshTokens(),
            request.redirectUris(), request.postLogoutRedirectUris(), request.scopes()));
    }

    @GetMapping("/{clientId}")
    public ClientResponse get(@PathVariable String clientId) {
        return response(clients.get(clientId));
    }

    @DeleteMapping("/{clientId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String clientId) {
        clients.delete(clientId);
    }

    private static ClientResponse response(RegisteredClient client) {
        return new ClientResponse(client.getClientId(),
            client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.AUTHORIZATION_CODE),
            client.getAuthorizationGrantTypes().contains(AuthorizationGrantType.REFRESH_TOKEN),
            client.getRedirectUris(), client.getPostLogoutRedirectUris(), client.getScopes());
    }
}
