package com.allstore.api.separacion.dto;

import com.allstore.api.common.validacion.TextoSeguro;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.venta.dto.PagoRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Entregar la separación: se emite el comprobante por el total con las prendas y precios separados (no se
 * envían: los toma el servidor). El adelanto se aplica solo; los pagos cubren el saldo (vacío si ya se
 * pagó todo).
 *
 * @param clienteId  vacío = el cliente de la separación
 * @param vendedorId vacío = el vendedor de la separación
 */
public record EntregarSeparacionRequest(
        @NotNull(message = "El tipo de comprobante es obligatorio")
        TipoComprobante tipoComprobante,
        @NotNull(message = "La serie es obligatoria")
        Long serieId,
        Long clienteId,
        Long vendedorId,
        @Size(max = 500, message = "La observación no puede superar 500 caracteres")
        @TextoSeguro
        String observacion,
        @Size(max = 10, message = "Máximo 10 pagos")
        List<@Valid PagoRequest> pagos,
        @Size(max = 20, message = "El celular no puede superar 20 caracteres")
        @Pattern(regexp = "[0-9+ ()-]*", message = "El celular solo puede tener números, espacios, +, - y paréntesis")
        String whatsapp,
        @Email(message = "El correo no es válido")
        @Size(max = 120, message = "El correo no puede superar 120 caracteres")
        String correo,
        /** Dirección de entrega del cliente; vacío = la recoge en tienda. */
        Long direccionEntregaId
) {
    public EntregarSeparacionRequest(TipoComprobante tipoComprobante, Long serieId, Long clienteId, Long vendedorId,
                                     String observacion, List<PagoRequest> pagos, String whatsapp, String correo) {
        this(tipoComprobante, serieId, clienteId, vendedorId, observacion, pagos, whatsapp, correo, null);
    }
}
