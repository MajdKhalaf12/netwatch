package edu.netwatch.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.netwatch.repository.DeviceRepository;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class DeviceKeyFilter extends OncePerRequestFilter {
    public record Identity(String id, String hash) {}
    private final DeviceRepository devices;
    private final ObjectMapper json;

    DeviceKeyFilter(DeviceRepository devices, ObjectMapper json) {
        this.devices = devices;
        this.json = json;
    }

    public static String hash(String key) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getServletPath().startsWith("/api/device/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader("X-Device-Key");
        if (key != null && !key.isBlank()) {
            String hash = hash(key);
            var id = devices.identify(hash);
            if (id.isPresent()) {
                var auth = UsernamePasswordAuthenticationToken.authenticated(
                        new Identity(id.get(), hash), null, List.of(new SimpleGrantedAuthority("DEVICE")));
                SecurityContextHolder.getContext().setAuthentication(auth);
                chain.doFilter(request, response);
                return;
            }
        }
        SecurityConfig.reject(json, request, response, HttpStatus.UNAUTHORIZED);
    }
}
