package br.com.i9core.auth.oauth;

import java.time.Duration;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.provisioning.JdbcUserDetailsManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name="authentic.bootstrap.enabled", havingValue="true")
public class Bootstrap implements ApplicationRunner {
    private final JdbcUserDetailsManager users;
    private final RegisteredClientRepository clients;
    private final PasswordEncoder encoder;
    @Value("${authentic.bootstrap.username}") private String username;
    @Value("${authentic.bootstrap.password}") private String password;
    @Value("${authentic.bootstrap.client-id}") private String clientId;
    @Value("${authentic.bootstrap.client-secret}") private String secret;
    @Value("${authentic.bootstrap.redirect-uri}") private String redirectUri;

    public Bootstrap(JdbcUserDetailsManager users, RegisteredClientRepository clients, PasswordEncoder encoder) {
        this.users = users; this.clients = clients; this.encoder = encoder;
    }
    @Override @Transactional
    public void run(ApplicationArguments args) {
        if (username.isBlank() || password.length() < 12 || secret.length() < 24 || password.length() > 72 || secret.length() > 72)
            throw new IllegalStateException("Bootstrap credentials do not meet the minimum length");
        java.net.URI redirect = java.net.URI.create(redirectUri);
        boolean local = "http".equals(redirect.getScheme()) && ("localhost".equals(redirect.getHost()) || "127.0.0.1".equals(redirect.getHost()));
        if ((!"https".equals(redirect.getScheme()) && !local) || redirect.getHost() == null || redirect.getFragment() != null || redirect.getUserInfo() != null)
            throw new IllegalStateException("Invalid bootstrap redirect URI");
        if (!users.userExists(username)) users.createUser(User.withUsername(username).password(encoder.encode(password)).roles("USER", "ADMIN").build());
        if (clients.findByClientId(clientId) == null) clients.save(RegisteredClient.withId(UUID.randomUUID().toString())
            .clientId(clientId).clientSecret(encoder.encode(secret)).clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
            .redirectUri(redirectUri).scope("openid").scope("profile").scope("admin")
            .clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(true).build())
            .tokenSettings(TokenSettings.builder().accessTokenTimeToLive(Duration.ofMinutes(10)).reuseRefreshTokens(false).build()).build());
    }
}
