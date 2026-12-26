package com.allstore.api.contabilidad.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/**
 * La propuesta de SUNAT comparada con el registro del sistema.
 *
 * @param lista         si SUNAT ya entregó la propuesta; si no, hay que volver a consultar el ticket
 * @param estadoSunat   cómo describe SUNAT el avance
 * @param enPropuesta   comprobantes que trae SUNAT
 * @param enRegistro    comprobantes del sistema que SUNAT debería traer
 * @param coinciden     iguales en IGV y total
 */
public record ComparacionSireResponse(
        String ticket,
        boolean lista,
        String estadoSunat,
        int enPropuesta,
        int enRegistro,
        int coinciden,
        BigDecimal totalPropuesta,
        BigDecimal totalRegistro,
        List<Diferencia> diferencias
) {
    public static ComparacionSireResponse enProceso(String ticket, String estadoSunat) {
        return new ComparacionSireResponse(ticket, false, estadoSunat, 0, 0, 0, null, null, List.of());
    }

    public enum TipoDiferencia {
        /** SUNAT lo tiene y el sistema no: una compra sin registrar, o un comprobante emitido por otro medio. */
        SOLO_EN_SUNAT,
        /** El sistema lo tiene y SUNAT no lo propone. */
        SOLO_EN_SISTEMA,
        IMPORTE_DISTINTO
    }

    /** @param documentoId el comprobante (ventas) o la compra del sistema; null si solo está en SUNAT */
    @Schema(name = "DiferenciaSire")
    public record Diferencia(TipoDiferencia tipo, Long documentoId, String tipoComprobante, String serie, String numero, String fecha,
                             String contraparteDocumento, String contraparte, BigDecimal igvSunat, BigDecimal igvSistema,
                             BigDecimal totalSunat, BigDecimal totalSistema) {
    }
}
