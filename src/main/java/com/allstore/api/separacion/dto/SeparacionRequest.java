package com.allstore.api.separacion.dto;

import com.allstore.api.common.validacion.TextoSeguro;
import com.allstore.api.venta.dto.PagoRequest;
import com.allstore.api.venta.dto.VentaItemRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Separar prendas con un adelanto, en el local donde el cajero tiene la caja abierta (ahí entra el
 * adelanto y de ahí salen las prendas). Los precios se calculan como en una venta y se respetan al entregar.
 *
 * @param clienteId el cliente que vuelve a recoger: tiene que estar identificado (no "Clientes varios")
 * @param adelanto  el primer abono: método, monto y, en efectivo, con cuánto pagó
 */
public record SeparacionRequest(
        @NotNull(message = "Indica el cliente que separa (con su DNI o RUC)")
        Long clienteId,
        Long vendedorId,
        @Size(max = 500, message = "La observación no puede superar 500 caracteres")
        @TextoSeguro
        String observacion,
        @NotEmpty(message = "Agrega al menos una prenda")
        @Size(max = 200, message = "Máximo 200 líneas por separación")
        List<@Valid VentaItemRequest> items,
        Boolean porMayor,
        @NotNull(message = "Indica el adelanto")
        @Valid
        PagoRequest adelanto
) {
}
