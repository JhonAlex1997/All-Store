package com.allstore.api.facturacion.service;

import com.allstore.api.config.JpaAuditingConfig;
import com.allstore.api.empresa.entity.Empresa;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.venta.entity.Comprobante;
import com.allstore.api.venta.entity.ComprobanteDetalle;
import com.allstore.api.venta.entity.MotivoNotaDebito;
import com.allstore.api.venta.service.CalculoIgv;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

import static com.allstore.api.facturacion.service.XmlUbl.cac;
import static com.allstore.api.facturacion.service.XmlUbl.cbc;
import static com.allstore.api.facturacion.service.XmlUbl.firma;
import static com.allstore.api.facturacion.service.XmlUbl.monto;
import static com.allstore.api.facturacion.service.XmlUbl.raiz;

/**
 * Arma el XML UBL 2.1 que exige SUNAT para factura y boleta (Invoice), nota de crédito
 * (CreditNote) y nota de débito (DebitNote). El orden de los elementos es el del esquema UBL:
 * SUNAT lo valida y rechaza un XML con los elementos en otro orden.
 *
 * <p>Los montos salen del comprobante tal como se guardó (base, IGV y total por línea), así el
 * XML siempre coincide con lo que se cobró y se imprimió.
 */
@Component
public class GeneradorXmlUbl {

    /** Lo que cambia entre los tres documentos: raíz, nombre de la línea y de sus totales. */
    private enum Formato {
        FACTURA("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2", "Invoice", "InvoiceLine",
                "InvoicedQuantity", "LegalMonetaryTotal"),
        NOTA_CREDITO("urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2", "CreditNote", "CreditNoteLine",
                "CreditedQuantity", "LegalMonetaryTotal"),
        NOTA_DEBITO("urn:oasis:names:specification:ubl:schema:xsd:DebitNote-2", "DebitNote", "DebitNoteLine",
                "DebitedQuantity", "RequestedMonetaryTotal");

        final String espacioNombres;
        final String raiz;
        final String linea;
        final String cantidad;
        final String totales;

        Formato(String espacioNombres, String raiz, String linea, String cantidad, String totales) {
            this.espacioNombres = espacioNombres;
            this.raiz = raiz;
            this.linea = linea;
            this.cantidad = cantidad;
            this.totales = totales;
        }

        static Formato de(TipoComprobante tipo) {
            return switch (tipo) {
                case NOTA_CREDITO -> NOTA_CREDITO;
                case NOTA_DEBITO -> NOTA_DEBITO;
                default -> FACTURA;
            };
        }

        boolean esNota() {
            return this != FACTURA;
        }
    }

    private static final BigDecimal FACTOR_IGV = BigDecimal.ONE.add(CalculoIgv.TASA_IGV);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss");

    public Document generar(Comprobante c, Empresa empresa) {
        Formato formato = Formato.de(c.getTipoComprobante());
        Element raiz = raiz(formato.espacioNombres, formato.raiz, false);

        OffsetDateTime fecha = c.getFechaEmision().atZoneSameInstant(JpaAuditingConfig.ZONA_LIMA).toOffsetDateTime();
        cbc(raiz, "UBLVersionID", "2.1");
        cbc(raiz, "CustomizationID", "2.0");
        cbc(raiz, "ID", numero(c));
        cbc(raiz, "IssueDate", fecha.toLocalDate().toString());
        cbc(raiz, "IssueTime", HORA.format(fecha));
        if (!formato.esNota()) {
            // Catálogo 51: 0101 = venta interna.
            cbc(raiz, "InvoiceTypeCode", c.getTipoComprobante().getCodigo()).setAttribute("listID", "0101");
        }
        // Leyenda 1000: importe en letras.
        cbc(raiz, "Note", MontoEnLetras.convertir(c.getTotal())).setAttribute("languageLocaleID", "1000");
        if (c.getOpGratuitas().signum() > 0) {
            // Leyenda 1002: el comprobante incluye bienes entregados gratuitamente (bonificaciones).
            cbc(raiz, "Note", "TRANSFERENCIA GRATUITA DE UN BIEN Y/O SERVICIO PRESTADO GRATUITAMENTE")
                    .setAttribute("languageLocaleID", "1002");
        }
        cbc(raiz, "DocumentCurrencyCode", XmlUbl.MONEDA);

        if (formato.esNota()) {
            // Comprobante que modifica y motivo (Catálogo 09 en crédito, 10 en débito).
            Comprobante origen = c.getComprobanteOrigen();
            Element discrepancia = cac(raiz, "DiscrepancyResponse");
            cbc(discrepancia, "ReferenceID", numero(origen));
            cbc(discrepancia, "ResponseCode", codigoMotivo(c));
            cbc(discrepancia, "Description", c.getSustento());
            Element referencia = cac(cac(raiz, "BillingReference"), "InvoiceDocumentReference");
            cbc(referencia, "ID", numero(origen));
            cbc(referencia, "DocumentTypeCode", origen.getTipoComprobante().getCodigo());
        }

        firma(raiz, empresa);
        emisor(raiz, empresa);
        receptor(raiz, c);
        if (c.getTipoComprobante() == TipoComprobante.FACTURA) {
            // Forma de pago: obligatoria en facturas. Las ventas de la tienda son al contado.
            Element forma = cac(raiz, "PaymentTerms");
            cbc(forma, "ID", "FormaPago");
            cbc(forma, "PaymentMeansID", "Contado");
        }
        impuestos(raiz, c);
        totales(raiz, c, formato);
        int i = 1;
        for (ComprobanteDetalle d : c.getDetalles()) {
            linea(raiz, d, i++, formato);
        }
        return raiz.getOwnerDocument();
    }

    /** Nombre de archivo que exige SUNAT: RUC-TIPO-SERIE-CORRELATIVO. */
    public static String nombreArchivo(Comprobante c, Empresa empresa) {
        return empresa.getRuc() + "-" + c.getTipoComprobante().getCodigo() + "-" + numero(c);
    }

    /** En el XML el correlativo va sin ceros a la izquierda: B001-15. */
    static String numero(Comprobante c) {
        return c.getSerie() + "-" + c.getCorrelativo();
    }

    // ---------- Bloques ----------

    private void emisor(Element raiz, Empresa empresa) {
        Element parte = cac(cac(raiz, "AccountingSupplierParty"), "Party");
        cbc(cac(parte, "PartyIdentification"), "ID", empresa.getRuc()).setAttribute("schemeID", "6");
        if (empresa.getNombreComercial() != null) {
            cbc(cac(parte, "PartyName"), "Name", empresa.getNombreComercial());
        }
        Element legal = cac(parte, "PartyLegalEntity");
        cbc(legal, "RegistrationName", empresa.getRazonSocial());
        Element direccion = cac(legal, "RegistrationAddress");
        cbc(direccion, "ID", empresa.getUbigeo());
        // Código del establecimiento anexo donde se emite; 0000 = domicilio fiscal.
        cbc(direccion, "AddressTypeCode", "0000");
        cbc(cac(direccion, "AddressLine"), "Line", empresa.getDireccionFiscal());
        cbc(cac(direccion, "Country"), "IdentificationCode", "PE");
    }

    private void receptor(Element raiz, Comprobante c) {
        Element parte = cac(cac(raiz, "AccountingCustomerParty"), "Party");
        cbc(cac(parte, "PartyIdentification"), "ID", c.getClienteNumeroDocumento())
                .setAttribute("schemeID", c.getClienteTipoDocumento());
        cbc(cac(parte, "PartyLegalEntity"), "RegistrationName", c.getClienteNombre());
    }

    /** Total de impuestos del comprobante, separado por tipo de afectación. */
    private void impuestos(Element raiz, Comprobante c) {
        Element total = cac(raiz, "TaxTotal");
        monto(total, "TaxAmount", c.getTotalIgv());
        if (c.getOpGravadas().signum() > 0) {
            subtotal(total, c.getOpGravadas(), c.getTotalIgv(), null, null, Tributo.IGV);
        }
        if (c.getOpExoneradas().signum() > 0) {
            subtotal(total, c.getOpExoneradas(), BigDecimal.ZERO, null, null, Tributo.EXONERADO);
        }
        if (c.getOpInafectas().signum() > 0) {
            subtotal(total, c.getOpInafectas(), BigDecimal.ZERO, null, null, Tributo.INAFECTO);
        }
        if (c.getOpGratuitas().signum() > 0) {
            // Bonificaciones: su valor referencial va aparte (9996) y no suma al total de impuestos ni al importe.
            subtotal(total, c.getOpGratuitas(), BigDecimal.ZERO, null, null, Tributo.GRATUITO);
        }
    }

    private void totales(Element raiz, Comprobante c, Formato formato) {
        Element totales = cac(raiz, formato.totales);
        BigDecimal valorVenta = c.getOpGravadas().add(c.getOpExoneradas()).add(c.getOpInafectas());
        monto(totales, "LineExtensionAmount", valorVenta);
        monto(totales, "TaxInclusiveAmount", c.getTotal());
        monto(totales, "PayableAmount", c.getTotal());
    }

    private void linea(Element raiz, ComprobanteDetalle d, int numero, Formato formato) {
        if (d.isGratuito()) {
            lineaGratuita(raiz, d, numero, formato);
            return;
        }
        Element linea = cac(raiz, formato.linea);
        cbc(linea, "ID", String.valueOf(numero));
        cbc(linea, formato.cantidad, String.valueOf(d.getCantidad()))
                .setAttribute("unitCode", d.getUnidadMedida());
        monto(linea, "LineExtensionAmount", d.getValorVenta());

        // Precio de venta unitario con IGV (tipo 01), ya con el descuento aplicado.
        Element precioReferencia = cac(cac(linea, "PricingReference"), "AlternativeConditionPrice");
        precio(precioReferencia, "PriceAmount", d.getTotal().divide(BigDecimal.valueOf(d.getCantidad()), 10, RoundingMode.HALF_UP));
        cbc(precioReferencia, "PriceTypeCode", "01");

        Tributo tributo = Tributo.de(d.getTipoAfectacionIgv());
        BigDecimal valorUnitario = tributo == Tributo.IGV
                ? d.getPrecioUnitario().divide(FACTOR_IGV, 10, RoundingMode.HALF_UP)
                : d.getPrecioUnitario();
        BigDecimal valorBruto = valorUnitario.multiply(BigDecimal.valueOf(d.getCantidad())).setScale(2, RoundingMode.HALF_UP);
        BigDecimal descuento = valorBruto.subtract(d.getValorVenta());
        boolean conDescuento = d.getDescuento().signum() > 0 && descuento.signum() > 0;

        if (conDescuento && formato == Formato.NOTA_CREDITO) {
            // En notas de crédito SUNAT no resta el descuento de la línea (AllowanceCharge) al
            // validar cantidad x valor unitario = valor de la línea (rechaza con 3271 / observa con
            // 4288). Se informa el valor unitario ya neto del descuento, sin AllowanceCharge.
            valorUnitario = d.getValorVenta().divide(BigDecimal.valueOf(d.getCantidad()), 10, RoundingMode.HALF_UP);
        } else if (conDescuento) {
            descuento(linea, descuento, valorBruto);
        }
        Element impuesto = cac(linea, "TaxTotal");
        monto(impuesto, "TaxAmount", d.getIgv());
        subtotal(impuesto, d.getValorVenta(), d.getIgv(),
                tributo == Tributo.IGV ? CalculoIgv.TASA_IGV.movePointRight(2) : BigDecimal.ZERO,
                d.getTipoAfectacionIgv(), tributo);

        Element item = cac(linea, "Item");
        cbc(item, "Description", d.getDescripcion());
        if (d.getSku() != null) {
            // Las líneas de concepto (nota de débito) no tienen código de producto.
            cbc(cac(item, "SellersItemIdentification"), "ID", d.getSku());
        }
        precio(cac(linea, "Price"), "PriceAmount", valorUnitario);
    }

    /**
     * Línea gratuita (bonificación): valor referencial como valor de la línea y precio de referencia tipo 02
     * ("valor referencial unitario en operaciones no onerosas"), precio cobrado cero y tributo 9996 con el
     * tipo de afectación (31 o 21), sin impuesto a pagar.
     */
    private void lineaGratuita(Element raiz, ComprobanteDetalle d, int numero, Formato formato) {
        Element linea = cac(raiz, formato.linea);
        cbc(linea, "ID", String.valueOf(numero));
        cbc(linea, formato.cantidad, String.valueOf(d.getCantidad()))
                .setAttribute("unitCode", d.getUnidadMedida());
        monto(linea, "LineExtensionAmount", d.getValorVenta());

        Element precioReferencia = cac(cac(linea, "PricingReference"), "AlternativeConditionPrice");
        precio(precioReferencia, "PriceAmount", d.getValorVenta().divide(BigDecimal.valueOf(d.getCantidad()), 10, RoundingMode.HALF_UP));
        cbc(precioReferencia, "PriceTypeCode", "02");

        Element impuesto = cac(linea, "TaxTotal");
        monto(impuesto, "TaxAmount", BigDecimal.ZERO);
        subtotal(impuesto, d.getValorVenta(), BigDecimal.ZERO, BigDecimal.ZERO, d.getTipoAfectacionIgv(), Tributo.GRATUITO);

        Element item = cac(linea, "Item");
        cbc(item, "Description", d.getDescripcion());
        if (d.getSku() != null) {
            cbc(cac(item, "SellersItemIdentification"), "ID", d.getSku());
        }
        precio(cac(linea, "Price"), "PriceAmount", BigDecimal.ZERO);
    }

    /**
     * Motivo de la nota (Catálogo 09 o 10). Una penalidad emitida antes del 1 de enero de 2027 va con el
     * 03 "Penalidades / otros conceptos": el 13 recién existe desde esa fecha.
     */
    static String codigoMotivo(Comprobante c) {
        boolean penalidadAntes = c.getTipoComprobante() == TipoComprobante.NOTA_DEBITO
                && MotivoNotaDebito.PENALIDADES.getCodigo().equals(c.getMotivoNota())
                && !NormasSunat2027.rige(c.getFechaEmision().atZoneSameInstant(JpaAuditingConfig.ZONA_LIMA).toLocalDate());
        return penalidadAntes ? MotivoNotaDebito.OTROS_CONCEPTOS.getCodigo() : c.getMotivoNota();
    }

    /** Descuento de la línea, sin IGV (código 00: descuento que afecta la base imponible). */
    private void descuento(Element linea, BigDecimal descuento, BigDecimal valorBruto) {
        Element cargo = cac(linea, "AllowanceCharge");
        cbc(cargo, "ChargeIndicator", "false");
        cbc(cargo, "AllowanceChargeReasonCode", "00");
        cbc(cargo, "MultiplierFactorNumeric", descuento.divide(valorBruto, 5, RoundingMode.HALF_UP).toPlainString());
        monto(cargo, "Amount", descuento);
        monto(cargo, "BaseAmount", valorBruto);
    }

    private void subtotal(Element padre, BigDecimal base, BigDecimal impuesto, BigDecimal porcentaje,
                          String afectacion, Tributo tributo) {
        Element subtotal = cac(padre, "TaxSubtotal");
        monto(subtotal, "TaxableAmount", base);
        monto(subtotal, "TaxAmount", impuesto);
        Element categoria = cac(subtotal, "TaxCategory");
        if (porcentaje != null) {
            cbc(categoria, "Percent", porcentaje.stripTrailingZeros().toPlainString());
        }
        if (afectacion != null) {
            // Catálogo 07: tipo de afectación del IGV.
            cbc(categoria, "TaxExemptionReasonCode", afectacion);
        }
        Element esquema = cac(categoria, "TaxScheme");
        cbc(esquema, "ID", tributo.codigo);
        cbc(esquema, "Name", tributo.nombre);
        cbc(esquema, "TaxTypeCode", tributo.tipo);
    }

    /** Catálogo 05: tributos. */
    private enum Tributo {
        IGV("1000", "IGV", "VAT"),
        EXONERADO("9997", "EXO", "VAT"),
        INAFECTO("9998", "INA", "FRE"),
        GRATUITO("9996", "GRA", "FRE");

        final String codigo;
        final String nombre;
        final String tipo;

        Tributo(String codigo, String nombre, String tipo) {
            this.codigo = codigo;
            this.nombre = nombre;
            this.tipo = tipo;
        }

        /** 10-17 gravado, 20-21 exonerado, 30-37 inafecto. */
        static Tributo de(String afectacion) {
            return switch (afectacion.charAt(0)) {
                case '1' -> IGV;
                case '2' -> EXONERADO;
                default -> INAFECTO;
            };
        }
    }

    // ---------- Utilidades ----------

    /** Precio unitario: SUNAT admite hasta 10 decimales; se quitan los ceros sobrantes (mínimo 2). */
    private static void precio(Element padre, String nombre, BigDecimal valor) {
        BigDecimal limpio = valor.stripTrailingZeros();
        if (limpio.scale() < 2) {
            limpio = limpio.setScale(2);
        }
        cbc(padre, nombre, limpio.toPlainString()).setAttribute("currencyID", XmlUbl.MONEDA);
    }
}
