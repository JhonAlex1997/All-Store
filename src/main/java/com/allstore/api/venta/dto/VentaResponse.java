package com.allstore.api.venta.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.facturacion.dto.BajaSunatInfo;
import com.allstore.api.facturacion.dto.SunatInfo;
import com.allstore.api.venta.entity.Comprobante;
import com.allstore.api.venta.entity.ComprobanteDetalle;
import com.allstore.api.venta.entity.ComprobantePago;
import com.allstore.api.venta.entity.EstadoComprobante;
import com.allstore.api.venta.entity.MetodoPago;
import com.allstore.api.venta.entity.MotivoNotaCredito;
import com.allstore.api.venta.entity.MotivoNotaDebito;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Comprobante completo, con lo necesario para imprimirlo.
 *
 * @param comprobanteOrigen número del documento del que proviene (la nota de venta convertida, o
 *                          el comprobante que modifica una nota de crédito)
 * @param convertidoEn      si es una nota de venta convertida, el número de la boleta o factura
 * @param reemplazaA        si se emitió en lugar de uno que SUNAT rechazó, el número de ese
 * @param reemplazadoPor    si SUNAT lo rechazó y se reemitió, el número del comprobante nuevo
 * @param notasCredito      si es una boleta o factura, las notas de crédito vigentes emitidas sobre ella
 * @param notasDebito       si es una boleta o factura, las notas de débito vigentes emitidas sobre ella
 * @param motivoNota        solo notas de crédito: motivo del Catálogo 09
 * @param motivoNotaDebito  solo notas de débito: motivo del Catálogo 10
 * @param porMayor          se cobró a precio por mayor
 * @param porMayorManual    el precio por mayor lo dio el cajero sin llegar al mínimo de prendas
 * @param cajero          usuario que registró el comprobante
 * @param whatsappEntrega   celular al que se envía por WhatsApp (elegido al emitir)
 * @param correoEntrega     correo al que se envía (elegido al emitir; si no, el del cliente)
 * @param sunat             estado ante SUNAT, hash y QR (null en notas de venta, que no se envían)
 * @param bajaSunat         si se anuló un comprobante electrónico: su baja ante SUNAT y el estado
 */
public record VentaResponse(
        Long id,
        TipoComprobante tipoComprobante,
        String codigoTipo,
        String numero,
        EstadoComprobante estado,
        OffsetDateTime fechaEmision,
        Long establecimientoId,
        String establecimiento,
        Cliente cliente,
        String moneda,
        BigDecimal opGravadas,
        BigDecimal opExoneradas,
        BigDecimal opInafectas,
        BigDecimal totalDescuento,
        BigDecimal totalIgv,
        BigDecimal total,
        BigDecimal vuelto,
        boolean porMayor,
        boolean porMayorManual,
        String cajero,
        Long vendedorId,
        String vendedor,
        String comprobanteOrigen,
        String convertidoEn,
        String reemplazaA,
        String reemplazadoPor,
        List<String> notasCredito,
        List<String> notasDebito,
        MotivoNotaCredito motivoNota,
        MotivoNotaDebito motivoNotaDebito,
        String sustento,
        Long cajaSesionId,
        String motivoAnulacion,
        OffsetDateTime fechaAnulacion,
        String observacion,
        List<Detalle> detalles,
        List<Pago> pagos,
        SunatInfo sunat,
        BajaSunatInfo bajaSunat,
        String whatsappEntrega,
        String correoEntrega,
        /** Valor referencial (sin IGV) de las prendas de regalo; no suma al total. */
        BigDecimal opGratuitas,
        /** A dónde se entrega lo vendido; null = lo recoge en tienda. */
        String entregaDireccion,
        String entregaUbigeo
) {
    /** Datos del cliente tal como quedaron en el comprobante. */
    @Schema(name = "VentaResponseCliente")
    public record Cliente(Long id, String tipoDocumento, String numeroDocumento, String nombre, String direccion) {
    }

    /**
     * varianteId y sku son null en las líneas de concepto de una nota de débito.
     *
     * @param descuentoCampana parte del descuento que dio una campaña de promoción (campanaId)
     * @param gratuito         prenda de regalo (bonificación): total cero y valorVenta = valor referencial
     */
    @Schema(name = "VentaResponseDetalle")
    public record Detalle(int item, Long varianteId, String sku, String descripcion, String unidadMedida,
                          String tipoAfectacionIgv, int cantidad, BigDecimal precioUnitario, BigDecimal descuento,
                          BigDecimal valorVenta, BigDecimal igv, BigDecimal total, Long campanaId,
                          BigDecimal descuentoCampana, boolean gratuito) {
        static Detalle from(ComprobanteDetalle d) {
            return new Detalle(d.getItem(), d.getVariante() == null ? null : d.getVariante().getId(), d.getSku(), d.getDescripcion(), d.getUnidadMedida(),
                    d.getTipoAfectacionIgv(), d.getCantidad(), d.getPrecioUnitario(), d.getDescuento(),
                    d.getValorVenta(), d.getIgv(), d.getTotal(), d.getCampanaId(), d.getDescuentoCampana(), d.isGratuito());
        }
    }

    @Schema(name = "VentaResponsePago")
    public record Pago(MetodoPago metodo, BigDecimal monto, BigDecimal montoRecibido, BigDecimal vuelto,
                       String referencia) {
        static Pago from(ComprobantePago p) {
            return new Pago(p.getMetodo(), p.getMonto(), p.getMontoRecibido(), p.getVuelto(), p.getReferencia());
        }
    }

    public static VentaResponse from(Comprobante c, String convertidoEn, String reemplazadoPor, List<String> notasCredito,
                                     List<String> notasDebito, SunatInfo sunat, BajaSunatInfo bajaSunat) {
        return new VentaResponse(
                c.getId(),
                c.getTipoComprobante(),
                c.getTipoComprobante().getCodigo(),
                c.getNumeroImpreso(),
                c.getEstado(),
                c.getFechaEmision(),
                c.getEstablecimiento().getId(),
                c.getEstablecimiento().getNombre(),
                new Cliente(c.getCliente().getId(), c.getClienteTipoDocumento(), c.getClienteNumeroDocumento(),
                        c.getClienteNombre(), c.getClienteDireccion()),
                c.getMoneda(),
                c.getOpGravadas(),
                c.getOpExoneradas(),
                c.getOpInafectas(),
                c.getTotalDescuento(),
                c.getTotalIgv(),
                c.getTotal(),
                c.getVuelto(),
                c.isPorMayor(),
                c.isPorMayorManual(),
                c.getCreatedBy(),
                c.getVendedor() == null ? null : c.getVendedor().getId(),
                c.getVendedor() == null ? null : c.getVendedor().getNombre(),
                c.getComprobanteOrigen() == null ? null : c.getComprobanteOrigen().getNumeroImpreso(),
                convertidoEn,
                c.getReemplazaA() == null ? null : c.getReemplazaA().getNumeroImpreso(),
                reemplazadoPor,
                notasCredito,
                notasDebito,
                c.getMotivoNotaCredito(),
                c.getMotivoNotaDebito(),
                c.getSustento(),
                c.getCajaSesion() == null ? null : c.getCajaSesion().getId(),
                c.getMotivoAnulacion(),
                c.getFechaAnulacion(),
                c.getObservacion(),
                c.getDetalles().stream().map(Detalle::from).toList(),
                c.getPagos().stream().map(Pago::from).toList(),
                sunat,
                bajaSunat,
                c.getWhatsappEntrega(),
                c.getCorreoEntrega(),
                c.getOpGratuitas(),
                c.getEntregaDireccion(),
                c.getEntregaUbigeo()
        );
    }
}
