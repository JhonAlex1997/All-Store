package com.allstore.api.impresion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Todo lo que se imprime en un comprobante, ya resuelto y en texto legible. El generador de PDF
 * solo dibuja: no consulta la base ni aplica reglas, así se puede probar sin base de datos.
 *
 * @param titulo      ej. "BOLETA DE VENTA ELECTRÓNICA"
 * @param marcaDeAgua texto en diagonal (ej. "ANULADO" o "SIN VALIDEZ TRIBUTARIA"); null = ninguna
 * @param codigoQr    texto del QR de SUNAT; null si no aplica (nota de venta) o aún no se firmó
 * @param leyenda     pie obligatorio, ej. "Representación impresa de la Boleta de Venta Electrónica..."
 * @param vendedor    quien atendió al cliente; null si no se indicó
 * @param vigenteHasta solo proformas: último día en que se respetan los precios (sin pagos ni QR)
 * @param anchoTicketMm ancho del papel del ticket: 80 o 58
 * @param separado    solo recibos de separación: adelanto, saldo y hasta cuándo recoger
 * @param mensajePie   texto de la tienda al pie del ticket (política de cambios...); null = ninguno
 * @param opGratuitas  valor referencial de las prendas de regalo (no suma al total)
 */
public record DatosImpresion(
        String titulo,
        String numero,
        String marcaDeAgua,
        Emisor emisor,
        String establecimiento,
        String direccionEstablecimiento,
        OffsetDateTime fechaEmision,
        String cajero,
        String vendedor,
        Cliente cliente,
        Referencia referencia,
        List<Linea> lineas,
        BigDecimal opGravadas,
        BigDecimal opExoneradas,
        BigDecimal opInafectas,
        BigDecimal totalDescuento,
        BigDecimal totalIgv,
        BigDecimal total,
        String montoEnLetras,
        List<Pago> pagos,
        String codigoQr,
        String hash,
        String leyenda,
        String observacion,
        LocalDate vigenteHasta,
        int anchoTicketMm,
        String mensajePie,
        Separado separado,
        BigDecimal opGratuitas
) {
    public DatosImpresion(String titulo, String numero, String marcaDeAgua, Emisor emisor, String establecimiento,
                          String direccionEstablecimiento, OffsetDateTime fechaEmision, String cajero, String vendedor,
                          Cliente cliente, Referencia referencia, List<Linea> lineas, BigDecimal opGravadas,
                          BigDecimal opExoneradas, BigDecimal opInafectas, BigDecimal totalDescuento, BigDecimal totalIgv,
                          BigDecimal total, String montoEnLetras, List<Pago> pagos, String codigoQr, String hash,
                          String leyenda, String observacion, LocalDate vigenteHasta, int anchoTicketMm,
                          String mensajePie, Separado separado) {
        this(titulo, numero, marcaDeAgua, emisor, establecimiento, direccionEstablecimiento, fechaEmision, cajero, vendedor,
                cliente, referencia, lineas, opGravadas, opExoneradas, opInafectas, totalDescuento, totalIgv, total,
                montoEnLetras, pagos, codigoQr, hash, leyenda, observacion, vigenteHasta, anchoTicketMm, mensajePie, separado,
                BigDecimal.ZERO);
    }

    /** @param logo PNG del logo de la tienda, o null si no tiene */
    public record Emisor(String ruc, String razonSocial, String nombreComercial, String direccionFiscal,
                         String telefono, String email, byte[] logo) {
        /** Nombre a mostrar en grande: el comercial si existe. */
        public String nombreVisible() {
            return nombreComercial != null ? nombreComercial : razonSocial;
        }
    }

    /**
     * @param tipoDocumento etiqueta legible ("DNI", "RUC"...); null para "Clientes varios"
     * @param entrega       dirección de entrega elegida en la venta; null = lo recoge
     */
    public record Cliente(String tipoDocumento, String numeroDocumento, String nombre, String direccion, String entrega) {
        public Cliente(String tipoDocumento, String numeroDocumento, String nombre, String direccion) {
            this(tipoDocumento, numeroDocumento, nombre, direccion, null);
        }
    }

    /**
     * Solo notas: el comprobante que modifica y por qué.
     *
     * @param devolucion true en la nota de crédito: sus "pagos" son dinero que se le devuelve al
     *                   cliente; en la nota de débito son un cobro
     */
    public record Referencia(String documento, String motivo, String sustento, boolean devolucion) {
    }

    /** Recibo de separación: lo abonado, lo que falta pagar al recoger y la fecha límite. */
    public record Separado(BigDecimal adelanto, BigDecimal saldo, LocalDate recogerHasta) {
    }

    /** Proforma o cotización: no es un comprobante de pago. */
    public boolean esProforma() {
        return vigenteHasta != null;
    }

    /** Si los pagos son una devolución al cliente (nota de crédito). */
    public boolean esDevolucion() {
        return referencia != null && referencia.devolucion();
    }

    /** @param regalo bonificación: se imprime a precio de lista con importe cero */
    public record Linea(int cantidad, String unidad, String codigo, String descripcion, BigDecimal precioUnitario,
                        BigDecimal descuento, BigDecimal importe, boolean regalo) {
        public Linea(int cantidad, String unidad, String codigo, String descripcion, BigDecimal precioUnitario,
                     BigDecimal descuento, BigDecimal importe) {
            this(cantidad, unidad, codigo, descripcion, precioUnitario, descuento, importe, false);
        }
    }

    /**
     * @param referencia número de operación (tarjeta, Yape, Plin, transferencia); null en efectivo
     * @param recibido   solo efectivo: lo que entregó el cliente; null si no se anotó
     * @param vuelto     solo efectivo: lo que se le devolvió (cero si pagó exacto)
     */
    public record Pago(String metodo, BigDecimal monto, String referencia, BigDecimal recibido, BigDecimal vuelto) {

        public boolean conVuelto() {
            return recibido != null && recibido.signum() > 0;
        }
    }
}
