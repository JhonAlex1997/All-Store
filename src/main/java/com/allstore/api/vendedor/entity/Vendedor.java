package com.allstore.api.vendedor.entity;

import com.allstore.api.common.entity.EntidadVersionada;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Quien atiende al cliente y gana comisión por lo que vende. Es distinto del usuario que cobra en la
 * caja y no necesita entrar al sistema.
 */
@Getter
@Setter
@Entity
@Table(name = "vendedor")
public class Vendedor extends EntidadVersionada {

    @Column(nullable = false, length = 120)
    private String nombre;

    /** DNI u otro documento (opcional, para la planilla o el recibo de la comisión). */
    @Column(length = 15)
    private String documento;

    /** Porcentaje de lo vendido (menos devoluciones) que gana de comisión. */
    @Column(name = "porcentaje_comision", nullable = false, precision = 5, scale = 2)
    private BigDecimal porcentajeComision = BigDecimal.ZERO;

    @Column(nullable = false)
    private boolean activo = true;
}
