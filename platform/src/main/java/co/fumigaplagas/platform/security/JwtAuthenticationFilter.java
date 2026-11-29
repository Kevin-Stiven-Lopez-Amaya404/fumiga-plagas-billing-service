package co.fumigaplagas.platform.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Valida el Bearer JWT emitido por iam y deja un AuthUser en el contexto de seguridad. Token invalido = anonimo (401 aguas abajo). */
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final SecretKey key;

    public JwtAuthenticationFilter(String secret) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            try {
                Claims c = Jwts.parser().verifyWith(key).requireIssuer("fumiga-plagas").build()
                        .parseSignedClaims(header.substring(7)).getPayload();
                String role = c.get("role", String.class);
                AuthUser user = new AuthUser(UUID.fromString(c.getSubject()), role,
                        uuidOrNull(c.get("customerId", String.class)), uuidOrNull(c.get("technicianId", String.class)),
                        sites(c.get("sites")));
                var auth = new UsernamePasswordAuthenticationToken(user, null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + role)));
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (JwtException | IllegalArgumentException e) {
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(request, response);
    }

    /** Claim "sites" (RN-IAM-02): lista de UUID en texto. Sin claim = ninguna sede. */
    private static List<UUID> sites(Object claim) {
        return claim instanceof List<?> list ? list.stream().map(o -> UUID.fromString(String.valueOf(o))).toList() : List.of();
    }

    private static UUID uuidOrNull(String value) {
        return value == null ? null : UUID.fromString(value);
    }
}
