package edu.netwatch.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import edu.netwatch.config.Settings;
import edu.netwatch.exception.Errors.Body;
import edu.netwatch.repository.DeviceRepository;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.*;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

@Configuration
public class SecurityConfig {
    @Bean
    SecretKey signingKey(Settings settings) {
        return new SecretKeySpec(settings.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    JwtEncoder encoder(SecretKey key) { return new NimbusJwtEncoder(new ImmutableSecret<>(key)); }

    @Bean
    JwtDecoder decoder(SecretKey key) {
        var decoder = NimbusJwtDecoder.withSecretKey(key).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer("netwatch"));
        return decoder;
    }

    private JwtAuthenticationConverter rolesFromToken() {
        var roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, DeviceRepository devices, ObjectMapper json) throws Exception {
        var bearer = new DefaultBearerTokenResolver();
        AuthenticationEntryPoint unauthorized = (r, s, ex) -> reject(json, r, s, HttpStatus.UNAUTHORIZED);
        AccessDeniedHandler forbidden = (r, s, ex) -> reject(json, r, s, HttpStatus.FORBIDDEN);
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                    .requestMatchers(HttpMethod.POST, "/api/login", "/api/devices").permitAll()
                    .requestMatchers("/api/device/**").hasAuthority("DEVICE")
                    .requestMatchers(HttpMethod.DELETE, "/api/devices/*").hasRole("ADMIN")
                    .requestMatchers(HttpMethod.POST, "/api/devices/*/commands").hasRole("ADMIN")
                    .anyRequest().hasAnyRole("OPERATOR", "ADMIN"))
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(rolesFromToken()))
                    .bearerTokenResolver(r -> {
                        if (r.getRequestURI().equals("/ws/events")) return r.getParameter("token");
                        if (r.getRequestURI().startsWith("/api/device/")) return null;
                        return bearer.resolve(r);
                    })
                    .authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .addFilterBefore(new DeviceKeyFilter(devices, json), BearerTokenAuthenticationFilter.class)
                .build();
    }

    static void reject(ObjectMapper json, HttpServletRequest request, HttpServletResponse response, HttpStatus status)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), new Body(status, status.getReasonPhrase(), request));
    }
}
