package com.allstore.api.respaldo;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Copias de seguridad de la base de datos, para el panel del administrador.
 *
 * @param automaticas          si se hacen solas
 * @param enCurso              si se está haciendo una ahora
 * @param segundaCarpeta       la otra ubicación; null = todas las copias están en el mismo servidor
 * @param error                por qué falló la última; null si salió bien
 * @param errorSegundaCarpeta  por qué la última no se copió a la otra ubicación; null si se copió
 * @param copias               de la más reciente a la más antigua
 */
public record RespaldoResponse(
        boolean automaticas,
        int cadaHoras,
        boolean enCurso,
        String carpeta,
        String segundaCarpeta,
        String error,
        String errorSegundaCarpeta,
        List<Copia> copias
) {
    @Schema(name = "CopiaDeSeguridad")
    public record Copia(String nombre, OffsetDateTime fecha, long bytes) {
    }
}
