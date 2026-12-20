package com.allstore.api.separacion.entity;

import com.allstore.api.caja.entity.CajaSesion;
import com.allstore.api.common.entity.BaseEntity;
import com.allstore.api.venta.entity.MetodoPago;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** Un abono al adelanto o su devolución, en la caja donde ocurrió (cuenta en su cuadre). */
@Getter
@Setter
@Entity
@Table(name = "separacion_pago")
public class SeparacionPago extends BaseEntity {

    public enum Tipo { ABONO, DEVOLUCION }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "separacion_id")
    private Separacion separacion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Tipo tipo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "caja_sesion_id")
    private CajaSesion cajaSesion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MetodoPago metodo;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    /** Solo efectivo: lo que entregó el cliente. */
    @Column(name = "monto_recibido", precision = 12, scale = 2)
    private BigDecimal montoRecibido;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal vuelto = BigDecimal.ZERO;

    /** Número de operación (tarjeta, Yape, Plin, transferencia). */
    @Column(length = 50)
    private String referencia;

    @Column(name = "clave_idempotencia", length = 64, unique = true)
    private String claveIdempotencia;
}
