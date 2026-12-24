package com.reference.graphql.infrastructure.security;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Stateless JWT security with role-based access (ADMIN, USER) and rate limiting.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(SecurityUsersProperties.class)
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwtService,
                                                   ProblemDetailsAuthHandlers authHandlers,
                                                   @Value("${app.rate-limit.login-per-minute:5}") long loginPerMinute,
                                                   @Value("${app.rate-limit.api-per-minute:100}") long apiPerMinute,
                                                   @Value("${app.rate-limit.trust-forwarded-header:false}") boolean trustXff) throws Exception {
        return http
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()   // SSE/async completions, error pages
                .requestMatchers("/api/v1/auth/token", "/error",
                    "/actuator/health/**", "/actuator/info", "/actuator/prometheus",
                    "/swagger-ui/**", "/swagger-ui.html", "/api-docs/**").permitAll()
                .requestMatchers("/graphiql/**", "/graphql", "/graphql-ws/**").permitAll()   // field-level rules via @PreAuthorize in resolvers
                .anyRequest().authenticated())
            .exceptionHandling(e -> e.authenticationEntryPoint(authHandlers).accessDeniedHandler(authHandlers))
            .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives(
                // esm.sh serves GraphiQL and its editor workers
                "default-src 'self'; script-src 'self' 'unsafe-inline' https://esm.sh; "
                + "style-src 'self' 'unsafe-inline' https://esm.sh; font-src 'self' data: https://esm.sh; "
                + "img-src 'self' data:; worker-src 'self' blob: https://esm.sh; "
                + "connect-src 'self' ws: wss: https://esm.sh; frame-ancestors 'none'")))
            .addFilterBefore(new RateLimitFilter(loginPerMinute, apiPerMinute, trustXff), UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(new JwtAuthenticationFilter(jwtService, false), UsernamePasswordAuthenticationFilter.class)
            .build();
    }

    @Bean
    public UserDetailsService userDetailsService(SecurityUsersProperties props, PasswordEncoder encoder, Environment environment) {
        DemoPasswordGuard.check(props, environment);
        InMemoryUserDetailsManager manager = new InMemoryUserDetailsManager();
        props.users().forEach(u -> manager.createUser(User.withUsername(u.username())
            .password(encoder.encode(u.password()))
            .roles(u.roles().toArray(String[]::new))
            .build()));
        return manager;
    }

    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService users, PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(encoder);
        return new ProviderManager(provider);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
