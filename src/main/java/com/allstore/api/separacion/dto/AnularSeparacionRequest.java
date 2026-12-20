package com.allstore.api.separacion.dto;

import com.allstore.api.common.validacion.TextoSeguro;
import com.allstore.api.venta.entity.MetodoPago;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param metodoDevolucion cómo se le devuelve el adelanto (sale de la caja abierta); null = no se le
 *                         devuelve (el cliente lo pierde o queda a su favor, según lo acordado)
 * @param referencia       número de operación de la devolución, si no es en efectivo
 */
public record AnularSeparacionRequest(
        @NotBlank(message = "Indica el motivo de la anulación")
        @Size(max = 250, message = "El motivo no puede superar 250 caracteres")
        @TextoSeguro
        String motivo,
        MetodoPago metodoDevolucion,
        @Size(max = 50, message = "La referencia no puede superar 50 caracteres")
        String referencia
) {
}
