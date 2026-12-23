package com.allstore.api.facturacion;

import com.allstore.api.empresa.entity.Empresa;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.facturacion.config.EntornoSunat;
import com.allstore.api.facturacion.config.SunatProperties;
import com.allstore.api.facturacion.entity.ResumenSunat;
import com.allstore.api.facturacion.entity.TipoResumen;
import com.allstore.api.facturacion.service.FirmadorXml;
import com.allstore.api.facturacion.service.GeneradorResumenXml;
import com.allstore.api.facturacion.service.GeneradorXmlUbl;
import com.allstore.api.venta.entity.Comprobante;
import com.allstore.api.venta.entity.ComprobanteDetalle;
import com.allstore.api.venta.entity.MotivoNotaCredito;
import com.allstore.api.venta.entity.MotivoNotaDebito;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.crypto.AlgorithmMethod;
import javax.xml.crypto.KeySelector;
import javax.xml.crypto.KeySelectorResult;
import javax.xml.crypto.XMLCryptoContext;
import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMValidateContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfo;
import javax.xml.crypto.dsig.keyinfo.X509Data;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.math.BigDecimal;
import java.security.cert.X509Certificate;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * XML UBL y firma, sin base de datos. La prueba clave vuelve a leer el XML desde el texto (como
 * lo recibe SUNAT) y valida la firma: si el XML enviado difiriera del firmado, fallaría aquí y no
 * en SUNAT con el error 2335.
 */
class XmlUblFirmaTest {

    private static final String NS_CBC = "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";
    private static final String NS_SAC = "urn:sunat:names:specification:ubl:peru:schema:xsd:SunatAggregateComponents-1";
    private static final String NS_CAC = "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2";

    private final GeneradorXmlUbl generador = new GeneradorXmlUbl();
    private final GeneradorResumenXml generadorResumen = new GeneradorResumenXml();
    private final FirmadorXml firmador = new FirmadorXml(new SunatProperties(false, EntornoSunat.BETA, null, null, null, null,
            "config/sunat/certificado-beta-prueba.p12", "prueba-beta", 30000, 8, null));

    @Test
    void laFirmaSigueValidaDespuesDeSerializarYVolverALeer() throws Exception {
        FirmadorXml.XmlFirmado firmado = firmador.firmar(generador.generar(boleta(), empresa()));

        Document leido = parsear(firmado.xml());
        NodeList firmas = leido.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature");
        assertThat(firmas.getLength()).isEqualTo(1);
        DOMValidateContext contexto = new DOMValidateContext(new SelectorX509(), firmas.item(0));
        XMLSignature firma = XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(contexto);
        assertThat(firma.validate(contexto)).isTrue();
        assertThat(firmado.hash()).isNotBlank();
        // El "&" de la razón social va escapado en el texto y se lee igual al volver a parsear.
        assertThat(firmado.xml()).contains("CONSORCIO TEXTIL C&amp;J S.A.C.").doesNotContain("C&J");
        assertThat(cbc(leido, "RegistrationName")).isEqualTo("CONSORCIO TEXTIL C&J S.A.C.");
    }

    @Test
    void boletaLlevaLosDatosYTotalesQuePideSunat() throws Exception {
        Document xml = parsear(firmador.firmar(generador.generar(boleta(), empresa())).xml());

        assertThat(xml.getDocumentElement().getLocalName()).isEqualTo("Invoice");
        assertThat(cbc(xml, "ID")).isEqualTo("B001-15");
        assertThat(cbc(xml, "InvoiceTypeCode")).isEqualTo("03");
        assertThat(cbc(xml, "Note")).isEqualTo("CIENTO SESENTA Y NUEVE CON 80/100 SOLES");
        assertThat(cbc(xml, "PayableAmount")).isEqualTo("169.80");
        // Descuento de la línea, sin IGV: 2 x 76.1864... = 152.37 - 143.90 = 8.47
        assertThat(cbc(xml, "Amount")).isEqualTo("8.47");
        assertThat(xml.getElementsByTagNameNS(NS_CBC, "PaymentMeansID").getLength())
                .as("la forma de pago solo va en facturas").isZero();
    }

    @Test
    void notaDeCreditoReferenciaAlComprobanteYSuMotivo() throws Exception {
        Comprobante boleta = boleta();
        Comprobante nota = boleta();
        nota.setTipoComprobante(TipoComprobante.NOTA_CREDITO);
        nota.setSerie("BC01");
        nota.setCorrelativo(3);
        nota.setComprobanteOrigen(boleta);
        nota.setMotivoNotaCredito(MotivoNotaCredito.DEVOLUCION_POR_ITEM);
        nota.setSustento("Cambio de talla");

        Document xml = parsear(firmador.firmar(generador.generar(nota, empresa())).xml());

        assertThat(xml.getDocumentElement().getLocalName()).isEqualTo("CreditNote");
        assertThat(cbc(xml, "ReferenceID")).isEqualTo("B001-15");
        assertThat(cbc(xml, "ResponseCode")).isEqualTo("07");
        assertThat(cbc(xml, "DocumentTypeCode")).isEqualTo("03");
        assertThat(xml.getElementsByTagNameNS(NS_CBC, "CreditedQuantity").getLength()).isEqualTo(1);
        // En notas de crédito el descuento va dentro del valor unitario (SUNAT no resta el
        // AllowanceCharge de la línea): 143.90 / 2 = 71.95.
        assertThat(ordenDeHijos(xml, "CreditNoteLine")).doesNotContain("AllowanceCharge");
        var precios = xml.getElementsByTagNameNS(NS_CBC, "PriceAmount");
        assertThat(precios.item(precios.getLength() - 1).getTextContent()).isEqualTo("71.95");
    }

    @Test
    void notaDeDebitoConSuMotivoTotalesYLineaDeConcepto() throws Exception {
        Comprobante factura = boleta();
        factura.setTipoComprobante(TipoComprobante.FACTURA);
        factura.setSerie("F001");
        Comprobante nota = new Comprobante();
        nota.setTipoComprobante(TipoComprobante.NOTA_DEBITO);
        nota.setSerie("FD01");
        nota.setCorrelativo(2);
        nota.setFechaEmision(factura.getFechaEmision());
        nota.copiarClienteDe(factura);
        nota.setComprobanteOrigen(factura);
        nota.setMotivoNotaDebito(MotivoNotaDebito.PENALIDADES);
        nota.setSustento("Penalidad por pago fuera de plazo");
        ComprobanteDetalle concepto = new ComprobanteDetalle();
        concepto.setDescripcion("Penalidad");
        concepto.setUnidadMedida("ZZ");
        concepto.setTipoAfectacionIgv("10");
        concepto.setCantidad(1);
        concepto.setPrecioUnitario(new BigDecimal("23.60"));
        concepto.setDescuento(BigDecimal.ZERO);
        concepto.setValorVenta(new BigDecimal("20.00"));
        concepto.setIgv(new BigDecimal("3.60"));
        concepto.setTotal(new BigDecimal("23.60"));
        nota.agregarDetalle(concepto);
        nota.recalcularTotales();

        FirmadorXml.XmlFirmado firmado = firmador.firmar(generador.generar(nota, empresa()));
        Document xml = parsear(firmado.xml());

        assertThat(firmaValida(xml)).isTrue();
        assertThat(xml.getDocumentElement().getLocalName()).isEqualTo("DebitNote");
        assertThat(cbc(xml, "ResponseCode")).isEqualTo("03");
        assertThat(cbc(xml, "ReferenceID")).isEqualTo("F001-15");
        assertThat(cbc(xml, "DebitedQuantity")).isEqualTo("1");
        assertThat(xml.getElementsByTagNameNS(NS_CAC, "RequestedMonetaryTotal").getLength()).isEqualTo(1);
        assertThat(xml.getElementsByTagNameNS(NS_CAC, "LegalMonetaryTotal").getLength()).isZero();
        assertThat(cbc(xml, "PayableAmount")).isEqualTo("23.60");
        assertThat(firmado.xml()).as("el concepto no tiene código de producto").doesNotContain("SellersItemIdentification");
    }

    @Test
    void laPenalidadVaConCodigo13DesdeEl2027YCon03Antes() throws Exception {
        Comprobante factura = boleta();
        factura.setTipoComprobante(TipoComprobante.FACTURA);
        factura.setSerie("F001");
        Comprobante nota = new Comprobante();
        nota.setTipoComprobante(TipoComprobante.NOTA_DEBITO);
        nota.setSerie("FD01");
        nota.setCorrelativo(3);
        nota.copiarClienteDe(factura);
        nota.setComprobanteOrigen(factura);
        nota.setMotivoNotaDebito(MotivoNotaDebito.PENALIDADES);
        nota.setSustento("Penalidad por pago fuera de plazo");
        ComprobanteDetalle concepto = new ComprobanteDetalle();
        concepto.setDescripcion("Penalidad");
        concepto.setUnidadMedida("ZZ");
        concepto.setTipoAfectacionIgv("30");
        concepto.setCantidad(1);
        concepto.setPrecioUnitario(new BigDecimal("20.00"));
        concepto.setDescuento(BigDecimal.ZERO);
        concepto.setValorVenta(new BigDecimal("20.00"));
        concepto.setIgv(BigDecimal.ZERO);
        concepto.setTotal(new BigDecimal("20.00"));
        nota.agregarDetalle(concepto);
        nota.recalcularTotales();

        nota.setFechaEmision(OffsetDateTime.of(2026, 12, 31, 23, 0, 0, 0, ZoneOffset.ofHours(-5)));
        assertThat(cbc(parsear(firmador.firmar(generador.generar(nota, empresa())).xml()), "ResponseCode"))
                .as("el 13 aun no existe en 2026").isEqualTo("03");

        nota.setFechaEmision(OffsetDateTime.of(2027, 1, 1, 9, 0, 0, 0, ZoneOffset.ofHours(-5)));
        Document xml = parsear(firmador.firmar(generador.generar(nota, empresa())).xml());
        assertThat(cbc(xml, "ResponseCode")).isEqualTo("13");
        assertThat(cbc(xml, "PayableAmount")).isEqualTo("20.00");
        assertThat(xml.getElementsByTagNameNS(NS_CBC, "TaxAmount").item(0).getTextContent())
                .as("sin IGV: ERR-3507").isEqualTo("0.00");
    }

    @Test
    void laBonificacionVaComoOperacionGratuitaSinSumarAlTotal() throws Exception {
        Comprobante boleta = boleta();
        ComprobanteDetalle regalo = new ComprobanteDetalle();
        regalo.setSku("MOM01-AZU-30");
        regalo.setDescripcion("Jean Mom Fit Clásico - Azul talla 30");
        regalo.setUnidadMedida("NIU");
        regalo.setTipoAfectacionIgv("31");
        regalo.setCantidad(1);
        regalo.setPrecioUnitario(new BigDecimal("89.90"));
        regalo.setDescuento(BigDecimal.ZERO);
        regalo.setValorVenta(new BigDecimal("76.19"));
        regalo.setIgv(BigDecimal.ZERO);
        regalo.setTotal(BigDecimal.ZERO);
        boleta.agregarDetalle(regalo);
        boleta.recalcularTotales();
        assertThat(boleta.getOpGratuitas()).isEqualByComparingTo("76.19");
        assertThat(boleta.getTotal()).as("el regalo no se cobra").isEqualByComparingTo("169.80");

        FirmadorXml.XmlFirmado firmado = firmador.firmar(generador.generar(boleta, empresa()));
        Document xml = parsear(firmado.xml());

        assertThat(firmaValida(xml)).isTrue();
        assertThat(cbc(xml, "PayableAmount")).isEqualTo("169.80");
        assertThat(firmado.xml())
                .contains("languageLocaleID=\"1002\">TRANSFERENCIA GRATUITA")
                .contains("<cbc:ID>9996</cbc:ID>").contains("<cbc:Name>GRA</cbc:Name>")
                .contains("<cbc:TaxExemptionReasonCode>31</cbc:TaxExemptionReasonCode>")
                .contains("<cbc:PriceTypeCode>02</cbc:PriceTypeCode>");
        var lineas = xml.getElementsByTagNameNS(NS_CAC, "InvoiceLine");
        assertThat(lineas.getLength()).isEqualTo(2);
        org.w3c.dom.Element linea = (org.w3c.dom.Element) lineas.item(1);
        assertThat(linea.getElementsByTagNameNS(NS_CBC, "LineExtensionAmount").item(0).getTextContent()).isEqualTo("76.19");
        var precios = linea.getElementsByTagNameNS(NS_CBC, "PriceAmount");
        assertThat(precios.item(0).getTextContent()).as("valor referencial unitario").isEqualTo("76.19");
        assertThat(precios.item(precios.getLength() - 1).getTextContent()).as("precio cobrado").isEqualTo("0.00");
        // El total de impuestos del documento solo suma el IGV: la base gratuita va en su propio subtotal.
        var totalImpuestos = xml.getDocumentElement().getElementsByTagNameNS(NS_CBC, "TaxAmount").item(0);
        assertThat(totalImpuestos.getTextContent()).isEqualTo(boleta.getTotalIgv().toPlainString());
    }

    @Test
    void enLaLineaDeFacturaElDescuentoVaAntesQueLosImpuestos() throws Exception {
        Document xml = parsear(firmador.firmar(generador.generar(boleta(), empresa())).xml());
        assertThat(ordenDeHijos(xml, "InvoiceLine")).containsSubsequence("PricingReference", "AllowanceCharge", "TaxTotal", "Item");
    }

    private static java.util.List<String> ordenDeHijos(Document xml, String elemento) {
        return ordenDeHijos(xml, "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2", elemento);
    }

    private static java.util.List<String> ordenDeHijos(Document xml, String espacioNombres, String elemento) {
        var linea = xml.getElementsByTagNameNS(espacioNombres, elemento).item(0);
        java.util.List<String> nombres = new java.util.ArrayList<>();
        for (var hijo = linea.getFirstChild(); hijo != null; hijo = hijo.getNextSibling()) {
            nombres.add(hijo.getLocalName());
        }
        return nombres;
    }

    @Test
    void nombreDeArchivoSegunSunat() {
        assertThat(GeneradorXmlUbl.nombreArchivo(boleta(), empresa())).isEqualTo("20000000001-03-B001-15");
    }

    // ---------- Comunicación de baja y resumen diario ----------

    @Test
    void comunicacionDeBajaFirmadaConSusLineas() throws Exception {
        Comprobante factura = boleta();
        factura.setTipoComprobante(TipoComprobante.FACTURA);
        factura.setSerie("F001");
        ResumenSunat baja = resumen(TipoResumen.RA, factura, "Error en el RUC del cliente");

        FirmadorXml.XmlFirmado firmado = firmador.firmar(generadorResumen.generar(baja, empresa()));
        Document xml = parsear(firmado.xml());

        assertThat(firmaValida(xml)).isTrue();
        assertThat(xml.getDocumentElement().getLocalName()).isEqualTo("VoidedDocuments");
        assertThat(cbc(xml, "ID")).isEqualTo("RA-20261022-3");
        assertThat(cbc(xml, "ReferenceDate")).isEqualTo("2026-10-10");
        assertThat(cbc(xml, "IssueDate")).isEqualTo("2026-10-22");
        assertThat(sac(xml, "DocumentSerialID")).isEqualTo("F001");
        assertThat(sac(xml, "DocumentNumberID")).isEqualTo("15");
        assertThat(sac(xml, "VoidReasonDescription")).isEqualTo("Error en el RUC del cliente");
        assertThat(GeneradorResumenXml.nombreArchivo(baja, empresa())).isEqualTo("20000000001-RA-20261022-3");
    }

    @Test
    void resumenDiarioInformaLaNotaAnuladaConLaBoletaQueModifica() throws Exception {
        Comprobante boleta = boleta();
        Comprobante nota = boleta();
        nota.setTipoComprobante(TipoComprobante.NOTA_CREDITO);
        nota.setSerie("BC01");
        nota.setCorrelativo(3);
        nota.setComprobanteOrigen(boleta);

        String texto = firmador.firmar(generadorResumen.generar(resumen(TipoResumen.RC, nota, "Error"), empresa())).xml();
        Document xml = parsear(texto);

        assertThat(firmaValida(xml)).isTrue();
        assertThat(xml.getDocumentElement().getLocalName()).isEqualTo("SummaryDocuments");
        assertThat(cbc(xml, "CustomizationID")).isEqualTo("1.1");
        assertThat(cbc(xml, "DocumentTypeCode")).isEqualTo("07");
        assertThat(texto).contains("<cbc:ID>BC01-3</cbc:ID>", "<cac:InvoiceDocumentReference><cbc:ID>B001-15</cbc:ID>");
        assertThat(cbc(xml, "ConditionCode")).isEqualTo("3");
        assertThat(sac(xml, "TotalAmount")).isEqualTo("169.80");
        assertThat(cbc(xml, "PaidAmount")).isEqualTo("143.90");
        assertThat(cbc(xml, "InstructionID")).isEqualTo("01");
        assertThat(cbc(xml, "Percent")).as("SUNAT rechaza sin la tasa (2992)").isEqualTo("18");
        // El orden lo exige el esquema: cliente, referencia, estado, montos, impuestos.
        assertThat(ordenDeHijos(xml, NS_SAC, "SummaryDocumentsLine")).containsSubsequence(
                "AccountingCustomerParty", "BillingReference", "Status", "TotalAmount", "BillingPayment", "TaxTotal");
    }

    @Test
    void resumenDel2027SeparaLasGratuitasEInformaElNombreDelAdquirente() throws Exception {
        Comprobante boleta = boleta();
        ComprobanteDetalle regalo = new ComprobanteDetalle();
        regalo.setSku("MOM01-AZU-30");
        regalo.setDescripcion("Jean Mom Fit Clasico - Azul talla 30");
        regalo.setUnidadMedida("NIU");
        regalo.setTipoAfectacionIgv("31");
        regalo.setCantidad(1);
        regalo.setPrecioUnitario(new BigDecimal("89.90"));
        regalo.setDescuento(BigDecimal.ZERO);
        regalo.setValorVenta(new BigDecimal("76.19"));
        regalo.setIgv(BigDecimal.ZERO);
        regalo.setTotal(BigDecimal.ZERO);
        boleta.agregarDetalle(regalo);
        boleta.recalcularTotales();

        String texto2026 = firmador.firmar(generadorResumen.generar(resumen(TipoResumen.RC, boleta, null), empresa())).xml();
        assertThat(texto2026).contains("<cbc:InstructionID>05</cbc:InstructionID>")
                .doesNotContain("<cbc:InstructionID>08</cbc:InstructionID>")
                .doesNotContain("RegistrationName>Juan");

        ResumenSunat r = resumen(TipoResumen.RC, boleta, null);
        r.setFechaGeneracion(LocalDate.of(2027, 1, 2));
        r.setFechaReferencia(LocalDate.of(2027, 1, 2));
        String texto = firmador.firmar(generadorResumen.generar(r, empresa())).xml();
        Document xml = parsear(texto);

        assertThat(firmaValida(xml)).isTrue();
        assertThat(texto).as("el 05 se desactiva en 2027").doesNotContain("<cbc:InstructionID>05</cbc:InstructionID>")
                .contains("76.19</cbc:PaidAmount><cbc:InstructionID>08</cbc:InstructionID>")
                .contains("143.90</cbc:PaidAmount><cbc:InstructionID>01</cbc:InstructionID>")
                .contains("<cac:Party><cac:PartyLegalEntity><cbc:RegistrationName>Juan Pérez Rojas</cbc:RegistrationName>");
        assertThat(cbc(xml, "Percent")).isEqualTo("18");
        assertThat(ordenDeHijos(xml, NS_CAC, "AccountingCustomerParty"))
                .containsExactly("CustomerAssignedAccountID", "AdditionalAccountID", "Party");
    }

    @Test
    void elResumenNoNombraAClientesVarios() throws Exception {
        Comprobante boleta = boleta();
        boleta.setClienteTipoDocumento("0");
        boleta.setClienteNumeroDocumento("00000000");
        boleta.setClienteNombre("CLIENTES VARIOS");
        ResumenSunat r = resumen(TipoResumen.RC, boleta, null);
        r.setFechaGeneracion(LocalDate.of(2027, 1, 2));

        assertThat(firmador.firmar(generadorResumen.generar(r, empresa())).xml()).doesNotContain("RegistrationName>CLIENTES");
    }

    private static ResumenSunat resumen(TipoResumen tipo, Comprobante comprobante, String motivo) {
        ResumenSunat r = new ResumenSunat();
        r.setTipo(tipo);
        r.setFechaGeneracion(LocalDate.of(2026, 10, 22));
        r.setCorrelativo(3);
        r.setFechaReferencia(LocalDate.of(2026, 10, 10));
        r.agregar(comprobante, motivo);
        return r;
    }

    private static boolean firmaValida(Document xml) throws Exception {
        NodeList firmas = xml.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature");
        DOMValidateContext contexto = new DOMValidateContext(new SelectorX509(), firmas.item(0));
        return XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(contexto).validate(contexto);
    }

    private static String sac(Document xml, String nombre) {
        return xml.getElementsByTagNameNS(NS_SAC, nombre).item(0).getTextContent();
    }

    // ---------- Datos ----------

    private static Empresa empresa() {
        Empresa e = new Empresa();
        e.setRuc("20000000001");
        // Con "&" en la razón social y en el nombre comercial: en XML debe ir escapado (&amp;).
        e.setRazonSocial("CONSORCIO TEXTIL C&J S.A.C.");
        e.setNombreComercial("KISSME JEANS & Co.");
        e.setDireccionFiscal("Jr. Gamarra 100, La Victoria");
        e.setUbigeo("150115");
        return e;
    }

    /** Boleta de 2 jeans a 89.90 con S/ 10 de descuento: total 169.80, base 143.90, IGV 25.90. */
    private static Comprobante boleta() {
        Comprobante c = new Comprobante();
        c.setTipoComprobante(TipoComprobante.BOLETA);
        c.setSerie("B001");
        c.setCorrelativo(15);
        c.setFechaEmision(OffsetDateTime.of(2026, 10, 10, 15, 30, 0, 0, ZoneOffset.ofHours(-5)));
        c.setClienteTipoDocumento("1");
        c.setClienteNumeroDocumento("45678912");
        c.setClienteNombre("Juan Pérez Rojas");
        ComprobanteDetalle d = new ComprobanteDetalle();
        d.setSku("MOM01-AZU-28");
        d.setDescripcion("Jean Mom Fit Clásico - Azul talla 28");
        d.setUnidadMedida("NIU");
        d.setTipoAfectacionIgv("10");
        d.setCantidad(2);
        d.setPrecioUnitario(new BigDecimal("89.90"));
        d.setDescuento(new BigDecimal("10.00"));
        d.setValorVenta(new BigDecimal("143.90"));
        d.setIgv(new BigDecimal("25.90"));
        d.setTotal(new BigDecimal("169.80"));
        c.agregarDetalle(d);
        c.recalcularTotales();
        return c;
    }

    private static Document parsear(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }

    private static String cbc(Document xml, String nombre) {
        return xml.getElementsByTagNameNS(NS_CBC, nombre).item(0).getTextContent();
    }

    /** Toma la clave pública del certificado incluido en la firma. */
    private static class SelectorX509 extends KeySelector {
        @Override
        public KeySelectorResult select(KeyInfo keyInfo, Purpose purpose, AlgorithmMethod method, XMLCryptoContext context) {
            for (Object contenido : keyInfo.getContent()) {
                if (contenido instanceof X509Data datos) {
                    for (Object o : datos.getContent()) {
                        if (o instanceof X509Certificate cert) {
                            return cert::getPublicKey;
                        }
                    }
                }
            }
            throw new IllegalStateException("La firma no incluye el certificado");
        }
    }
}
