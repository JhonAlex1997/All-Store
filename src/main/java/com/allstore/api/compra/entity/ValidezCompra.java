package com.allstore.api.compra.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

/** Lo que respondió SUNAT al consultar la validez del documento del proveedor. */
@Getter
@Embeddable
@NoArgsConstructor
@AllArgsConstructor
public class ValidezCompra {

    /** Código de SUNAT con que el RUC está activo y el domicilio, habido. */
    private static final String EN_REGLA = "00";

    /** Estado del comprobante en SUNAT, en el orden de sus códigos (0 a 4). */
    public enum Estado {
        NO_EXISTE, ACEPTADO, ANULADO, AUTORIZADO, NO_AUTORIZADO;

        public static Estado desdeCodigo(String codigo) {
            return switch (codigo) {
                case "0" -> NO_EXISTE;
                case "1" -> ACEPTADO;
                case "2" -> ANULADO;
                case "3" -> AUTORIZADO;
                case "4" -> NO_AUTORIZADO;
                default -> throw new IllegalArgumentException("Estado de comprobante desconocido: " + codigo);
            };
        }
    }

    @Enumerated(EnumType.STRING)
    @Column(name = "validez_estado", length = 20)
    private Estado estado;

    /** Estado del RUC del proveedor; null si SUNAT no lo informó. */
    @Column(name = "validez_contribuyente", length = 2)
    private String contribuyente;

    /** Condición de su domicilio fiscal; null si SUNAT no la informó. */
    @Column(name = "validez_domicilio", length = 2)
    private String domicilio;

    @Column(name = "validez_observaciones", length = 500)
    private String observaciones;

    @Column(name = "validez_fecha")
    private OffsetDateTime fecha;

    /** El comprobante vale y no hay nada que observar del proveedor. */
    public boolean conforme() {
        return comprobanteValido() && proveedorEnRegla();
    }

    public boolean comprobanteValido() {
        return estado == Estado.ACEPTADO || estado == Estado.AUTORIZADO;
    }

    private boolean proveedorEnRegla() {
        return (contribuyente == null || EN_REGLA.equals(contribuyente)) && (domicilio == null || EN_REGLA.equals(domicilio));
    }

    /** Qué significa para la empresa, en una frase. */
    public String mensaje() {
        return switch (estado) {
            case NO_EXISTE -> "SUNAT no tiene un comprobante con estos datos. Revisa serie, número, fecha y total; si están bien, reclama al proveedor: no sustenta crédito fiscal";
            case ANULADO -> "El proveedor lo dio de baja: no sustenta crédito fiscal ni gasto";
            case NO_AUTORIZADO -> "SUNAT no autorizó este comprobante: no sustenta crédito fiscal ni gasto";
            case ACEPTADO, AUTORIZADO -> proveedorEnRegla() ? "Comprobante válido y proveedor en regla"
                    : "Comprobante válido, pero el proveedor figura con RUC " + textoContribuyente() + " y domicilio " + textoDomicilio()
                    + ": consulta con tu contador antes de usar el crédito fiscal";
        };
    }

    public String textoContribuyente() {
        return contribuyente == null ? "sin información" : switch (contribuyente) {
            case "00" -> "activo";
            case "01" -> "con baja provisional";
            case "02" -> "con baja provisional de oficio";
            case "03" -> "con suspensión temporal";
            case "10" -> "con baja definitiva";
            case "11" -> "con baja de oficio";
            case "22" -> "inhabilitado";
            default -> "en estado " + contribuyente;
        };
    }

    public String textoDomicilio() {
        return domicilio == null ? "sin información" : switch (domicilio) {
            case "00" -> "habido";
            case "09" -> "pendiente";
            case "11" -> "por verificar";
            case "12" -> "no habido";
            case "20" -> "no hallado";
            default -> "en condición " + domicilio;
        };
    }
}
