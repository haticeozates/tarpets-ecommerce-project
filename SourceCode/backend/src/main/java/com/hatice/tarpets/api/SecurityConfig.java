package com.hatice.tarpets.api;

import java.util.List;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecurityConfig {
    @Bean
    org.springframework.security.crypto.password.PasswordEncoder passwordEncoder() {
        return new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, JwtUtil jwt, UserRepository users,
                                    CloudDemoAccess cloudDemoAccess) throws Exception {
        AuthorizationManager<RequestAuthorizationContext> currentAdmin = (authentication, context) -> {
            var account = authentication.get();
            boolean admin = account instanceof JwtAuthenticationToken session
                    && session.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_ADMIN"))
                    && users.findById(JwtUtil.userId(session.getToken())).filter(user -> "ADMIN".equals(user.getRole())).isPresent();
            return new AuthorizationDecision(admin);
        };
        var authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("role");
        authorities.setAuthorityPrefix("ROLE_");
        var authentication = new JwtAuthenticationConverter();
        authentication.setJwtGrantedAuthoritiesConverter(authorities);
        return http.cors(cors -> {})
                .csrf(csrf -> csrf.disable())
                .addFilterBefore(new RequestLimits(cloudDemoAccess), BearerTokenAuthenticationFilter.class)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(routes -> routes
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/login", "/api/register", "/api/stripe/webhook", "/api/cart-quote").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/products", "/api/products/**", "/api/checkout-mode").permitAll()
                        .requestMatchers("/api/admin/**").access(currentAdmin)
                        .requestMatchers(HttpMethod.GET, "/api/orders").access(currentAdmin)
                        .requestMatchers(HttpMethod.POST, "/api/products").access(currentAdmin)
                        .requestMatchers(HttpMethod.PUT, "/api/products/*", "/api/products/*/price", "/api/products/*/stock").access(currentAdmin)
                        .requestMatchers(HttpMethod.DELETE, "/api/products/*").access(currentAdmin)
                        .requestMatchers("/api/users/*", "/api/orders/user/*", "/api/create-checkout-session",
                                "/api/checkout/**", "/pets", "/pets/*").authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(resource -> resource.jwt(token -> token.decoder(jwt.decoder())
                        .jwtAuthenticationConverter(authentication)))
                .build();
    }

    @Bean
    UrlBasedCorsConfigurationSource corsConfigurationSource(@Value("${tarpets.cors.origin}") String origin) {
        var cors = new CorsConfiguration();
        if (!origin.isBlank()) {
            var uri = java.net.URI.create(origin);
            if (!List.of("http", "https").contains(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || !uri.getRawPath().isEmpty()) {
                throw new IllegalArgumentException("TARPETS_FRONTEND_ORIGIN must be an HTTP origin");
            }
            cors.setAllowedOrigins(List.of(origin));
        }
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }
}
