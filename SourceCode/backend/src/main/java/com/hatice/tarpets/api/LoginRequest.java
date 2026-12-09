package com.hatice.tarpets.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Data Transfer Object (DTO) for User Login Request.
// Handles authentication requests (JSON) sent by the client (Frontend).
// Spring MVC automatically maps the JSON body to these fields (Data Binding).
public class LoginRequest {

    // User's email address (Key credential for login)
    @Email
    @NotBlank
    @Size(max = 254)
    private String email;

    // User's password
    @NotBlank
    @Size(max = 72)
    private String password;

    // ---------- GETTERS & SETTERS ----------

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}