package co.fumigaplagas.platform.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;

/**
 * ADR-005: token de servicio a servicio (rol SERVICE, 5 minutos) para leer datos de otro servicio sin un usuario de por medio,
 * p. ej. documents leyendo la orden finalizada. Solo las rutas de lectura que lo permiten explicitamente lo aceptan.
 */
public final class ServiceTokens {
    private static final Duration TTL = Duration.ofMinutes(5);
    private final SecretKey key;
    private final String service;

    public ServiceTokens(String secret, String service) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.service = service;
    }

    public String bearer() {
        Instant now = Instant.now();
        return "Bearer " + Jwts.builder().issuer("fumiga-plagas")
                .subject(UUID.nameUUIDFromBytes(service.getBytes(StandardCharsets.UTF_8)).toString())
                .claim("role", "SERVICE").claim("name", service)
                .issuedAt(Date.from(now)).expiration(Date.from(now.plus(TTL)))
                .signWith(key).compact();
    }
}
