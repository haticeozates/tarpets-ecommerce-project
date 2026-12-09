package com.hatice.tarpets.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class AuthController {
    record Registration(@NotBlank @Size(max = 100) String name,
                        @NotBlank @Email @Size(max = 254) String email,
                        @NotBlank @Size(min = 8, max = 72) String password,
                        @Pattern(regexp = "[0-9+(). -]{7,32}") String phone,
                        @Size(max = 140) String petType,
                        @Size(max = 10) List<@NotNull @Valid RegistrationPet> pets) {}

    record RegistrationPet(@NotBlank @Size(max = 80) String name,
                           @NotBlank @Pattern(regexp = "cat|dog|bird|fish|rodent|reptile|other") String type) {}

    private static final List<String> PET_TYPES = List.of("cat", "dog", "bird", "fish", "rodent", "reptile", "other");
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final JwtUtil jwt;
    private final String dummyHash;
    private final CloudDemoAccess cloudDemo;

    AuthController(UserRepository users, PasswordEncoder passwords, JwtUtil jwt, CloudDemoAccess cloudDemo) {
        this.users = users;
        this.passwords = passwords;
        this.jwt = jwt;
        this.cloudDemo = cloudDemo;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void register(@Valid @RequestBody Registration input) {
        if (input.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var user = new User();
        user.setFullName(input.name().strip());
        user.setEmail(input.email().strip().toLowerCase(Locale.ROOT));
        if (cloudDemo.enabled() && (!user.getEmail().endsWith(".test")
                || input.phone() != null && !input.phone().matches("0555000[0-9]{4}"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        user.setPhoneNumber(input.phone());
        user.setRole("USER");
        user.setPassword(passwords.encode(input.password()));
        if (input.pets() != null && !input.pets().isEmpty()) {
            for (var pet : input.pets()) {
                user.getPets().add(new Pet(pet.name().strip(), pet.type(), user));
            }
        } else if (input.petType() != null && !input.petType().isBlank()) {
            var types = Arrays.stream(input.petType().split(",")).map(String::strip).distinct().toList();
            if (types.size() > 7 || types.stream().anyMatch(t -> !PET_TYPES.contains(t.toLowerCase(Locale.ROOT)))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            for (String type : types) {
                user.getPets().add(new Pet("My " + type, type, user));
            }
        }
        try {
            if (!users.existsByEmail(user.getEmail())) users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            if (!users.existsByEmail(user.getEmail())) throw e;
        }
    }

    @PostMapping("/login")
    @Transactional(readOnly = true)
    AuthResponse login(@Valid @RequestBody LoginRequest input) {
        var user = users.findByEmailFetchPets(input.getEmail().strip().toLowerCase(Locale.ROOT)).orElse(null);
        if (input.getPassword().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        boolean match = passwords.matches(input.getPassword(), user == null ? dummyHash : user.getPassword());
        if (!match || user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return response(user);
    }

    private AuthResponse response(User user) {
        var view = StoreViews.user(user);
        var response = new AuthResponse();
        response.setToken(jwt.generateToken(user.getId(), user.getRole()));
        response.setId(view.id());
        response.setName(view.name());
        response.setEmail(view.email());
        response.setPhone(view.phone());
        response.setRole(view.role());
        response.setPets(view.pets().stream().map(p -> java.util.Map.<String, Object>of(
                "id", p.id(), "name", p.name(), "type", p.type())).toList());
        response.setPetCount(view.petCount());
        response.setPetTypeCounts(view.petTypeCounts());
        return response;
    }
}
