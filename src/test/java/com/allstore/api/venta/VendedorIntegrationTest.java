package com.allstore.api.venta;

import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.common.version.EdicionConcurrenteException;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.reporte.dto.ComisionVendedorFila;
import com.allstore.api.reporte.service.ReporteService;
import com.allstore.api.vendedor.dto.VendedorRequest;
import com.allstore.api.vendedor.dto.VendedorResponse;
import com.allstore.api.vendedor.service.VendedorService;
import com.allstore.api.venta.dto.ConvertirVentaRequest;
import com.allstore.api.venta.dto.ItemDevolucionRequest;
import com.allstore.api.venta.dto.NotaCreditoRequest;
import com.allstore.api.venta.dto.VentaItemRequest;
import com.allstore.api.venta.dto.VentaRequest;
import com.allstore.api.venta.dto.VentaResponse;
import com.allstore.api.venta.entity.MetodoPago;
import com.allstore.api.venta.entity.MotivoNotaCredito;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** El vendedor de cada venta, heredado por sus notas y conversiones, y su comisión en el reporte. */
class VendedorIntegrationTest extends TiendaDePrueba {

    @Autowired private VendedorService vendedorService;
    @Autowired private ReporteService reporteService;

    private VendedorResponse rosa;
    private VendedorResponse luis;

    @BeforeEach
    void vendedores() {
        String sufijo = UUID.randomUUID().toString().substring(0, 6);
        rosa = vendedorService.crear(new VendedorRequest("Rosa " + sufijo, "41234567", new BigDecimal("5.00"), true));
        luis = vendedorService.crear(new VendedorRequest("Luis " + sufijo, null, new BigDecimal("3.50"), true));
    }

    @Test
    void laVentaGuardaSuVendedorYLaDevolucionLoHereda() {
        VentaResponse boleta = vender(TipoComprobante.BOLETA, serieBoleta, clienteDni, rosa.id(), "179.80", item(jeanB, 2, null));

        assertThat(boleta.vendedorId()).isEqualTo(rosa.id());
        assertThat(boleta.vendedor()).isEqualTo(rosa.nombre());
        assertThat(boleta.cajero()).as("quien cobró sigue aparte").isNotBlank();

        VentaResponse nota = notaCreditoService.emitir(boleta.id(), new NotaCreditoRequest(serieNcBoleta,
                MotivoNotaCredito.DEVOLUCION_POR_ITEM, "Cambio de talla", MetodoPago.EFECTIVO, null,
                List.of(new ItemDevolucionRequest(jeanB, 1))));
        assertThat(nota.vendedor()).isEqualTo(rosa.nombre());
    }

    @Test
    void alConvertirLaNotaDeVentaLaBoletaConservaElVendedor() {
        VentaResponse nota = vender(TipoComprobante.NOTA_VENTA, serieNotaVenta, null, luis.id(), "89.90", item(jeanA, 1, null));

        VentaResponse boleta = ventaService.convertir(nota.id(), new ConvertirVentaRequest(TipoComprobante.BOLETA, serieBoleta, null));

        assertThat(boleta.vendedor()).isEqualTo(luis.nombre());
    }

    @Test
    void laComisionEsElPorcentajeDeLoVendidoMenosLasDevoluciones() {
        VentaResponse deRosa = vender(TipoComprobante.BOLETA, serieBoleta, clienteDni, rosa.id(), "179.80", item(jeanB, 2, null));
        notaCreditoService.emitir(deRosa.id(), new NotaCreditoRequest(serieNcBoleta, MotivoNotaCredito.DEVOLUCION_POR_ITEM,
                "Cambio de talla", MetodoPago.EFECTIVO, null, List.of(new ItemDevolucionRequest(jeanB, 1))));
        vender(TipoComprobante.NOTA_VENTA, serieNotaVenta, null, luis.id(), "89.90", item(jeanA, 1, null));
        vender(TipoComprobante.NOTA_VENTA, serieNotaVenta, null, null, "89.90", item(jeanA, 1, null));

        LocalDate fecha = LocalDate.now(ZoneId.of("America/Lima"));
        List<ComisionVendedorFila> filas = reporteService.comisiones(reporteService.periodo(fecha, fecha, tienda)).filas();

        assertThat(filas).filteredOn(f -> rosa.id().equals(f.vendedorId())).singleElement().satisfies(f -> {
            assertThat(f.comprobantes()).isEqualTo(1);
            assertThat(f.prendas()).as("2 vendidas menos 1 devuelta").isEqualTo(1);
            assertThat(f.ventas()).isEqualByComparingTo("179.80");
            assertThat(f.devoluciones()).isEqualByComparingTo("89.90");
            assertThat(f.neto()).isEqualByComparingTo("89.90");
            assertThat(f.comision()).as("5 %% de 89.90").isEqualByComparingTo("4.50");
        });
        assertThat(filas).filteredOn(f -> luis.id().equals(f.vendedorId())).singleElement()
                .satisfies(f -> assertThat(f.comision()).as("3.5 %% de 89.90").isEqualByComparingTo("3.15"));
        assertThat(filas).filteredOn(f -> f.vendedorId() == null).singleElement().satisfies(f -> {
            assertThat(f.vendedor()).isEqualTo("Sin vendedor");
            assertThat(f.ventas()).isEqualByComparingTo("89.90");
            assertThat(f.comision()).isEqualByComparingTo("0.00");
        });
        assertThat(filas.getLast().vendedorId()).as("las ventas sin vendedor van al final").isNull();
    }

    @Test
    void unVendedorInactivoNoSePuedeElegirYElNombreNoSeRepite() {
        vendedorService.actualizar(luis.id(), new VendedorRequest(luis.nombre(), null, luis.porcentajeComision(), false), luis.version());

        assertThatThrownBy(() -> vender(TipoComprobante.NOTA_VENTA, serieNotaVenta, null, luis.id(), "89.90", item(jeanA, 1, null)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("inactivo");
        assertThat(vendedorService.listar(true)).extracting(VendedorResponse::id).doesNotContain(luis.id());
        assertThatThrownBy(() -> vendedorService.crear(new VendedorRequest(rosa.nombre().toUpperCase(), null, BigDecimal.ONE, true)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Ya existe");
        assertThatThrownBy(() -> vendedorService.actualizar(luis.id(), new VendedorRequest("Otro nombre", null, BigDecimal.ONE, true),
                luis.version())).isInstanceOf(EdicionConcurrenteException.class);
    }

    private VentaResponse vender(TipoComprobante tipo, Long serieId, Long clienteId, Long vendedorId, String total,
                                 VentaItemRequest... items) {
        return ventaService.crear(new VentaRequest(tipo, serieId, clienteId, null, List.of(items),
                List.of(efectivo(total, null)), null, null, null, vendedorId));
    }
}
