package com.allstore.api.vendedor.dto;

import com.allstore.api.common.validacion.TextoSeguro;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * @param porcentajeComision porcentaje de lo vendido (menos devoluciones), de 0 a 100
 * @param activo             null = activo
 */
public record VendedorRequest(
        @NotBlank(message = "Escribe el nombre del vendedor")
        @Size(max = 120, message = "El nombre no puede superar 120 caracteres")
        @TextoSeguro
        String nombre,
        @Size(max = 15, message = "El documento no puede superar 15 caracteres")
        @Pattern(regexp = "[A-Za-z0-9]*", message = "El documento solo admite letras y números")
        String documento,
        @NotNull(message = "Indica el porcentaje de comisión (0 si no gana comisión)")
        @DecimalMin(value = "0.00", message = "La comisión no puede ser negativa")
        @DecimalMax(value = "100.00", message = "La comisión no puede superar el 100 %")
        @Digits(integer = 3, fraction = 2, message = "La comisión admite hasta 2 decimales")
        BigDecimal porcentajeComision,
        Boolean activo
) {
}
