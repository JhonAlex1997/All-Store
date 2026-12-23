package com.allstore.api.facturacion.service;

import com.allstore.api.empresa.entity.Empresa;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.facturacion.entity.ResumenSunat;
import com.allstore.api.facturacion.entity.ResumenSunatDetalle;
import com.allstore.api.facturacion.entity.TipoResumen;
import com.allstore.api.venta.entity.Comprobante;
import com.allstore.api.venta.entity.ComprobanteDetalle;
import com.allstore.api.venta.service.CalculoIgv;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.math.BigDecimal;

import static com.allstore.api.facturacion.service.XmlUbl.cac;
import static com.allstore.api.facturacion.service.XmlUbl.cbc;
import static com.allstore.api.facturacion.service.XmlUbl.dosDecimales;
import static com.allstore.api.facturacion.service.XmlUbl.firma;
import static com.allstore.api.facturacion.service.XmlUbl.monto;
import static com.allstore.api.facturacion.service.XmlUbl.raiz;
import static com.allstore.api.facturacion.service.XmlUbl.sac;

/**
 * XML de la comunicación de baja (VoidedDocuments) y del resumen diario (SummaryDocuments). Son
 * formatos UBL 2.0 con extensiones de SUNAT (prefijo sac). Como en el XML de los comprobantes, el
 * orden de los elementos es el del esquema.
 */
@Component
public class GeneradorResumenXml {

    static final String NS_VOIDED = "urn:sunat:names:specification:ubl:peru:schema:xsd:VoidedDocuments-1";
    static final String NS_SUMMARY = "urn:sunat:names:specification:ubl:peru:schema:xsd:SummaryDocuments-1";

    /** Estado de una línea del resumen diario: 1 adicionar, 2 modificar, 3 anulado. */
    private static final String ESTADO_ANULADO = "3";

    public Document generar(ResumenSunat r, Empresa empresa) {
        boolean baja = r.getTipo() == TipoResumen.RA;
        Element raiz = raiz(baja ? NS_VOIDED : NS_SUMMARY, baja ? "VoidedDocuments" : "SummaryDocuments", true);
        cbc(raiz, "UBLVersionID", "2.0");
        cbc(raiz, "CustomizationID", baja ? "1.0" : "1.1");
        cbc(raiz, "ID", r.getNumero());
        // ReferenceDate: emisión de los comprobantes; IssueDate: generación de este documento.
        cbc(raiz, "ReferenceDate", r.getFechaReferencia().toString());
        cbc(raiz, "IssueDate", r.getFechaGeneracion().toString());
        firma(raiz, empresa);

        Element emisor = cac(raiz, "AccountingSupplierParty");
        cbc(emisor, "CustomerAssignedAccountID", empresa.getRuc());
        cbc(emisor, "AdditionalAccountID", "6");
        cbc(cac(cac(emisor, "Party"), "PartyLegalEntity"), "RegistrationName", empresa.getRazonSocial());

        int numero = 1;
        for (ResumenSunatDetalle d : r.getDetalles()) {
            if (baja) {
                lineaBaja(raiz, d, numero++);
            } else {
                lineaResumen(raiz, d.getComprobante(), numero++, NormasSunat2027.rige(r.getFechaGeneracion()));
            }
        }
        return raiz.getOwnerDocument();
    }

    /** RUC-RA-20261022-1 (sin extensión). */
    public static String nombreArchivo(ResumenSunat r, Empresa empresa) {
        return empresa.getRuc() + "-" + r.getNumero();
    }

    /** Comprobante que se da de baja: tipo, serie, número y motivo. */
    private void lineaBaja(Element raiz, ResumenSunatDetalle d, int numero) {
        Comprobante c = d.getComprobante();
        Element linea = sac(raiz, "VoidedDocumentsLine");
        cbc(linea, "LineID", String.valueOf(numero));
        cbc(linea, "DocumentTypeCode", c.getTipoComprobante().getCodigo());
        sac(linea, "DocumentSerialID", c.getSerie());
        sac(linea, "DocumentNumberID", String.valueOf(c.getCorrelativo()));
        sac(linea, "VoidReasonDescription", d.getMotivo());
    }

    /** Boleta o nota de boleta en estado "anulado", con su cliente y sus montos como se emitió. */
    private void lineaResumen(Element raiz, Comprobante c, int numero, boolean reglas2027) {
        Element linea = sac(raiz, "SummaryDocumentsLine");
        cbc(linea, "LineID", String.valueOf(numero));
        cbc(linea, "DocumentTypeCode", c.getTipoComprobante().getCodigo());
        cbc(linea, "ID", GeneradorXmlUbl.numero(c));
        Element cliente = cac(linea, "AccountingCustomerParty");
        cbc(cliente, "CustomerAssignedAccountID", c.getClienteNumeroDocumento());
        cbc(cliente, "AdditionalAccountID", c.getClienteTipoDocumento());
        // Desde 2027 (campo 10.3): el nombre o razón social del adquirente, cuando la boleta lo consigna.
        if (reglas2027 && conNombre(c)) {
            cbc(cac(cac(cliente, "Party"), "PartyLegalEntity"), "RegistrationName", c.getClienteNombre());
        }
        if (esNota(c)) {
            // La nota informa la boleta que modifica.
            Comprobante origen = c.getComprobanteOrigen();
            Element referencia = cac(cac(linea, "BillingReference"), "InvoiceDocumentReference");
            cbc(referencia, "ID", GeneradorXmlUbl.numero(origen));
            cbc(referencia, "DocumentTypeCode", origen.getTipoComprobante().getCodigo());
        }
        cbc(cac(linea, "Status"), "ConditionCode", ESTADO_ANULADO);
        sac(linea, "TotalAmount", dosDecimales(c.getTotal())).setAttribute("currencyID", XmlUbl.MONEDA);
        // Base por tipo de operación (Catálogo 11): 01 gravada, 02 exonerada, 03 inafecta y las gratuitas.
        pago(linea, c.getOpGravadas(), "01");
        pago(linea, c.getOpExoneradas(), "02");
        pago(linea, c.getOpInafectas(), "03");
        if (reglas2027) {
            // Desde 2027 las gratuitas van separadas: 06 gravadas, 07 exoneradas, 08 inafectas.
            pago(linea, gratuitas(c, '1'), "06");
            pago(linea, gratuitas(c, '2'), "07");
            pago(linea, gratuitas(c, '3'), "08");
        } else {
            pago(linea, c.getOpGratuitas(), "05");
        }
        // El IGV de gratuitas (tributo 9996) solo existe en gratuitas gravadas (retiros 11-16), que la tienda
        // no emite: sus bonificaciones son inafectas (31) o exoneradas (21) y no llevan ese tributo.

        Element impuestos = cac(linea, "TaxTotal");
        monto(impuestos, "TaxAmount", c.getTotalIgv());
        Element subtotal = cac(impuestos, "TaxSubtotal");
        monto(subtotal, "TaxAmount", c.getTotalIgv());
        Element categoria = cac(subtotal, "TaxCategory");
        // Tasa del IGV: obligatoria (sin ella SUNAT rechaza con 2992).
        cbc(categoria, "Percent", CalculoIgv.TASA_IGV.movePointRight(2).stripTrailingZeros().toPlainString());
        Element esquema = cac(categoria, "TaxScheme");
        cbc(esquema, "ID", "1000");
        cbc(esquema, "Name", "IGV");
        cbc(esquema, "TaxTypeCode", "VAT");
    }

    private static void pago(Element linea, BigDecimal monto, String tipoOperacion) {
        if (monto.signum() > 0) {
            Element pago = sac(linea, "BillingPayment");
            monto(pago, "PaidAmount", monto);
            cbc(pago, "InstructionID", tipoOperacion);
        }
    }

    /** Valor referencial de las líneas gratuitas cuyo tipo de afectación empieza con el dígito dado. */
    private static BigDecimal gratuitas(Comprobante c, char grupo) {
        return c.getDetalles().stream()
                .filter(d -> d.isGratuito() && d.getTipoAfectacionIgv().charAt(0) == grupo)
                .map(ComprobanteDetalle::getValorVenta)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** "Clientes varios" (sin documento) no tiene nombre que informar. */
    private static boolean conNombre(Comprobante c) {
        String nombre = c.getClienteNombre();
        return nombre != null && nombre.strip().length() >= 3 && !"0".equals(c.getClienteTipoDocumento())
                && !"-".equals(c.getClienteTipoDocumento());
    }

    private static boolean esNota(Comprobante c) {
        return c.getTipoComprobante() == TipoComprobante.NOTA_CREDITO
                || c.getTipoComprobante() == TipoComprobante.NOTA_DEBITO;
    }
}
