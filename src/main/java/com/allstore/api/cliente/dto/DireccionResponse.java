package com.allstore.api.cliente.dto;

import com.allstore.api.cliente.entity.ClienteDireccion;

public record DireccionResponse(
        Long id,
        Long clienteId,
        String nombre,
        String direccion,
        String ubigeo,
        String referencia,
        String contacto,
        String telefono,
        /** Para editar: mandarla en If-Match al guardar. */
        long version
) {
    public static DireccionResponse from(ClienteDireccion d) {
        return new DireccionResponse(d.getId(), d.getCliente().getId(), d.getNombre(), d.getDireccion(), d.getUbigeo(),
                d.getReferencia(), d.getContacto(), d.getTelefono(), d.getVersion());
    }
}
