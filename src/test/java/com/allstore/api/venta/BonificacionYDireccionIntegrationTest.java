package com.allstore.api.venta;

import com.allstore.api.cliente.dto.DireccionRequest;
import com.allstore.api.cliente.dto.DireccionResponse;
import com.allstore.api.cliente.service.DireccionService;
import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.impresion.FormatoImpresion;
import com.allstore.api.impresion.ImpresionService;
import com.allstore.api.empresa.dto.EmpresaRequest;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.empresa.service.EmpresaService;
import com.allstore.api.venta.dto.ConvertirVentaRequest;
import com.allstore.api.venta.dto.ItemDevolucionRequest;
import com.allstore.api.venta.dto.NotaCreditoRequest;
import com.allstore.api.venta.dto.VentaItemRequest;
import com.allstore.api.venta.dto.VentaRequest;
import com.allstore.api.venta.dto.VentaResponse;
import com.allstore.api.venta.entity.MetodoPago;
import com.allstore.api.venta.entity.MotivoNotaCredito;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Prendas de regalo (operación gratuita ante SUNAT) y direcciones de entrega del cliente. */
class BonificacionYDireccionIntegrationTest extends TiendaDePrueba {

    @Autowired private DireccionService direccionService;
    @Autowired private ImpresionService impresionService;
    @Autowired private EmpresaService empresaService;

    // ---------- Bonificación ----------

    @Test
    void elRegaloVaAValorReferencialSinCobrarseYSaleDelStock() {
        int antes = stock(jeanA, tienda);

        VentaResponse boleta = vender(TipoComprobante.BOLETA, serieBoleta, clienteDni, null, "179.80",
                item(jeanB, 2, null), regalo(jeanA, 1));

        assertThat(boleta.total()).isEqualByComparingTo("179.80");
        assertThat(boleta.opGravadas()).isEqualByComparingTo("152.37");
        assertThat(boleta.opGratuitas()).as("89.90 sin IGV").isEqualByComparingTo("76.19");
        assertThat(boleta.detalles()).filteredOn(VentaResponse.Detalle::gratuito).singleElement().satisfies(d -> {
            assertThat(d.varianteId()).isEqualTo(jeanA);
            assertThat(d.tipoAfectacionIgv()).as("inafecto, retiro por bonificación").isEqualTo("31");
            assertThat(d.total()).isEqualByComparingTo("0.00");
            assertThat(d.igv()).isEqualByComparingTo("0.00");
            assertThat(d.precioUnitario()).isEqualByComparingTo("89.90");
        });
        assertThat(stock(jeanA, tienda)).as("el regalo también sale del stock").isEqualTo(antes - 1);
    }

    @Test
    void laFacturaImpresaMarcaElRegaloLaEntregaYLaLeyendaDeSunat() throws Exception {
        if (empresaService.buscarEntidad().isEmpty()) {
            empresaService.guardar(new EmpresaRequest("20000000001", "EMPRESA PRUEBA SAC", "Jeans Prueba",
                    "Jr. Prueba 1", "150115", null, "ventas@prueba.pe", null, null, null));
        }
        DireccionResponse tienda = direccionService.crear(clienteRuc, direccion("Tienda Gamarra", "Jr. Gamarra 450", "150115"));
        VentaResponse factura = vender(TipoComprobante.FACTURA, serieFactura, clienteRuc, tienda.id(), "89.90",
                item(jeanB, 1, null), regalo(jeanA, 1));

        String texto = new PdfTextExtractor(new PdfReader(
                impresionService.generar(factura.id(), FormatoImpresion.A4).contenido())).getTextFromPage(1);

        assertThat(texto.replaceAll("\\s+", " ")).contains("Entregar en:Jr. Gamarra 450").contains("BONIFICACIÓN - GRATUITO")
                .contains("Op. gratuita").contains("TRANSFERENCIA GRATUITA");
    }

    @Test
    void reglasDelRegalo() {
        assertThatThrownBy(() -> vender(TipoComprobante.NOTA_VENTA, serieNotaVenta, null, null, "89.90",
                item(jeanB, 1, null), regalo(jeanB, 1)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("pagada y de regalo");
        assertThatThrownBy(() -> vender(TipoComprobante.NOTA_VENTA, serieNotaVenta, null, null, "89.90",
                item(jeanB, 1, null), new VentaItemRequest(jeanA, 1, new BigDecimal("5.00"), true)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("no lleva descuento");
        assertThatThrownBy(() -> vender(TipoComprobante.NOTA_VENTA, serieNotaVenta, null, null, "0.00", regalo(jeanA, 1)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void devolverElRegaloNoReembolsaNada() {
        VentaResponse boleta = vender(TipoComprobante.BOLETA, serieBoleta, clienteDni, null, "179.80",
                item(jeanB, 2, null), regalo(jeanA, 1));

        VentaResponse nota = notaCreditoService.emitir(boleta.id(), new NotaCreditoRequest(serieNcBoleta,
                MotivoNotaCredito.DEVOLUCION_POR_ITEM, "Devuelve un jean y el regalo", MetodoPago.EFECTIVO, null,
                List.of(new ItemDevolucionRequest(jeanB, 1), new ItemDevolucionRequest(jeanA, 1))));

        assertThat(nota.total()).as("solo el jean pagado").isEqualByComparingTo("89.90");
        assertThat(nota.opGratuitas()).isEqualByComparingTo("76.19");
    }

    // ---------- Direcciones de entrega ----------

    @Test
    void laVentaCopiaLaDireccionDeEntregaElegidaYLaConversionLaConserva() {
        DireccionResponse gamarra = direccionService.crear(clienteRuc, direccion("Almacén Gamarra", "Jr. Gamarra 450", "150115"));
        direccionService.crear(clienteRuc, direccion("Tienda Arequipa", "Calle Mercaderes 120", "040101"));
        assertThat(direccionService.listar(clienteRuc)).extracting(DireccionResponse::nombre)
                .containsExactly("Almacén Gamarra", "Tienda Arequipa");

        VentaResponse nota = ventaService.crear(new VentaRequest(TipoComprobante.NOTA_VENTA, serieNotaVenta, clienteRuc, null,
                List.of(item(jeanB, 1, null)), List.of(efectivo("89.90", null)), null, null, null, null, gamarra.id()));
        assertThat(nota.entregaDireccion()).isEqualTo("Jr. Gamarra 450");
        assertThat(nota.entregaUbigeo()).isEqualTo("150115");
        assertThat(nota.cliente().direccion()).as("la fiscal no cambia").isEqualTo("Av. Prueba 100");

        // Editar o quitar la dirección no cambia lo ya vendido.
        direccionService.actualizar(clienteRuc, gamarra.id(), direccion("Almacén Gamarra", "Jr. Gamarra 999", "150115"),
                gamarra.version());
        direccionService.quitar(clienteRuc, gamarra.id());
        VentaResponse factura = ventaService.convertir(nota.id(), new ConvertirVentaRequest(TipoComprobante.FACTURA, serieFactura, null));
        assertThat(factura.entregaDireccion()).isEqualTo("Jr. Gamarra 450");
        assertThat(direccionService.listar(clienteRuc)).extracting(DireccionResponse::nombre).containsExactly("Tienda Arequipa");
        assertThatThrownBy(() -> ventaService.crear(new VentaRequest(TipoComprobante.NOTA_VENTA, serieNotaVenta, clienteRuc,
                null, List.of(item(jeanB, 1, null)), List.of(efectivo("89.90", null)), null, null, null, null, gamarra.id())))
                .isInstanceOf(BusinessException.class).hasMessageContaining("ya no está vigente");
    }

    @Test
    void reglasDeLasDirecciones() {
        DireccionResponse deEmpresa = direccionService.crear(clienteRuc, direccion("Almacén", "Jr. Uno 1", null));

        assertThatThrownBy(() -> direccionService.crear(clienteRuc, direccion("ALMACÉN", "Jr. Dos 2", null)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("ya tiene una dirección llamada");
        assertThatThrownBy(() -> ventaService.crear(new VentaRequest(TipoComprobante.NOTA_VENTA, serieNotaVenta, clienteDni,
                null, List.of(item(jeanB, 1, null)), List.of(efectivo("89.90", null)), null, null, null, null, deEmpresa.id())))
                .isInstanceOf(BusinessException.class).hasMessageContaining("no es de este cliente");
        assertThatThrownBy(() -> ventaService.crear(new VentaRequest(TipoComprobante.NOTA_VENTA, serieNotaVenta, null,
                null, List.of(item(jeanB, 1, null)), List.of(efectivo("89.90", null)), null, null, null, null, deEmpresa.id())))
                .isInstanceOf(BusinessException.class).hasMessageContaining("identifica al cliente");
    }

    private VentaResponse vender(TipoComprobante tipo, Long serieId, Long clienteId, Long direccionId, String total,
                                 VentaItemRequest... items) {
        return ventaService.crear(new VentaRequest(tipo, serieId, clienteId, null, List.of(items),
                List.of(efectivo(total, null)), null, null, null, null, direccionId));
    }

    private static VentaItemRequest regalo(Long varianteId, int cantidad) {
        return new VentaItemRequest(varianteId, cantidad, null, true);
    }

    private static DireccionRequest direccion(String nombre, String direccion, String ubigeo) {
        return new DireccionRequest(nombre, direccion, ubigeo, null, "Recibe: Carlos", "987654321");
    }
}
