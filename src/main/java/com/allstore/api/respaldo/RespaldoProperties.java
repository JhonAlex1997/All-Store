package com.allstore.api.respaldo;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Copias de seguridad de la base de datos ({@code app.respaldo.*}).
 *
 * @param habilitado      si se hacen solas; aunque esté en false, el administrador puede hacer una a mano
 * @param carpeta         dónde se guardan
 * @param segundaCarpeta  otra ubicación (USB, disco de red, carpeta de Drive u OneDrive): sin ella, si
 *                        falla el disco del servidor se pierden la base y sus copias. Vacía = no se usa
 * @param cadaHoras       cada cuánto se hace una; si el equipo estuvo apagado, se hace al encender
 * @param conservarTodasDias días durante los que se guardan todas
 * @param conservarDias   días durante los que se guarda la última de cada día
 * @param conservarMeses  meses anteriores de los que se guarda la última copia de cada uno
 * @param marcaSubida     archivo cuya fecha indica cuándo se subieron las copias fuera del servidor por última
 *                        vez (lo actualiza despliegue/subir-copias.sh). Vacío = no se suben con ese programa
 * @param herramientas    carpeta con pg_dump y pg_restore; vacía = se busca sola
 */
@ConfigurationProperties(prefix = "app.respaldo")
public record RespaldoProperties(
        @DefaultValue("true") boolean habilitado,
        @DefaultValue("respaldos") String carpeta,
        String segundaCarpeta,
        @DefaultValue("2") int cadaHoras,
        @DefaultValue("3") int conservarTodasDias,
        @DefaultValue("30") int conservarDias,
        @DefaultValue("12") int conservarMeses,
        String marcaSubida,
        String herramientas
) {
    public RespaldoProperties {
        if (cadaHoras < 1 || conservarTodasDias < 1 || conservarDias < 1 || conservarMeses < 0) {
            throw new IllegalArgumentException("app.respaldo: cada-horas, conservar-todas-dias y conservar-dias deben ser al menos 1, y conservar-meses no puede ser negativo");
        }
    }
}
