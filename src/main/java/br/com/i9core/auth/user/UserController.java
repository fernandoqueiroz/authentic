package br.com.i9core.auth.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
public class UserController {
    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
    }

    public record UserRequest(@NotBlank @Size(max = 100) String username,
                              @NotBlank @Size(min = 12, max = 72) String password, boolean admin) {}
    public record UserResponse(String username, boolean enabled, List<String> roles) {}
    public record UpdateRequest(boolean enabled, boolean admin) {}
    public record PasswordRequest(@NotBlank @Size(min = 12, max = 72) String password) {}

    @GetMapping
    public List<UserResponse> list() {
        return users.list().stream().map(UserController::response).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse create(@Valid @RequestBody UserRequest request) {
        return response(users.create(request.username(), request.password(), request.admin()));
    }

    @GetMapping("/{username}")
    public UserResponse get(@PathVariable String username) {
        return response(users.get(username));
    }

    @PutMapping("/{username}")
    public UserResponse update(@PathVariable String username, @RequestBody UpdateRequest request) {
        return response(users.update(username, request.enabled(), request.admin()));
    }

    @PutMapping("/{username}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@PathVariable String username, @Valid @RequestBody PasswordRequest request) {
        users.changePassword(username, request.password());
    }

    @PostMapping("/{username}/revoke-access")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeAccess(@PathVariable String username) {
        users.revokeAccess(username);
    }

    private static UserResponse response(UserDetails user) {
        return new UserResponse(user.getUsername(), user.isEnabled(), user.getAuthorities().stream()
            .map(authority -> authority.getAuthority()).toList());
    }
}
