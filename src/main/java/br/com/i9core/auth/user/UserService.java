package br.com.i9core.auth.user;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.JdbcUserDetailsManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UserService {
    private final JdbcUserDetailsManager users;
    private final PasswordEncoder encoder;
    private final JdbcTemplate jdbc;

    public UserService(JdbcUserDetailsManager users, PasswordEncoder encoder, JdbcTemplate jdbc) {
        this.users = users;
        this.encoder = encoder;
        this.jdbc = jdbc;
    }

    public List<UserDetails> list() {
        return jdbc.queryForList("select username from users order by username", String.class).stream()
            .map(users::loadUserByUsername).toList();
    }

    public UserDetails get(String username) {
        if (!users.userExists(username)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return users.loadUserByUsername(username);
    }

    public UserDetails create(String username, String password, boolean admin) {
        if (users.userExists(username)) throw new ResponseStatusException(HttpStatus.CONFLICT, "User already exists");
        users.createUser(User.withUsername(username).password(encoder.encode(password))
            .roles(admin ? new String[]{"USER", "ADMIN"} : new String[]{"USER"}).build());
        return get(username);
    }

    @Transactional
    public UserDetails update(String username, boolean enabled, boolean admin) {
        UserDetails current = get(username);
        if (current.isEnabled() && current.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"))
                && (!enabled || !admin)) {
            var enabledAdmins = jdbc.queryForList(
                "select u.username from users u join authorities a on a.username=u.username where u.enabled=true and a.authority='ROLE_ADMIN' for update",
                String.class);
            if (enabledAdmins.size() <= 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "At least one enabled administrator is required");
            }
        }
        users.updateUser(User.withUsername(username).password(current.getPassword()).disabled(!enabled)
            .roles(admin ? new String[]{"USER", "ADMIN"} : new String[]{"USER"}).build());
        if (current.isEnabled() && !enabled) {
            revokeAccess(username);
        }
        return get(username);
    }

    @Transactional
    public void changePassword(String username, String password) {
        UserDetails current = get(username);
        users.updateUser(User.withUserDetails(current).password(encoder.encode(password)).build());
        revokeAccess(username);
    }

    @Transactional
    public void revokeAccess(String username) {
        get(username);
        jdbc.update("delete from SPRING_SESSION where PRINCIPAL_NAME = ?", username);
        jdbc.update("delete from oauth2_authorization where principal_name = ? and authorization_grant_type <> 'client_credentials'", username);
    }
}
