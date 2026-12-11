package br.com.i9core.auth.oauth;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configuration.OAuth2AuthorizationServerConfiguration;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configurers.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationValidator;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.provisioning.JdbcUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.http.MediaType;

@Configuration
public class SecurityConfig {
    @Bean @Order(1)
    SecurityFilterChain authorizationServer(HttpSecurity http) throws Exception {
        var server = OAuth2AuthorizationServerConfigurer.authorizationServer();
        http.securityMatcher(server.getEndpointsMatcher()).with(server, configurer -> configurer
            .oidc(Customizer.withDefaults())
            .authorizationEndpoint(endpoint -> endpoint.authenticationProviders(providers -> providers.forEach(provider -> {
                if (provider instanceof OAuth2AuthorizationCodeRequestAuthenticationProvider codeProvider) {
                    codeProvider.setAuthenticationValidator(new OAuth2AuthorizationCodeRequestAuthenticationValidator().andThen(context -> {
                        OAuth2AuthorizationCodeRequestAuthenticationToken request = context.getAuthentication();
                        if (request.getRedirectUri() != null && !context.getRegisteredClient().getRedirectUris().contains(request.getRedirectUri())) {
                            throw new OAuth2AuthorizationCodeRequestAuthenticationException(
                                new OAuth2Error("invalid_request", "Unregistered redirect URI", null), null);
                        }
                    }));
                }
            }))))
            .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
            .exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
                new LoginUrlAuthenticationEntryPoint("/login"), new AndRequestMatcher(
                    new AntPathRequestMatcher("/oauth2/authorize"), new MediaTypeRequestMatcher(MediaType.TEXT_HTML))))
            .oauth2ResourceServer(resource -> resource.jwt(Customizer.withDefaults()));
        return http.build();
    }

    @Bean @Order(2)
    SecurityFilterChain api(HttpSecurity http, JwtAuthenticationConverter converter, JdbcUserDetailsManager users,
                            OAuth2AuthorizationService authorizations) throws Exception {
        http.securityMatcher("/api/**").authorizeHttpRequests(requests -> requests.anyRequest().access((authentication, context) -> {
                var authorities = authentication.get().getAuthorities();
                boolean permitted =
                    authorities.stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")) &&
                    authorities.stream().anyMatch(a -> a.getAuthority().equals("SCOPE_admin"));
                if (permitted) {
                    if (authentication.get() instanceof org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken jwt) {
                        var authorization = authorizations.findByToken(jwt.getToken().getTokenValue(), OAuth2TokenType.ACCESS_TOKEN);
                        permitted = authorization != null && authorization.getAccessToken() != null
                            && authorization.getAccessToken().isActive();
                    } else {
                        permitted = false;
                    }
                }
                if (permitted) {
                    try {
                        var current = users.loadUserByUsername(authentication.get().getName());
                        permitted = current.isEnabled() && current.getAuthorities().stream()
                            .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
                    } catch (org.springframework.security.core.userdetails.UsernameNotFoundException e) {
                        permitted = false;
                    }
                }
                return new org.springframework.security.authorization.AuthorizationDecision(permitted);
            }))
            .csrf(csrf -> csrf.disable()).sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt.jwtAuthenticationConverter(converter)));
        return http.build();
    }

    @Bean @Order(3)
    SecurityFilterChain login(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(requests -> requests.anyRequest().authenticated()).formLogin(Customizer.withDefaults());
        return http.build();
    }

    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
    @Bean
    org.springframework.security.core.session.SessionRegistry sessionRegistry(
            org.springframework.session.FindByIndexNameSessionRepository<? extends org.springframework.session.Session> sessions) {
        return new org.springframework.session.security.SpringSessionBackedSessionRegistry<>(sessions);
    }
    @Bean JdbcUserDetailsManager users(DataSource dataSource) { return new JdbcUserDetailsManager(dataSource); }
    @Bean RegisteredClientRepository clients(JdbcTemplate jdbc) { return new JdbcRegisteredClientRepository(jdbc); }
    @Bean OAuth2AuthorizationService authorizations(JdbcTemplate jdbc, RegisteredClientRepository clients) { return new JdbcOAuth2AuthorizationService(jdbc, clients); }
    @Bean OAuth2AuthorizationConsentService consents(JdbcTemplate jdbc, RegisteredClientRepository clients) { return new JdbcOAuth2AuthorizationConsentService(jdbc, clients); }
    @Bean AuthorizationServerSettings settings(@Value("${authentic.issuer}") String issuer) { return AuthorizationServerSettings.builder().issuer(issuer).build(); }

    @Bean JWKSource<SecurityContext> jwks(@Value("${authentic.keystore}") Resource file,
        @Value("${authentic.keystore-password}") String password, @Value("${authentic.key-alias}") String alias,
        @Value("${authentic.key-password}") String keyPassword) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream input = file.getInputStream()) { store.load(input, password.toCharArray()); }
        var key = (RSAPrivateKey) store.getKey(alias, keyPassword.toCharArray());
        var certificate = store.getCertificate(alias);
        if (key == null || certificate == null || !(certificate.getPublicKey() instanceof RSAPublicKey)) {
            throw new IllegalStateException("RSA signing key not found in keystore");
        }
        var keys = new java.util.ArrayList<com.nimbusds.jose.jwk.JWK>();
        keys.add(new RSAKey.Builder((RSAPublicKey) certificate.getPublicKey()).privateKey(key).keyID(alias).build());
        var aliases = store.aliases();
        while (aliases.hasMoreElements()) {
            String previousAlias = aliases.nextElement();
            if (previousAlias.equals(alias)) continue;
            var previous = store.getCertificate(previousAlias);
            if (previous != null && previous.getPublicKey() instanceof RSAPublicKey publicKey) {
                keys.add(new RSAKey.Builder(publicKey).keyID(previousAlias).build());
            }
        }
        return new ImmutableJWKSet<>(new JWKSet(keys));
    }

    @Bean JwtDecoder jwtDecoder(JWKSource<SecurityContext> jwks, @Value("${authentic.issuer}") String issuer,
                               @Value("${authentic.audience}") String audience) {
        NimbusJwtDecoder decoder = (NimbusJwtDecoder) OAuth2AuthorizationServerConfiguration.jwtDecoder(jwks);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), jwt ->
            jwt.getAudience().contains(audience) ? OAuth2TokenValidatorResult.success() :
                OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid audience", null))));
        return decoder;
    }

    @Bean OAuth2TokenCustomizer<JwtEncodingContext> tokenCustomizer(@Value("${authentic.audience}") String audience,
                                                                    @Value("${authentic.key-alias}") String keyAlias,
                                                                    JdbcUserDetailsManager users) {
        return context -> {
            context.getJwsHeader().keyId(keyAlias);
            org.springframework.security.core.userdetails.UserDetails currentUser = null;
            if (!org.springframework.security.oauth2.core.AuthorizationGrantType.CLIENT_CREDENTIALS.equals(context.getAuthorizationGrantType())) {
                String username = context.getAuthorization() != null
                    ? context.getAuthorization().getPrincipalName() : context.getPrincipal().getName();
                try {
                    currentUser = users.loadUserByUsername(username);
                } catch (org.springframework.security.core.userdetails.UsernameNotFoundException e) {
                    throw new org.springframework.security.oauth2.core.OAuth2AuthenticationException("invalid_grant");
                }
                if (!currentUser.isEnabled()) {
                    throw new org.springframework.security.oauth2.core.OAuth2AuthenticationException("invalid_grant");
                }
            }
            if (OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
                context.getClaims().audience(new java.util.ArrayList<>(List.of(audience)));
                if (currentUser != null) {
                    context.getClaims().claim("roles", currentUser.getAuthorities().stream()
                        .map(authority -> authority.getAuthority()).filter(role -> role.startsWith("ROLE_")).collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new)));
                }
            }
        };
    }

    @Bean JwtAuthenticationConverter jwtAuthenticationConverter() {
        var scopes = new JwtGrantedAuthoritiesConverter();
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            var authorities = new java.util.ArrayList<>(scopes.convert(jwt));
            List<String> roles = jwt.getClaimAsStringList("roles");
            if (roles != null) roles.forEach(role -> authorities.add(new SimpleGrantedAuthority(role)));
            return authorities;
        });
        return converter;
    }
}
