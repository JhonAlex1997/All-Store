package com.allstore.api.venta;

import com.allstore.api.cliente.entity.TipoDocumentoIdentidad;
import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.compra.dto.AnularCompraRequest;
import com.allstore.api.compra.dto.CompraRequest;
import com.allstore.api.compra.dto.CompraResponse;
import com.allstore.api.compra.dto.ProveedorRequest;
import com.allstore.api.compra.dto.ValidezPeriodoResponse;
import com.allstore.api.compra.entity.TipoDocumentoCompra;
import com.allstore.api.compra.entity.ValidezCompra;
import com.allstore.api.compra.service.CompraService;
import com.allstore.api.compra.service.ProveedorService;
import com.allstore.api.compra.service.ValidezCompraService;
import com.allstore.api.config.JpaAuditingConfig;
import com.allstore.api.contabilidad.controller.PaqueteContadorController;
import com.allstore.api.contabilidad.dto.ComparacionSireResponse;
import com.allstore.api.contabilidad.dto.ComparacionSireResponse.TipoDiferencia;
import com.allstore.api.contabilidad.service.RegistroComprasService;
import com.allstore.api.contabilidad.service.SireService;
import com.allstore.api.empresa.dto.EmpresaRequest;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.empresa.service.EmpresaService;
import com.allstore.api.facturacion.api.ClienteSire;
import com.allstore.api.facturacion.api.ClienteSire.Libro;
import com.allstore.api.facturacion.api.ClienteValidez;
import com.allstore.api.facturacion.service.EnvioSunatService;
import com.allstore.api.facturacion.service.ServicioEnvioSunat;
import com.allstore.api.venta.dto.AnularVentaRequest;
import com.allstore.api.venta.dto.VentaResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.core.io.Resource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Validez de las facturas de proveedores, propuesta del SIRE comparada y paquete del contador, con SUNAT simulada. */
class ConsultasSunatIntegrationTest extends TiendaDePrueba {

    private static final YearMonth PERIODO = YearMonth.of(2025, 4);
    private static final String RUC_PROVEEDOR = "20100047218";
    private static final ClienteValidez.Resultado VALIDO = new ClienteValidez.Resultado("1", "00", "00", List.of());

    @Autowired private ValidezCompraService validezCompraService;
    @Autowired private CompraService compraService;
    @Autowired private ProveedorService proveedorService;
    @Autowired private RegistroComprasService registroComprasService;
    @Autowired private SireService sireService;
    @Autowired private PaqueteContadorController paqueteContador;
    @Autowired private EnvioSunatService envioSunatService;
    @Autowired private EmpresaService empresaService;

    @MockitoBean private ClienteValidez clienteValidez;
    @MockitoBean private ClienteSire clienteSire;
    @MockitoBean private ServicioEnvioSunat servicioEnvio;

    private String ruc;
    private Long proveedor;

    @BeforeEach
    void preparar() throws Exception {
        if (empresaService.buscarEntidad().isEmpty()) {
            empresaService.guardar(new EmpresaRequest("20000000001", "EMPRESA PRUEBA SAC", null,
                    "Jr. Prueba 1", "150115", null, null, null, null, null));
        }
        ruc = empresaService.obtenerEntidad().getRuc();
        proveedor = proveedorService.crear(new ProveedorRequest(TipoDocumentoIdentidad.RUC, RUC_PROVEEDOR,
                "TEXTIL PRUEBA SAC", null, null, null, null)).id();
        when(clienteValidez.configurado()).thenReturn(true);
        when(clienteSire.configurado()).thenReturn(true);
        when(servicioEnvio.enviar(anyString(), any())).thenReturn(
                new ServicioEnvioSunat.Respuesta(true, "0", "Aceptado", List.of(), new byte[]{1}));
    }

    // ---------- Validez de compras ----------

    @Test
    void consultaLaFacturaDelProveedorYGuardaLaRespuesta() throws Exception {
        Long factura = compra(TipoDocumentoCompra.FACTURA, "F001", "15");
        when(clienteValidez.consultar(ruc, RUC_PROVEEDOR, "01", "F001", "15", PERIODO.atDay(10), new BigDecimal("118.00"))).thenReturn(VALIDO);

        assertThat(compraService.obtenerDetalle(factura).validez()).isNull();
        CompraResponse.Validez validez = validezCompraService.validar(factura).validez();

        assertThat(validez.conforme()).isTrue();
        assertThat(validez.estado()).isEqualTo(ValidezCompra.Estado.ACEPTADO);
        assertThat(compraService.obtenerDetalle(factura).validez()).isEqualTo(validez);
    }

    @Test
    void unaFacturaValidaDeUnProveedorNoHabidoSeObserva() throws Exception {
        Long factura = compra(TipoDocumentoCompra.FACTURA, "F001", "16");
        responder(new ClienteValidez.Resultado("1", "10", "12", List.of()));
        CompraResponse.Validez validez = validezCompraService.validar(factura).validez();
        assertThat(validez.comprobanteValido()).isTrue();
        assertThat(validez.conforme()).isFalse();
        assertThat(validez.mensaje()).contains("con baja definitiva", "no habido", "contador");
    }

    @Test
    void validaElMesSaltandoLasConformesYElRegistroAdvierteLasQueNoExisten() throws Exception {
        Long buena = compra(TipoDocumentoCompra.FACTURA, "F001", "20");
        compra(TipoDocumentoCompra.FACTURA, "F001", "21");
        compra(TipoDocumentoCompra.RECIBO_HONORARIOS, "E001", "1");
        compraService.anular(compra(TipoDocumentoCompra.FACTURA, "F001", "22"), new AnularCompraRequest("Error"));
        responder(VALIDO);
        validezCompraService.validar(buena);
        responder(new ClienteValidez.Resultado("0", null, null, List.of()));

        ValidezPeriodoResponse r = validezCompraService.validarPeriodo(PERIODO);

        assertThat(r.consultados()).isEqualTo(1);
        assertThat(r.conformes()).isEqualTo(1);
        assertThat(r.error()).isNull();
        assertThat(r.observados()).singleElement().satisfies(c -> assertThat(c.documento()).isEqualTo("F001-21"));
        assertThat(registroComprasService.generar(PERIODO).advertencias())
                .anyMatch(a -> a.contains("SUNAT no reconoce como válidos: F001-21 de TEXTIL PRUEBA SAC"));
    }

    @Test
    void siSunatSeCaeAMitadDelMesInformaHastaDondeLlego() throws Exception {
        compra(TipoDocumentoCompra.FACTURA, "F001", "30");
        compra(TipoDocumentoCompra.FACTURA, "F001", "31");
        compra(TipoDocumentoCompra.FACTURA, "F001", "32");
        when(clienteValidez.consultar(any(), any(), any(), any(), any(), any(), any())).thenReturn(VALIDO).thenThrow(new IOException("HTTP 503"));
        ValidezPeriodoResponse r = validezCompraService.validarPeriodo(PERIODO);
        assertThat(r.consultados()).isEqualTo(1);
        assertThat(r.error()).contains("1 de 3", "HTTP 503");
        verify(clienteValidez, times(2)).consultar(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void noConsultaSinCredencialesNiDocumentosQueSunatNoCubre() {
        Long recibo = compra(TipoDocumentoCompra.RECIBO_HONORARIOS, "E001", "2");
        assertThatThrownBy(() -> validezCompraService.validar(recibo)).isInstanceOf(BusinessException.class).hasMessageContaining("facturas y boletas");
        when(clienteValidez.configurado()).thenReturn(false);
        assertThatThrownBy(() -> validezCompraService.validar(recibo)).hasMessageContaining("SUNAT_VALIDEZ_CLIENT_ID");
    }

    // ---------- SIRE ----------

    @Test
    void comparaLaPropuestaDeComprasConLoRegistrado() throws Exception {
        Long igual = compra(TipoDocumentoCompra.FACTURA, "F001", "00000040");
        Long distinta = compra(TipoDocumentoCompra.FACTURA, "F001", "41");
        Long faltante = compra(TipoDocumentoCompra.FACTURA, "F001", "42");
        compra(TipoDocumentoCompra.BOLETA, "B001", "1");
        propuesta(Libro.COMPRAS, """
                RUC|Apellidos y Nombres o Razón social|Periodo|CAR SUNAT|Fecha de emisión|Fecha Vcto/Pago|Tipo CP/Doc.|Serie del CDP|Año|Nro CP o Doc. Nro Inicial (Rango)|Nro Final (Rango)|Tipo Doc Identidad|Nro Doc Identidad|Apellidos Nombres/ Razón  Social|BI Gravado DG|IGV / IPM DG|Total CP|Moneda
                R|E|202504|x|10/04/2025||01|F001||40||6|20100047218|TEXTIL PRUEBA SAC|100.00|18.00|118.00|PEN
                R|E|202504|x|10/04/2025||01|F001||41||6|20100047218|TEXTIL PRUEBA SAC|200.00|36.00|236.00|PEN
                R|E|202504|x|12/04/2025||01|F001||40||6|20131312955|OTRO PROVEEDOR|50.00|9.00|59.00|PEN
                """);

        ComparacionSireResponse r = sireService.comparar(Libro.COMPRAS, PERIODO, "T1");

        assertThat(r.lista()).isTrue();
        assertThat(r.enPropuesta()).isEqualTo(3);
        assertThat(r.enRegistro()).as("la boleta no cuenta: SUNAT no la propone").isEqualTo(3);
        assertThat(r.coinciden()).isEqualTo(1);
        assertThat(r.totalPropuesta()).isEqualByComparingTo("413.00");
        assertThat(r.totalRegistro()).isEqualByComparingTo("354.00");
        assertThat(r.diferencias()).extracting(d -> d.tipo() + " " + d.documentoId()).containsExactly(
                TipoDiferencia.IMPORTE_DISTINTO + " " + distinta, TipoDiferencia.SOLO_EN_SISTEMA + " " + faltante,
                TipoDiferencia.SOLO_EN_SUNAT + " null");
        assertThat(r.diferencias().getLast().contraparte()).isEqualTo("OTRO PROVEEDOR");
        assertThat(r.diferencias()).noneMatch(d -> igual.equals(d.documentoId()));
    }

    @Test
    void mientrasSunatPreparaLaPropuestaInformaElAvance() throws Exception {
        when(clienteSire.pedirPropuesta(ruc, Libro.VENTAS, "202504")).thenReturn("T1");
        assertThat(sireService.pedir(Libro.VENTAS, PERIODO).ticket()).isEqualTo("T1");
        when(clienteSire.consultar(ruc, Libro.VENTAS, "202504", "T1"))
                .thenReturn(new ClienteSire.Ticket(false, false, "En proceso", null, List.of()));
        ComparacionSireResponse r = sireService.comparar(Libro.VENTAS, PERIODO, "T1");
        assertThat(r.lista()).isFalse();
        assertThat(r.estadoSunat()).isEqualTo("En proceso");

        YearMonth actual = YearMonth.now(JpaAuditingConfig.ZONA_LIMA);
        assertThatThrownBy(() -> sireService.pedir(Libro.VENTAS, actual)).hasMessageContaining("se puede generar en el SIRE desde el");
    }

    @Test
    void unArchivoConOtroFormatoSeRechazaEnVezDeCompararMal() throws Exception {
        propuesta(Libro.VENTAS, "Fecha|Serie|Total\n10/04/2025|F001|10.00\n");
        assertThatThrownBy(() -> sireService.comparar(Libro.VENTAS, PERIODO, "T1")).isInstanceOf(BusinessException.class)
                .hasMessageContaining("no tiene el formato esperado").hasMessageContaining("tipo cp doc");
    }

    // ---------- Paquete del contador ----------

    @Test
    void elPaqueteTraeXmlConstanciaYPdfDeCadaComprobanteYLasBajas() throws Exception {
        VentaResponse boleta = aceptada(vender(TipoComprobante.BOLETA, serieBoleta, null, List.of(item(jeanA, 1, null)), List.of(efectivo("89.90", null))));
        aceptada(vender(TipoComprobante.FACTURA, serieFactura, clienteRuc, List.of(item(jeanB, 1, null)), List.of(efectivo("89.90", null))));
        vender(TipoComprobante.NOTA_VENTA, serieNotaVenta, null, List.of(item(jeanB, 1, null)), List.of(efectivo("89.90", null)));
        anulacionService.anular(boleta.id(), new AnularVentaRequest("Error"));
        YearMonth actual = YearMonth.now(JpaAuditingConfig.ZONA_LIMA);

        Map<String, byte[]> zip = descomprimir(paqueteContador.descargar(actual, true));

        assertThat(zip).containsKeys("XML/" + ruc + "-03-B991-1.xml", "CDR/R-" + ruc + "-03-B991-1.zip", "XML/" + ruc + "-01-F991-1.xml",
                "CDR/R-" + ruc + "-01-F991-1.zip", "resumen.csv");
        assertThat(zip.keySet()).filteredOn(n -> n.startsWith("PDF/")).hasSizeGreaterThanOrEqualTo(2);
        assertThat(zip.keySet()).as("la baja de la boleta").anyMatch(n -> n.startsWith("XML/" + ruc + "-RC-"));
        assertThat(zip.keySet()).as("la nota de venta no es comprobante").noneMatch(n -> n.contains("NV91"));
        assertThat(new String(zip.get("XML/" + ruc + "-03-B991-1.xml"), StandardCharsets.UTF_8)).contains("B991");
        assertThat(new String(zip.get("resumen.csv"), StandardCharsets.UTF_8)).contains("ANULADO", "ACEPTADO", "EMPRESA PRUEBA SAC");

        assertThat(descomprimir(paqueteContador.descargar(actual, false)).keySet()).noneMatch(n -> n.startsWith("PDF/"));
        assertThatThrownBy(() -> paqueteContador.descargar(YearMonth.of(2001, 1), true)).hasMessageContaining("No hay comprobantes");
    }

    // ---------- Apoyo ----------

    private void responder(ClienteValidez.Resultado resultado) throws IOException {
        when(clienteValidez.consultar(any(), any(), any(), any(), any(), any(), any())).thenReturn(resultado);
    }

    private void propuesta(Libro libro, String texto) throws IOException {
        ClienteSire.Archivo archivo = new ClienteSire.Archivo("p.zip", null);
        ClienteSire.Ticket ticket = new ClienteSire.Ticket(true, false, "Terminado", "10", List.of(archivo));
        when(clienteSire.consultar(ruc, libro, "202504", "T1")).thenReturn(ticket);
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(salida)) {
            zip.putNextEntry(new ZipEntry("propuesta.txt"));
            zip.write(texto.getBytes(StandardCharsets.UTF_8));
        }
        when(clienteSire.descargar(eq(ruc), eq(libro), eq("202504"), eq("T1"), any(), eq(archivo))).thenReturn(salida.toByteArray());
    }

    private Long compra(TipoDocumentoCompra tipo, String serie, String numero) {
        LocalDate dia = PERIODO.atDay(10);
        return compraService.registrar(new CompraRequest(proveedor, tienda, tipo, serie, numero, dia, null, null, false,
                List.of(new CompraRequest.Item(null, null, "Servicio de prueba", BigDecimal.ONE, new BigDecimal("100.00"), null)))).id();
    }

    private VentaResponse aceptada(VentaResponse venta) {
        envioSunatService.enviarAhora(venta.id(), false);
        return venta;
    }

    private static Map<String, byte[]> descomprimir(ResponseEntity<Resource> respuesta) throws IOException {
        Map<String, byte[]> archivos = new LinkedHashMap<>();
        try (InputStream cuerpo = respuesta.getBody().getInputStream(); ZipInputStream zip = new ZipInputStream(cuerpo)) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                archivos.put(e.getName(), zip.readAllBytes());
            }
        }
        return archivos;
    }
}
