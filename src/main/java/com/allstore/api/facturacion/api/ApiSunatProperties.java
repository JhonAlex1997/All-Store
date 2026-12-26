package com.allstore.api.facturacion.api;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;

/**
 * Consultas a SUNAT que no son envío de comprobantes ({@code app.sunat.api.*}). Cada servicio usa sus
 * credenciales, que se generan en el menú SOL y son secretas. SUNAT no ofrece entorno de pruebas para
 * ninguno: siempre consultan datos reales, y ninguno modifica nada.
 *
 * @param validez      consulta integrada de validez de comprobantes (las facturas de los proveedores)
 * @param sire         propuestas del SIRE; se usa junto con el usuario y la clave SOL
 * @param urlSeguridad servicio que entrega los tokens
 */
@ConfigurationProperties(prefix = "app.sunat.api")
public record ApiSunatProperties(
        Credenciales validez,
        Credenciales sire,
        @DefaultValue("https://api-seguridad.sunat.gob.pe/v1") String urlSeguridad,
        @DefaultValue("https://api.sunat.gob.pe/v1") String urlValidez,
        @DefaultValue("https://api-sire.sunat.gob.pe/v1") String urlSire
) {
    public record Credenciales(String clientId, String clientSecret) {

        static boolean completas(Credenciales c) {
            return c != null && StringUtils.hasText(c.clientId()) && StringUtils.hasText(c.clientSecret());
        }
    }

    public boolean validezConfigurada() {
        return Credenciales.completas(validez);
    }

    public boolean sireConfigurado() {
        return Credenciales.completas(sire);
    }
}
