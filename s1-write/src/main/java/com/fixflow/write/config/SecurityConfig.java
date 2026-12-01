package com.fixflow.write.config;

import com.fixflow.contracts.model.Role;
import com.fixflow.write.auth.JwtService;
import com.fixflow.write.error.ErrorResponseWriter;
import com.fixflow.write.webhook.WebhookProperties;
import com.fixflow.write.webhook.WebhookSecretFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.List;

/**
 * Stateless JWT security for S1, with the role rules for every endpoint in one place.
 *
 * <ul>
 *   <li>{@code POST /auth/login}, {@code GET /actuator/health}: everyone</li>
 *   <li>{@code POST /auth/users}, {@code POST /machines}, {@code PUT} and {@code DELETE /machines/{id}}: MANAGER</li>
 *   <li>{@code POST /reports}: TECHNICIAN or MANAGER</li>
 *   <li>{@code /internal/**} (S2's webhook): the {@code X-Webhook-Secret} header, see {@link #internalFilterChain}</li>
 *   <li>anything else: any valid token</li>
 * </ul>
 *
 * A missing, invalid or expired token gets {@code 401}; the client signs the user out on it, so a logged-in user
 * without the right role gets {@code 403} instead.
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class, WebhookProperties.class})
public class SecurityConfig {

    private static final String MANAGER = Role.MANAGER.name();
    private static final String TECHNICIAN = Role.TECHNICIAN.name();

    /**
     * {@code /internal/**} is for S2 only: authenticated by {@code X-Webhook-Secret}, never by a JWT, and no CORS
     * (browsers have no business calling it).
     */
    @Bean
    @Order(1)
    SecurityFilterChain internalFilterChain(HttpSecurity http, ErrorResponseWriter errors, WebhookProperties webhook)
            throws Exception {
        http
                .securityMatcher("/internal/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .addFilterBefore(new WebhookSecretFilter(webhook), AuthorizationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .anyRequest().hasRole(WebhookSecretFilter.ROLE))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, e) ->
                                errors.write(request, response, HttpStatus.UNAUTHORIZED, "Missing or wrong X-Webhook-Secret"))
                        .accessDeniedHandler((request, response, e) ->
                                errors.write(request, response, HttpStatus.UNAUTHORIZED, "Missing or wrong X-Webhook-Secret")));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain securityFilterChain(HttpSecurity http, ErrorResponseWriter errors) throws Exception {
        http
                .csrf(csrf -> csrf.disable()) // no cookies: the token travels in a header
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .authorizeHttpRequests(auth -> auth
                        // The second dispatch of an async request (uploads) and error pages were already authorized
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll() // CORS preflights
                        .requestMatchers("/error").permitAll()
                        // Login is the only endpoint open to everyone, plus the health check for Docker
                        .requestMatchers(HttpMethod.POST, "/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        // Managers create accounts and manage machines
                        .requestMatchers(HttpMethod.POST, "/auth/users").hasRole(MANAGER)
                        .requestMatchers(HttpMethod.POST, "/machines").hasRole(MANAGER)
                        .requestMatchers(HttpMethod.PUT, "/machines/*").hasRole(MANAGER)
                        .requestMatchers(HttpMethod.DELETE, "/machines/*").hasRole(MANAGER)
                        // Both roles upload reports
                        .requestMatchers(HttpMethod.POST, "/reports").hasAnyRole(TECHNICIAN, MANAGER)
                        // Anything else needs a valid token; unknown paths then get 404
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint((request, response, e) ->
                                errors.write(request, response, HttpStatus.UNAUTHORIZED, "Missing, invalid or expired token"))
                        .accessDeniedHandler((request, response, e) ->
                                errors.write(request, response, HttpStatus.FORBIDDEN, "Your role is not allowed to do this")))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, e) ->
                                errors.write(request, response, HttpStatus.UNAUTHORIZED, "Missing, invalid or expired token"))
                        .accessDeniedHandler((request, response, e) ->
                                errors.write(request, response, HttpStatus.FORBIDDEN, "Your role is not allowed to do this")));
        return http.build();
    }

    @Bean
    JwtDecoder jwtDecoder(JwtService jwtService) {
        return jwtService.decoder();
    }

    /** The {@code role} claim ({@code TECHNICIAN} or {@code MANAGER}) becomes the authority {@code ROLE_<role>}. */
    private static JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(JwtService.ROLE_CLAIM);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(CorsProperties properties) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(properties.allowedOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cors.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }
}
