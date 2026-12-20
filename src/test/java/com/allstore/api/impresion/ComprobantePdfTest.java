package com.allstore.api.impresion;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** PDF del comprobante, sin base de datos: se lee su texto y se decodifica el QR generado. */
class ComprobantePdfTest {

    private static final String QR = "20000000001|03|B001|15|25.90|169.80|2026-10-10|1|45678912|abc123=|";

    private final ComprobantePdf generador = new ComprobantePdf();

    @Test
    void ticketTraeLoQueExigeSunat() throws Exception {
        byte[] pdf = generador.generar(boleta(null), FormatoImpresion.TICKET);
        String texto = texto(pdf);

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(texto).contains("BOLETA DE VENTA ELECTRÓNICA", "B001-00000015", "RUC 20000000001",
                "Juan Pérez Rojas", "169.80", "SON: CIENTO SESENTA Y NUEVE CON 80/100 SOLES",
                "Hash:", "abc123=", "Representación impresa");
        // Una sola página de 80 mm de ancho: la impresora térmica corta donde termina.
        PdfReader lector = new PdfReader(pdf);
        assertThat(lector.getNumberOfPages()).isEqualTo(1);
        assertThat(lector.getPageSize(1).getWidth()).isCloseTo(226.77f, org.assertj.core.data.Offset.offset(0.1f));
    }

    @Test
    void a4ConMarcaDeAguaCuandoCorresponde() throws Exception {
        String texto = texto(generador.generar(boleta("ANULADO"), FormatoImpresion.A4));

        assertThat(texto).contains("R.U.C. N° 20000000001", "IMPORTE TOTAL S/", "ANULADO");
    }

    @Test
    void elQrContieneExactamenteElTextoDeSunat() throws Exception {
        BufferedImage imagen = ImageIO.read(new ByteArrayInputStream(CodigoQr.png(QR, 300)));
        int[] pixeles = imagen.getRGB(0, 0, imagen.getWidth(), imagen.getHeight(), null, 0, imagen.getWidth());
        BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(
                new RGBLuminanceSource(imagen.getWidth(), imagen.getHeight(), pixeles)));

        assertThat(new QRCodeReader().decode(bitmap).getText()).isEqualTo(QR);
    }

    @Test
    void montosConFormatoPeruano() {
        assertThat(ComprobantePdf.dinero(new BigDecimal("1234.5"))).isEqualTo("1,234.50");
    }

    @Test
    void conLogoLoDibujaEnElTicketYEnElA4() throws Exception {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(300, 120, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        ImageIO.write(img, "png", png);

        for (FormatoImpresion formato : FormatoImpresion.values()) {
            int sinLogo = imagenes(generador.generar(boleta(null), formato));
            int conLogo = imagenes(generador.generar(boleta(null, png.toByteArray()), formato));
            assertThat(conLogo).as("logo en " + formato).isEqualTo(sinLogo + 1);
        }
    }

    /** Imágenes del PDF (el QR y, si hay, el logo): cada una es un objeto /Subtype /Image. */
    private static int imagenes(byte[] pdf) {
        String crudo = new String(pdf, java.nio.charset.StandardCharsets.ISO_8859_1);
        return crudo.split("/Subtype\\s*/Image", -1).length - 1;
    }

    @Test
    void laProformaLlevaSuVigenciaYNoPagosNiQr() throws Exception {
        DatosImpresion b = boleta(null);
        DatosImpresion proforma = new DatosImpresion("PROFORMA / COTIZACIÓN", "PR01-00000012", null, b.emisor(),
                b.establecimiento(), b.direccionEstablecimiento(), b.fechaEmision(), "cajero", null, b.cliente(), null,
                b.lineas(), b.opGravadas(), b.opExoneradas(), b.opInafectas(), b.totalDescuento(), b.totalIgv(), b.total(),
                b.montoEnLetras(), java.util.List.of(), null, null,
                "Documento informativo: no es un comprobante de pago.", null, java.time.LocalDate.of(2026, 10, 17), 80, null, null);

        for (FormatoImpresion formato : FormatoImpresion.values()) {
            String texto = texto(generador.generar(proforma, formato));
            assertThat(texto).as(formato.name()).contains("PROFORMA / COTIZACIÓN", "PR01-00000012", "17/10/2026",
                    "169.80", "no es un comprobante de pago");
            assertThat(texto).as(formato.name()).doesNotContain("Forma de pago", "Hash:", "Gracias por su compra");
        }
    }

    @Test
    void ticketDe58mmConMensajeAlPieYElDetalleDeCadaPrenda() throws Exception {
        DatosImpresion b = boleta(null);
        DatosImpresion angosto = new DatosImpresion(b.titulo(), b.numero(), null, b.emisor(), b.establecimiento(),
                b.direccionEstablecimiento(), b.fechaEmision(), b.cajero(), null, b.cliente(), null, b.lineas(), b.opGravadas(),
                b.opExoneradas(), b.opInafectas(), b.totalDescuento(), b.totalIgv(), b.total(), b.montoEnLetras(), b.pagos(), b.codigoQr(), b.hash(), b.leyenda(), null, null, 58,
                "Cambios dentro de 7 días con este ticket", null);

        byte[] pdf = generador.generar(angosto, FormatoImpresion.TICKET);
        String texto = texto(pdf);

        // 58 mm = 164.4 puntos de ancho.
        assertThat(new PdfReader(pdf).getPageSize(1).getWidth()).isCloseTo(164.4f, org.assertj.core.data.Offset.offset(0.1f));
        assertThat(texto).contains("Cambios dentro de 7 días con este ticket", "Cód. MOM01-AZU-28", "2 x 89.90",
                "FORMA DE PAGO", "Recibido", "200.00", "Vuelto", "30.20");
    }

    @Test
    void cadaPagoMuestraSuMetodoYEnEfectivoLoRecibidoYElVuelto() throws Exception {
        DatosImpresion b = boleta(null);
        DatosImpresion mixto = new DatosImpresion(b.titulo(), b.numero(), null, b.emisor(), b.establecimiento(),
                b.direccionEstablecimiento(), b.fechaEmision(), b.cajero(), null, b.cliente(), null, b.lineas(), b.opGravadas(),
                b.opExoneradas(), b.opInafectas(), b.totalDescuento(), b.totalIgv(), b.total(), b.montoEnLetras(),
                List.of(new DatosImpresion.Pago("Efectivo", new BigDecimal("100.00"), null, new BigDecimal("150.00"),
                                new BigDecimal("50.00")),
                        new DatosImpresion.Pago("Yape", new BigDecimal("69.80"), "884512", null, BigDecimal.ZERO)),
                b.codigoQr(), b.hash(), b.leyenda(), null, null, 80, null, null);

        String ticket = texto(generador.generar(mixto, FormatoImpresion.TICKET));
        assertThat(ticket).contains("FORMA DE PAGO", "Efectivo", "100.00", "Recibido", "150.00", "Vuelto", "50.00",
                "Yape", "69.80", "N° de operación: 884512");
        assertThat(ticket).doesNotContain("Por mayor", "Total de prendas");

        String a4 = texto(generador.generar(mixto, FormatoImpresion.A4));
        assertThat(a4).contains("Forma de pago: Contado", "Efectivo: S/ 100.00", "Recibido S/ 150.00", "Vuelto S/ 50.00",
                "Yape: S/ 69.80", "N° de operación 884512");
        assertThat(a4).doesNotContain("Por mayor");
    }

    private static DatosImpresion boleta(String marcaDeAgua) {
        return boleta(marcaDeAgua, null);
    }

    private static DatosImpresion boleta(String marcaDeAgua, byte[] logo) {
        return new DatosImpresion(
                "BOLETA DE VENTA ELECTRÓNICA", "B001-00000015", marcaDeAgua,
                new DatosImpresion.Emisor("20000000001", "EMPRESA DEMO S.A.C.", "AllStore Jeans", "Jr. Gamarra 100",
                        "014567890", null, logo),
                "Tienda principal", "Jr. Gamarra 100",
                OffsetDateTime.of(2026, 10, 10, 15, 30, 0, 0, ZoneOffset.ofHours(-5)), "cajero", null,
                new DatosImpresion.Cliente("DNI", "45678912", "Juan Pérez Rojas", null),
                null,
                List.of(new DatosImpresion.Linea(2, "UND", "MOM01-AZU-28", "Jean Mom Fit Clásico - Azul talla 28",
                        new BigDecimal("89.90"), new BigDecimal("10.00"), new BigDecimal("169.80"))),
                new BigDecimal("143.90"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("10.00"),
                new BigDecimal("25.90"), new BigDecimal("169.80"),
                "CIENTO SESENTA Y NUEVE CON 80/100 SOLES",
                List.of(new DatosImpresion.Pago("Efectivo", new BigDecimal("169.80"), null, new BigDecimal("200.00"), new BigDecimal("30.20"))), QR, "abc123=",
                "Representación impresa de la Boleta de Venta Electrónica. Consulte su validez en www.sunat.gob.pe.",
                null, null, 80, null, null);
    }

    private static String texto(byte[] pdf) throws Exception {
        return new PdfTextExtractor(new PdfReader(pdf)).getTextFromPage(1);
    }
}
