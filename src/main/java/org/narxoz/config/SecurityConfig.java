package org.narxoz.config;

import org.narxoz.handler.ApiSecurityHandlers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain chain(HttpSecurity http, ApiSecurityHandlers handlers) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                            .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/register")
                            .permitAll()
                            .requestMatchers(HttpMethod.GET,
                                    "/actuator/health",
                                    "/", "/index.html", "/register.html", "/registration.js", "/auth-form.js",
                                    "/app.css", "/app.js", "/router.js", "/api-session.js", "/ui.js", "/parcel-status.js",
                                    "/parcels.js", "/warehouse.js", "/tariffs.js", "/parcel-labels.js", "/parcel-scanning.js", "/camera-scanner.js",
                                    "/notification-center.js", "/skyline.png",
                                    "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**")
                            .permitAll()
                            .requestMatchers(HttpMethod.GET, "/actuator/info").hasRole("ADMIN")
                            // These exact paths are excluded from Actuator and should resolve to 404.
                            .requestMatchers(HttpMethod.GET, "/actuator/env", "/actuator/metrics", "/actuator/heapdump")
                            .permitAll()
                            .requestMatchers(HttpMethod.GET, "/api/v1/admin/operators").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.POST, "/api/v1/admin/operators").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.PATCH, "/api/v1/admin/operators/*").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.POST, "/api/v1/delivery-tariffs/quote")
                            .hasAnyRole("CLIENT", "OPERATOR", "ADMIN")
                            .requestMatchers(HttpMethod.GET, "/api/v1/delivery-tariffs").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.POST, "/api/v1/delivery-tariffs").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.PUT, "/api/v1/delivery-tariffs/*").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.PUT, "/api/v1/parcels/*/delivery-price").hasAnyRole("OPERATOR", "ADMIN")
                            .requestMatchers(HttpMethod.GET, "/api/v1/me/warehouse-address").hasRole("CLIENT")
                            .requestMatchers(HttpMethod.GET, "/api/v1/clients/by-code/*").hasRole("OPERATOR")
                            .requestMatchers(HttpMethod.POST, "/api/v1/parcels").hasRole("CLIENT")
                            .requestMatchers(HttpMethod.POST, "/api/v1/parcels/on-behalf").hasRole("OPERATOR")
                            .requestMatchers(HttpMethod.PUT, "/api/v1/parcels/*/details").hasRole("OPERATOR")
                            .requestMatchers(HttpMethod.PUT, "/api/v1/parcels/*/status").hasRole("OPERATOR")
                            .requestMatchers(HttpMethod.GET, "/api/v1/parcels/*/transitions").hasRole("OPERATOR")
                            .requestMatchers(HttpMethod.GET, "/api/v1/parcels/*/history")
                            .hasAnyRole("CLIENT", "OPERATOR", "ADMIN")
                            .requestMatchers(HttpMethod.GET, "/api/v1/parcels", "/api/v1/parcels/{id}",
                                    "/api/v1/parcels/lookup", "/api/v1/parcels/summary", "/api/v1/parcels/*/label/qr",
                                    "/api/v1/parcels/*/label/barcode")
                            .hasAnyRole("CLIENT", "OPERATOR", "ADMIN")
                            .requestMatchers(HttpMethod.GET, "/api/v1/facilities").hasAnyRole("OPERATOR", "ADMIN")
                            .requestMatchers(HttpMethod.POST, "/api/v1/facilities").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.PUT, "/api/v1/facilities/{id}").hasRole("ADMIN")
                            .requestMatchers(HttpMethod.GET, "/api/v1/notifications", "/api/v1/notifications/unread-count")
                            .hasAnyRole("CLIENT", "OPERATOR", "ADMIN")
                            .requestMatchers(HttpMethod.PATCH, "/api/v1/notifications/*/read", "/api/v1/notifications/read-all")
                            .hasAnyRole("CLIENT", "OPERATOR", "ADMIN")
                            .requestMatchers(HttpMethod.GET, "/api/me").hasAnyRole("CLIENT", "OPERATOR", "ADMIN")
                            .anyRequest().denyAll())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(handlers)
                        .accessDeniedHandler(handlers))
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(rolesConverter()))
                        .authenticationEntryPoint(handlers)
                        .accessDeniedHandler(handlers));
        return http.build();
    }

    /** Convert a stored role such as ADMIN to a Spring Security authority such as ROLE_ADMIN. */
    private JwtAuthenticationConverter rolesConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("roles");
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }
}
