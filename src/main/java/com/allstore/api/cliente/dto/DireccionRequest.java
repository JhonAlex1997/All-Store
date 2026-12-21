package com.allstore.api.cliente.dto;

import com.allstore.api.common.validacion.TextoSeguro;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record DireccionRequest(
        @NotBlank(message = "Ponle un nombre a la dirección (ej. Almacén Gamarra)")
        @Size(max = 60, message = "El nombre no puede superar 60 caracteres")
        @TextoSeguro
        String nombre,
        @NotBlank(message = "La dirección es obligatoria")
        @Size(max = 250, message = "La dirección no puede superar 250 caracteres")
        @TextoSeguro
        String direccion,
        @Pattern(regexp = "([0-9]{6})?", message = "El ubigeo debe tener 6 dígitos")
        String ubigeo,
        @Size(max = 150, message = "La referencia no puede superar 150 caracteres")
        @TextoSeguro
        String referencia,
        @Size(max = 100, message = "El contacto no puede superar 100 caracteres")
        @TextoSeguro
        String contacto,
        @Size(max = 20, message = "El teléfono no puede superar 20 caracteres")
        @Pattern(regexp = "[0-9+ ()-]*", message = "El teléfono solo puede tener números, espacios, +, - y paréntesis")
        String telefono
) {
}
