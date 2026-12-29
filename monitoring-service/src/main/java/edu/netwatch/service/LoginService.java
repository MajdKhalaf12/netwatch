package edu.netwatch.service;

import edu.netwatch.config.Settings;
import edu.netwatch.dto.Api.*;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.*;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class LoginService {
    private final Settings settings;
    private final JwtEncoder encoder;
    private final AuthenticationManager authentication;

    public LoginService(Settings settings, JwtEncoder encoder) {
        this.settings = settings;
        this.encoder = encoder;
        var bcrypt = new BCryptPasswordEncoder();
        var users = new InMemoryUserDetailsManager();
        users.createUser(User.withUsername(settings.operator().username())
                .password(bcrypt.encode(settings.operator().password())).authorities("OPERATOR").build());
        users.createUser(User.withUsername(settings.admin().username())
                .password(bcrypt.encode(settings.admin().password())).authorities("ADMIN").build());
        var provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(bcrypt);
        authentication = new ProviderManager(provider);
    }

    public Token login(Login credentials) {
        try {
            var auth = authentication.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                    credentials.username(), credentials.password()));
            Instant now = Instant.now();
            Instant expires = now.plus(settings.tokenLifetime());
            var claims = JwtClaimsSet.builder().issuer("netwatch").subject(auth.getName())
                    .issuedAt(now).expiresAt(expires)
                    .claim("roles", AuthorityUtils.authorityListToSet(auth.getAuthorities())).build();
            var header = JwsHeader.with(MacAlgorithm.HS256).build();
            return new Token(encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue(), expires);
        } catch (AuthenticationException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }
    }
}
