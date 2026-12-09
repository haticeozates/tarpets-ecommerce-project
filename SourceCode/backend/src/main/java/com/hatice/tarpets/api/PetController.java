package com.hatice.tarpets.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/pets")
class PetController {
    record PetInput(@NotBlank @Size(max = 80) String name, @NotBlank @Size(max = 30) String type) {}

    private final PetRepository pets;
    private final UserRepository users;

    PetController(PetRepository pets, UserRepository users) {
        this.pets = pets;
        this.users = users;
    }

    @GetMapping
    List<StoreViews.PetView> ownPets(@AuthenticationPrincipal Jwt token) {
        return pets.findByUserId(JwtUtil.userId(token)).stream().map(StoreViews::pet).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    StoreViews.PetView create(@Valid @RequestBody PetInput input, @AuthenticationPrincipal Jwt token) {
        return StoreViews.pet(pets.save(new Pet(input.name().strip(), input.type().strip(),
                users.getReferenceById(JwtUtil.userId(token)))));
    }

    @PutMapping("/{id}")
    @Transactional
    StoreViews.PetView update(@PathVariable Long id, @Valid @RequestBody PetInput input,
                              @AuthenticationPrincipal Jwt token) {
        var pet = ownedPet(id, token);
        pet.setName(input.name().strip());
        pet.setType(input.type().strip());
        return StoreViews.pet(pet);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void delete(@PathVariable Long id, @AuthenticationPrincipal Jwt token) {
        pets.delete(ownedPet(id, token));
    }

    private Pet ownedPet(Long id, Jwt token) {
        return pets.findByIdAndUserId(id, JwtUtil.userId(token))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
