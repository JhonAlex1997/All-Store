package com.allstore.api.vendedor.dto;

import com.allstore.api.vendedor.entity.Vendedor;

import java.math.BigDecimal;

/** @param version para editar: mandarla en If-Match al guardar */
public record VendedorResponse(Long id, String nombre, String documento, BigDecimal porcentajeComision, boolean activo,
                               long version) {

    public static VendedorResponse from(Vendedor v) {
        return new VendedorResponse(v.getId(), v.getNombre(), v.getDocumento(), v.getPorcentajeComision(), v.isActivo(),
                v.getVersion());
    }
}
