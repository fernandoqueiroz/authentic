package br.com.i9core.auth.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.JdbcUserDetailsManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/users")
public class UserController {
    private final JdbcUserDetailsManager users;
    private final PasswordEncoder encoder;
    private final JdbcTemplate jdbc;

    public UserController(JdbcUserDetailsManager users, PasswordEncoder encoder, JdbcTemplate jdbc) {
        this.users = users;
        this.encoder = encoder;
        this.jdbc = jdbc;
    }

    public record UserRequest(@NotBlank @Size(max=100) String username, @NotBlank @Size(min=12,max=72) String password, boolean admin) {}
    public record UserResponse(String username, boolean enabled, List<String> roles) {}
    public record UpdateRequest(boolean enabled, boolean admin) {}
    public record PasswordRequest(@NotBlank @Size(min=12,max=72) String password) {}

    @GetMapping
    public List<UserResponse> list() {
        return jdbc.queryForList("select username from users order by username", String.class).stream().map(this::get).toList();
    }

    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public UserResponse create(@Valid @RequestBody UserRequest request) {
        if (users.userExists(request.username())) throw new ResponseStatusException(HttpStatus.CONFLICT, "User already exists");
        users.createUser(User.withUsername(request.username()).password(encoder.encode(request.password()))
            .roles(request.admin() ? new String[]{"USER", "ADMIN"} : new String[]{"USER"}).build());
        return get(request.username());
    }

    @GetMapping("/{username}")
    public UserResponse get(@PathVariable String username) {
        if (!users.userExists(username)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var user = users.loadUserByUsername(username);
        return new UserResponse(user.getUsername(), user.isEnabled(), user.getAuthorities().stream().map(a -> a.getAuthority()).toList());
    }

    @PutMapping("/{username}") @Transactional
    public UserResponse update(@PathVariable String username, @RequestBody UpdateRequest request) {
        if (!users.userExists(username)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var current = users.loadUserByUsername(username);
        if (current.isEnabled() && current.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"))
                && (!request.enabled() || !request.admin())) {
            var locked = jdbc.queryForList("select u.username from users u join authorities a on a.username=u.username where u.enabled=true and a.authority='ROLE_ADMIN' for update", String.class);
            if (locked.size() <= 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "At least one enabled administrator is required");
        }
        users.updateUser(User.withUsername(username).password(current.getPassword()).disabled(!request.enabled())
            .roles(request.admin() ? new String[]{"USER", "ADMIN"} : new String[]{"USER"}).build());
        return get(username);
    }

    @PutMapping("/{username}/password") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@PathVariable String username, @Valid @RequestBody PasswordRequest request) {
        if (!users.userExists(username)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var current = users.loadUserByUsername(username);
        users.updateUser(User.withUserDetails(current).password(encoder.encode(request.password())).build());
    }
}
