package com.allstore.api.separacion.dto;

import com.allstore.api.separacion.entity.Separacion;
import com.allstore.api.separacion.entity.SeparacionPago;
import com.allstore.api.venta.entity.MetodoPago;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param vencida      pendiente y con el plazo para recoger pasado
 * @param diasRestantes días que quedan para recoger (0 = vence hoy); null si no está pendiente o ya venció
 * @param adelanto     lo abonado menos lo devuelto
 * @param saldo        lo que falta pagar al recoger
 * @param comprobante  número del comprobante emitido al entregar
 * @param version      para extender o anular: mandarla en If-Match
 */
public record SeparacionResponse(
        Long id,
        String numero,
        OffsetDateTime fechaEmision,
        LocalDate vence,
        Separacion.Estado estado,
        boolean vencida,
        Integer diasRestantes,
        Long establecimientoId,
        String establecimiento,
        Cliente cliente,
        Long vendedorId,
        String vendedor,
        boolean porMayor,
        List<Linea> lineas,
        int prendas,
        BigDecimal opGravadas,
        BigDecimal opExoneradas,
        BigDecimal opInafectas,
        BigDecimal totalDescuento,
        BigDecimal totalIgv,
        BigDecimal total,
        BigDecimal adelanto,
        BigDecimal saldo,
        List<Pago> pagos,
        String observacion,
        Long comprobanteId,
        String comprobante,
        String motivoAnulacion,
        String creadoPor,
        long version
) {
    @Schema(name = "SeparacionResponseCliente")
    public record Cliente(Long id, String tipoDocumento, String numeroDocumento, String nombre, String direccion,
                          String telefono) {
    }

    /** Las prendas ya están apartadas: salieron del stock disponible al separar. */
    @Schema(name = "SeparacionResponseLinea")
    public record Linea(int item, Long varianteId, Long productoId, String codigoModelo, String modelo, String talla,
                        String color, String sku, String descripcion, int cantidad, BigDecimal precioUnitario,
                        BigDecimal descuento, String campana, BigDecimal total, boolean regalo) {
    }

    /** Un abono o una devolución del adelanto. */
    @Schema(name = "SeparacionResponsePago")
    public record Pago(Long id, OffsetDateTime fecha, SeparacionPago.Tipo tipo, MetodoPago metodo, BigDecimal monto,
                       BigDecimal montoRecibido, BigDecimal vuelto, String referencia, String usuario) {

        public static Pago from(SeparacionPago p) {
            return new Pago(p.getId(), p.getCreatedAt(), p.getTipo(), p.getMetodo(), p.getMonto(), p.getMontoRecibido(),
                    p.getVuelto(), p.getReferencia(), p.getCreatedBy());
        }
    }
}
