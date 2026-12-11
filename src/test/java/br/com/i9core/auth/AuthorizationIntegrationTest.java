package br.com.i9core.auth;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.net.URI;
import org.springframework.web.util.UriComponentsBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class AuthorizationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired RegisteredClientRepository clients;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper mapper;
    @Autowired org.springframework.security.provisioning.JdbcUserDetailsManager users;
    @Autowired org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService authorizations;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        Path dir = Files.createTempDirectory("authentic-test-");
        Path key = dir.resolve("key.p12");
        Process process = new ProcessBuilder(System.getProperty("java.home") + "/bin/keytool", "-genkeypair", "-alias", "test", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=localhost", "-validity", "1", "-storetype", "PKCS12", "-keystore", key.toString(), "-storepass", "changeit", "-keypass", "changeit", "-noprompt").redirectErrorStream(true).start();
        if (process.waitFor() != 0) throw new IllegalStateException(new String(process.getInputStream().readAllBytes()));
        process = new ProcessBuilder(System.getProperty("java.home") + "/bin/keytool", "-genkeypair", "-alias", "previous", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=previous", "-validity", "1", "-storetype", "PKCS12", "-keystore", key.toString(), "-storepass", "changeit", "-keypass", "changeit", "-noprompt").redirectErrorStream(true).start();
        if (process.waitFor() != 0) throw new IllegalStateException(new String(process.getInputStream().readAllBytes()));
        registry.add("spring.datasource.url", () -> System.getenv().getOrDefault("TEST_DATABASE_URL", "jdbc:h2:mem:auth;MODE=MySQL;DB_CLOSE_DELAY=-1"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USER", "sa"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", ""));
        registry.add("authentic.issuer", () -> "http://localhost");
        registry.add("authentic.audience", () -> "authentic-api");
        registry.add("authentic.keystore", () -> "file:" + key);
        registry.add("authentic.keystore-password", () -> "changeit");
        registry.add("authentic.key-alias", () -> "test");
        registry.add("authentic.key-password", () -> "changeit");
    }

    @BeforeEach void setup() {
        if (!users.userExists("alice")) users.createUser(org.springframework.security.core.userdetails.User.withUsername("alice")
            .password(encoder.encode("test-password-123")).roles("USER", "ADMIN").build());
        if (clients.findByClientId("service") == null) clients.save(RegisteredClient.withId(UUID.randomUUID().toString())
            .clientId("service").clientSecret(encoder.encode("service-secret"))
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).scope("read").build());
        if (clients.findByClientId("web") == null) clients.save(RegisteredClient.withId(UUID.randomUUID().toString())
            .clientId("web").clientSecret(encoder.encode("web-secret"))
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
            .redirectUri("https://example.test/callback").postLogoutRedirectUri("https://example.test/signed-out").scope("openid").scope("read").scope("admin")
            .clientSettings(ClientSettings.builder().requireProofKey(true).build())
            .tokenSettings(TokenSettings.builder().reuseRefreshTokens(false).build()).build());
        if (clients.findByClientId("loopback") == null) clients.save(RegisteredClient.withId(UUID.randomUUID().toString())
            .clientId("loopback").clientSecret(encoder.encode("loopback-secret"))
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("http://127.0.0.1:9000/callback").scope("openid")
            .clientSettings(ClientSettings.builder().requireProofKey(true).build()).build());
        var issued = java.time.Instant.now();
        var mockToken = new org.springframework.security.oauth2.core.OAuth2AccessToken(
            org.springframework.security.oauth2.core.OAuth2AccessToken.TokenType.BEARER, "token",
            issued, issued.plusSeconds(3600));
        authorizations.save(org.springframework.security.oauth2.server.authorization.OAuth2Authorization
            .withRegisteredClient(clients.findByClientId("web")).id("test-mock-authorization")
            .principalName("alice").authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .accessToken(mockToken).build());
    }

    @Test void serviceCanObtainTokenAndPasswordGrantIsRejected() throws Exception {
        mvc.perform(post("/oauth2/token").with(httpBasic("service", "service-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "client_credentials").param("scope", "read"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.access_token").isNotEmpty());
        mvc.perform(post("/oauth2/token").with(httpBasic("service", "service-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "password"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/oauth2/token").with(httpBasic("web", "web-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "client_credentials"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/oauth2/token").with(httpBasic("service", "wrong"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "client_credentials"))
            .andExpect(status().isUnauthorized());
    }

    @Test void administrationRequiresRoleAndScope() throws Exception {
        mvc.perform(get("/api/users")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users").with(jwt().authorities(() -> "ROLE_ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/users").with(jwt().jwt(j -> j.subject("alice")).authorities(() -> "ROLE_ADMIN", () -> "SCOPE_admin"))).andExpect(status().isOk());
    }

    @Test void discoveryAndPublicKeysAreAvailable() throws Exception {
        mvc.perform(get("/.well-known/openid-configuration")).andExpect(status().isOk())
            .andExpect(jsonPath("$.issuer").value("http://localhost"))
            .andExpect(jsonPath("$.userinfo_endpoint").isNotEmpty());
        mvc.perform(get("/oauth2/jwks")).andExpect(status().isOk()).andExpect(jsonPath("$.keys.length()").value(2))
            .andExpect(jsonPath("$.keys[0].d").doesNotExist()).andExpect(jsonPath("$.keys[1].d").doesNotExist());
    }

    @Test void administratorCanRevokeAllSessionsAndExistingAccess() throws Exception {
        var first = mvc.perform(post("/login").with(csrf()).param("username", "alice").param("password", "test-password-123"))
            .andExpect(authenticated().withUsername("alice")).andReturn().getResponse().getCookie("SESSION");
        var second = mvc.perform(post("/login").with(csrf()).param("username", "alice").param("password", "test-password-123"))
            .andExpect(authenticated().withUsername("alice")).andReturn().getResponse().getCookie("SESSION");
        var admin = jwt().jwt(j -> j.subject("alice")).authorities(() -> "ROLE_ADMIN", () -> "SCOPE_admin");
        mvc.perform(post("/api/users/alice/revoke-access").with(admin)).andExpect(status().isNoContent());
        mvc.perform(get("/api/users").with(admin)).andExpect(status().isForbidden());
        for (var cookie : java.util.List.of(first, second)) {
            mvc.perform(get("/oauth2/authorize").cookie(cookie).accept(MediaType.TEXT_HTML)
                .queryParam("response_type", "code").queryParam("client_id", "web")
                .queryParam("redirect_uri", "https://example.test/callback").queryParam("scope", "openid")
                .queryParam("code_challenge", "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG")
                .queryParam("code_challenge_method", "S256"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrlPattern("**/login"));
        }
    }

    @Test void loginSessionCanCompleteOidcAndCallUserInfo() throws Exception {
        String verifier = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~";
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        var login = mvc.perform(post("/login").with(csrf())
            .param("username", "alice").param("password", "test-password-123"))
            .andExpect(authenticated().withUsername("alice")).andReturn().getResponse();
        var redirect = mvc.perform(get("/oauth2/authorize").cookie(login.getCookie("SESSION"))
            .queryParam("response_type", "code").queryParam("client_id", "web")
            .queryParam("redirect_uri", "https://example.test/callback").queryParam("scope", "openid")
            .queryParam("state", "test-state").queryParam("nonce", "test-nonce")
            .queryParam("code_challenge", challenge).queryParam("code_challenge_method", "S256"))
            .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        var params = UriComponentsBuilder.fromUri(URI.create(redirect)).build().getQueryParams();
        org.junit.jupiter.api.Assertions.assertEquals("test-state", params.getFirst("state"));
        var tokens = mvc.perform(post("/oauth2/token").with(httpBasic("web", "web-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "authorization_code")
            .param("code", params.getFirst("code")).param("redirect_uri", "https://example.test/callback")
            .param("code_verifier", verifier)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var json = mapper.readTree(tokens);
        org.junit.jupiter.api.Assertions.assertTrue(json.hasNonNull("id_token"));
        mvc.perform(get("/userinfo").header("Authorization", "Bearer " + json.get("access_token").asText()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.sub").value("alice"));
        mvc.perform(get("/connect/logout").cookie(login.getCookie("SESSION"))
            .queryParam("id_token_hint", json.get("id_token").asText())
            .queryParam("post_logout_redirect_uri", "https://example.test/signed-out")
            .queryParam("state", "logout-state"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("https://example.test/signed-out?state=logout-state"));
    }

    @Test void administratorManagesUsersAndClientsWithoutReturningSecrets() throws Exception {
        var admin = jwt().jwt(j -> j.subject("alice")).authorities(() -> "ROLE_ADMIN", () -> "SCOPE_admin");
        String username = "user-" + UUID.randomUUID();
        mvc.perform(post("/api/users").with(admin).contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"" + username + "\",\"password\":\"secure-password-123\",\"admin\":false}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.password").doesNotExist());
        mvc.perform(post("/login").with(csrf()).param("username", username).param("password", "secure-password-123"))
            .andExpect(status().is3xxRedirection()).andExpect(authenticated().withUsername(username));
        String client = "{\"clientId\":\"new-client\",\"clientSecret\":\"a-strong-client-secret-123456\",\"interactive\":false,\"refreshTokens\":false,\"redirectUris\":[],\"scopes\":[\"read\"]}";
        mvc.perform(post("/api/clients").with(admin).contentType(MediaType.APPLICATION_JSON).content(client))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.clientSecret").doesNotExist());
        mvc.perform(get("/api/clients/new-client").with(admin)).andExpect(status().isOk()).andExpect(jsonPath("$.clientSecret").doesNotExist());
        mvc.perform(put("/api/clients/new-client").with(admin).contentType(MediaType.APPLICATION_JSON).content(client.replace("read", "write")))
            .andExpect(status().isOk());
        mvc.perform(get("/api/clients/new-client").with(admin)).andExpect(status().isOk()).andExpect(jsonPath("$.scopes[0]").value("write"));
        mvc.perform(delete("/api/clients/new-client").with(admin)).andExpect(status().isNoContent());
        mvc.perform(get("/api/clients/new-client").with(admin)).andExpect(status().isNotFound());
        String administrator = "admin-" + UUID.randomUUID();
        mvc.perform(post("/api/users").with(admin).contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"" + administrator + "\",\"password\":\"secure-password-123\",\"admin\":true}"))
            .andExpect(status().isCreated());
        mvc.perform(put("/api/users/" + administrator).with(admin).contentType(MediaType.APPLICATION_JSON)
            .content("{\"enabled\":false,\"admin\":false}"))
            .andExpect(status().isOk());
        mvc.perform(put("/api/users/alice").with(admin).contentType(MediaType.APPLICATION_JSON)
            .content("{\"enabled\":false,\"admin\":false}"))
            .andExpect(status().isConflict());
    }

    @Test void rejectsUnregisteredRedirectAndInvalidPkceMethod() throws Exception {
        mvc.perform(get("/oauth2/authorize").with(user("alice"))
            .queryParam("response_type", "code").queryParam("client_id", "loopback").queryParam("redirect_uri", "http://127.0.0.1:9001/callback")
            .queryParam("scope", "openid").queryParam("code_challenge", "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG")
            .queryParam("code_challenge_method", "S256")).andExpect(status().isBadRequest());
        mvc.perform(get("/oauth2/authorize").with(user("alice"))
            .queryParam("response_type", "code").queryParam("client_id", "web").queryParam("redirect_uri", "https://evil.test/callback")
            .queryParam("scope", "openid").queryParam("code_challenge", "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG")
            .queryParam("code_challenge_method", "S256"))
            .andExpect(status().isBadRequest());
        var invalid = mvc.perform(get("/oauth2/authorize").with(user("alice"))
            .queryParam("response_type", "code").queryParam("client_id", "web").queryParam("redirect_uri", "https://example.test/callback")
            .queryParam("scope", "openid").queryParam("code_challenge", "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG")
            .queryParam("code_challenge_method", "plain")).andReturn().getResponse();
        org.junit.jupiter.api.Assertions.assertTrue(invalid.getStatus() == 400 ||
            (invalid.getRedirectedUrl() != null && invalid.getRedirectedUrl().contains("error=")));
    }

    @Test void authorizationCodeWithPkceRefreshAndRevocation() throws Exception {
        String verifier = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~";
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        var response = mvc.perform(get("/oauth2/authorize").with(user("alice").roles("USER", "ADMIN"))
            .queryParam("response_type", "code").queryParam("client_id", "web").queryParam("redirect_uri", "https://example.test/callback")
            .queryParam("scope", "openid read admin").queryParam("state", "state123").queryParam("code_challenge", challenge).queryParam("code_challenge_method", "S256"))
            .andExpect(status().is3xxRedirection()).andReturn().getResponse();
        String code = UriComponentsBuilder.fromUri(URI.create(response.getRedirectedUrl())).build().getQueryParams().getFirst("code");
        org.junit.jupiter.api.Assertions.assertNotNull(code);
        var mismatchedVerifierResponse = mvc.perform(get("/oauth2/authorize").with(user("alice").roles("USER", "ADMIN"))
            .queryParam("response_type", "code").queryParam("client_id", "web").queryParam("redirect_uri", "https://example.test/callback")
            .queryParam("scope", "openid read admin").queryParam("state", "state456").queryParam("code_challenge", challenge).queryParam("code_challenge_method", "S256"))
            .andExpect(status().is3xxRedirection()).andReturn().getResponse();
        String mismatchedCode = UriComponentsBuilder.fromUri(URI.create(mismatchedVerifierResponse.getRedirectedUrl())).build().getQueryParams().getFirst("code");
        mvc.perform(post("/oauth2/token").with(httpBasic("web", "web-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "authorization_code").param("code", mismatchedCode)
            .param("redirect_uri", "https://example.test/callback").param("code_verifier", verifier + "wrong"))
            .andExpect(status().isBadRequest());
        var tokens = mvc.perform(post("/oauth2/token").with(httpBasic("web", "web-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "authorization_code").param("code", code)
            .param("redirect_uri", "https://example.test/callback").param("code_verifier", verifier))
            .andExpect(status().isOk()).andExpect(jsonPath("$.id_token").isNotEmpty()).andReturn().getResponse().getContentAsString();
        String refresh = mapper.readTree(tokens).get("refresh_token").asText();
        String access = mapper.readTree(tokens).get("access_token").asText();
        String keyId = Base64.getUrlDecoder().decode(access.split("\\.")[0]).length == 0 ? "" :
            mapper.readTree(Base64.getUrlDecoder().decode(access.split("\\.")[0])).get("kid").asText();
        org.junit.jupiter.api.Assertions.assertEquals("test", keyId);
        mvc.perform(get("/api/users").header("Authorization", "Bearer " + access)).andExpect(status().isOk());
        mvc.perform(post("/oauth2/introspect").with(httpBasic("web", "web-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("token", access))
            .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
        var refreshed = mvc.perform(post("/oauth2/token").with(httpBasic("web", "web-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "refresh_token").param("refresh_token", refresh))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String rotated = mapper.readTree(refreshed).get("refresh_token").asText();
        org.junit.jupiter.api.Assertions.assertNotEquals(refresh, rotated);
        var alice = users.loadUserByUsername("alice");
        try {
            users.updateUser(org.springframework.security.core.userdetails.User.withUserDetails(alice).authorities("ROLE_USER").build());
            mvc.perform(get("/api/users").header("Authorization", "Bearer " + access)).andExpect(status().isForbidden());
            String reducedTokens = mvc.perform(post("/oauth2/token").with(httpBasic("web", "web-secret"))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "refresh_token").param("refresh_token", rotated))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            String reducedAccess = mapper.readTree(reducedTokens).get("access_token").asText();
            rotated = mapper.readTree(reducedTokens).get("refresh_token").asText();
            mvc.perform(get("/api/users").header("Authorization", "Bearer " + reducedAccess)).andExpect(status().isForbidden());
            users.updateUser(org.springframework.security.core.userdetails.User.withUserDetails(alice).disabled(true).build());
            mvc.perform(get("/api/users").header("Authorization", "Bearer " + access)).andExpect(status().isForbidden());
            mvc.perform(post("/oauth2/token").with(httpBasic("web", "web-secret"))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "refresh_token").param("refresh_token", rotated))
                .andExpect(status().isBadRequest());
        } finally {
            users.updateUser(alice);
        }
        mvc.perform(post("/oauth2/revoke").with(httpBasic("web", "web-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("token", rotated)).andExpect(status().isOk());
        mvc.perform(post("/oauth2/introspect").with(httpBasic("web", "web-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("token", rotated))
            .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        mvc.perform(post("/oauth2/token").with(httpBasic("web", "web-secret"))
            .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("grant_type", "refresh_token").param("refresh_token", rotated))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/oauth2/introspect").contentType(MediaType.APPLICATION_FORM_URLENCODED).param("token", rotated)).andExpect(status().isUnauthorized());
    }
}
