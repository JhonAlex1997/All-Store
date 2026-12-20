package com.allstore.api.reporte.dto;

import java.math.BigDecimal;

/**
 * Comisión de un vendedor en el periodo. La fila sin vendedor (id null) junta las ventas en que no se
 * indicó quién atendió: no genera comisión.
 *
 * @param porcentaje   porcentaje de comisión del vendedor (el vigente hoy)
 * @param ventas       notas de venta, boletas y facturas vigentes, con IGV
 * @param devoluciones notas de crédito de esas ventas
 * @param neto         ventas menos devoluciones: la base de la comisión
 */
public record ComisionVendedorFila(
        Long vendedorId,
        String vendedor,
        BigDecimal porcentaje,
        long comprobantes,
        long prendas,
        BigDecimal ventas,
        BigDecimal devoluciones,
        BigDecimal neto,
        BigDecimal comision
) {
}
