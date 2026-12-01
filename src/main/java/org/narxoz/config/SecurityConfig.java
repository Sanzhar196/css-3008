package org.narxoz.config;

import org.narxoz.handler.ApiSecurityHandlers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.MvcRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.web.servlet.handler.HandlerMappingIntrospector;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain chain(HttpSecurity http, ApiSecurityHandlers handlers,
                             HandlerMappingIntrospector introspector, Environment environment) throws Exception {
        var mvc = new MvcRequestMatcher.Builder(introspector);
        var unsupportedApiCall = new AndRequestMatcher(mvc.pattern("/api/v1/**"),
                new NegatedRequestMatcher(new OrRequestMatcher(
                        mvc.pattern(HttpMethod.POST, "/api/v1/purchase-requests"),
                        mvc.pattern(HttpMethod.GET, "/api/v1/purchase-requests/{id}"))));

        http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll();
                    if (environment.matchesProfiles(RegistrationUsers.PROFILE)) {
                        auth.requestMatchers(HttpMethod.POST, "/api/v1/auth/register").permitAll()
                                .requestMatchers(HttpMethod.GET, "/register.html", "/registration.js").permitAll();
                    }
                    auth.requestMatchers(HttpMethod.GET,
                                    "/actuator/health",
                                    "/", "/index.html", "/app.css", "/app.js", "/skyline.png",
                                    "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**")
                            .permitAll()
                            // These exact paths are excluded from Actuator and should resolve to 404.
                            .requestMatchers(HttpMethod.GET, "/actuator/env", "/actuator/metrics", "/actuator/heapdump")
                            .permitAll()
                            .requestMatchers(HttpMethod.POST, "/api/v1/purchase-requests/*/approve")
                            .hasRole("MANAGER")
                            .requestMatchers(unsupportedApiCall).denyAll()
                            .requestMatchers("/api/v1/**").hasAnyRole("CLERK", "MANAGER")
                            .requestMatchers(HttpMethod.GET, "/api/me").hasAnyRole("CLERK", "MANAGER")
                            .anyRequest().denyAll();
                })
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(handlers)
                        .accessDeniedHandler(handlers))
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(rolesConverter()))
                        .authenticationEntryPoint(handlers)
                        .accessDeniedHandler(handlers));
        return http.build();
    }

    /** The roles claim holds CLERK or MANAGER. hasRole("MANAGER") looks for ROLE_MANAGER. */
    private JwtAuthenticationConverter rolesConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("roles");
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }
}
