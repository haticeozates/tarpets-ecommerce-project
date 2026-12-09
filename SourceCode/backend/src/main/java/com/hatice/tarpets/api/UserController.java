package com.hatice.tarpets.api;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class UserController {
    private final UserRepository users;

    UserController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/admin/users")
    @Transactional(readOnly = true)
    List<StoreViews.UserView> allUsers() {
        return users.findAll().stream().map(StoreViews::user).toList();
    }

    @GetMapping("/users/{id}")
    @Transactional(readOnly = true)
    StoreViews.UserView ownProfile(@PathVariable Long id, @AuthenticationPrincipal Jwt token) {
        if (!id.equals(JwtUtil.userId(token))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return users.findById(id).map(StoreViews::user)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
