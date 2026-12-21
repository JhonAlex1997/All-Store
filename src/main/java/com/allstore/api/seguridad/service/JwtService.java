package com.allstore.api.seguridad.service;

import com.allstore.api.seguridad.config.SeguridadProperties;
import com.allstore.api.seguridad.entity.Usuario;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/** Emite los tokens de sesión. La validación la hace Spring Security con el JwtDecoder. */
@Service
@RequiredArgsConstructor
public class JwtService {

    public static final String ISSUER = "allstore-api";
    public static final String CLAIM_USUARIO_ID = "uid";
    public static final String CLAIM_ROL = "rol";
    public static final String CLAIM_NOMBRE = "nombre";
    /**
     * Momento exacto de emisión, en milisegundos. El "iat" estándar va en segundos: con él, un token
     * emitido en el mismo segundo en que se cerraron las sesiones seguía valiendo.
     */
    public static final String CLAIM_EMITIDO_MS = "emitido_ms";

    private final JwtEncoder jwtEncoder;
    private final SeguridadProperties properties;

    public String generarToken(Usuario usuario) {
        Instant ahora = Instant.now();
        // Un token emitido justo después de cerrar las sesiones (cambio de contraseña) no puede quedar
        // antes del corte aunque el reloj no haya avanzado.
        if (usuario.getTokensValidosDesde() != null && ahora.isBefore(usuario.getTokensValidosDesde().toInstant())) {
            ahora = usuario.getTokensValidosDesde().toInstant();
        }
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(usuario.getUsername())
                .issuedAt(ahora)
                .expiresAt(ahora.plus(duracion()))
                .claim(CLAIM_USUARIO_ID, usuario.getId())
                .claim(CLAIM_ROL, usuario.getRol().name())
                .claim(CLAIM_NOMBRE, usuario.getNombre())
                .claim(CLAIM_EMITIDO_MS, ahora.toEpochMilli())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public Duration duracion() {
        return Duration.ofMinutes(properties.expiracionMinutos());
    }
}
