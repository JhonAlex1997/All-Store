package com.allstore.api.venta;

import com.allstore.api.caja.dto.ResumenCaja;
import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.config.JpaAuditingConfig;
import com.allstore.api.contabilidad.dto.AsientoResponse;
import com.allstore.api.contabilidad.service.AsientoService;
import com.allstore.api.empresa.dto.EmpresaRequest;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.empresa.service.EmpresaService;
import com.allstore.api.impresion.FormatoImpresion;
import com.allstore.api.producto.dto.VarianteUpdateRequest;
import com.allstore.api.separacion.dto.AnularSeparacionRequest;
import com.allstore.api.separacion.dto.EntregarSeparacionRequest;
import com.allstore.api.separacion.dto.SeparacionRequest;
import com.allstore.api.separacion.dto.SeparacionResponse;
import com.allstore.api.separacion.entity.Separacion;
import com.allstore.api.separacion.repository.SeparacionRepository;
import com.allstore.api.separacion.service.SeparacionService;
import com.allstore.api.venta.dto.AnularVentaRequest;
import com.allstore.api.venta.dto.PagoRequest;
import com.allstore.api.venta.dto.VentaItemRequest;
import com.allstore.api.venta.dto.VentaResponse;
import com.allstore.api.venta.entity.MetodoPago;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Separaciones: las prendas se apartan, el adelanto entra a la caja que lo recibe, y al entregar el
 * comprobante va por el total con el adelanto aplicado, sin volver a descontar stock ni sumar dos veces
 * el efectivo.
 */
class SeparacionIntegrationTest extends TiendaDePrueba {

    @Autowired private SeparacionService separacionService;
    @Autowired private SeparacionRepository separacionRepository;
    @Autowired private AsientoService asientoService;
    @Autowired private EmpresaService empresaService;

    private final LocalDate hoy = LocalDate.now(JpaAuditingConfig.ZONA_LIMA);

    @Test
    void separarApartaLasPrendasYElAdelantoEntraALaCaja() {
        SeparacionResponse s = separar(clienteDni, pago(MetodoPago.EFECTIVO, "50.00", "100.00"), item(jeanA, 2, null));

        assertThat(s.numero()).matches("SP01-\\d{8}");
        assertThat(s.estado()).isEqualTo(Separacion.Estado.PENDIENTE);
        assertThat(s.vence()).isEqualTo(hoy.plusDays(7));
        assertThat(s.total()).isEqualByComparingTo("179.80");
        assertThat(s.adelanto()).isEqualByComparingTo("50.00");
        assertThat(s.saldo()).isEqualByComparingTo("129.80");
        assertThat(s.pagos()).singleElement().satisfies(p -> assertThat(p.vuelto()).isEqualByComparingTo("50.00"));
        assertThat(stock(jeanA, tienda)).as("las prendas separadas no se pueden vender a otro").isEqualTo(3);

        ResumenCaja caja = cajaService.miCaja().resumen();
        assertThat(caja.adelantosPorMetodo()).containsEntry(MetodoPago.EFECTIVO, new BigDecimal("50.00"));
        assertThat(caja.efectivoEsperado()).as("100 de apertura + 50 de adelanto").isEqualByComparingTo("150.00");
    }

    @Test
    void alEntregarSeCobraElSaldoConElAdelantoAplicadoYLosPreciosSeparados() {
        SeparacionResponse s = separar(clienteDni, pago(MetodoPago.EFECTIVO, "50.00", null), item(jeanA, 2, null));
        separacionService.abonar(s.id(), pago(MetodoPago.YAPE, "30.00", null), UUID.randomUUID().toString());
        productoService.actualizarVariante(jeanA, new VarianteUpdateRequest(new BigDecimal("99.90"), null, true));

        VentaResponse boleta = separacionService.entregar(s.id(), new EntregarSeparacionRequest(TipoComprobante.BOLETA,
                serieBoleta, null, null, null, List.of(pago(MetodoPago.EFECTIVO, "99.80", "100.00")), null, null),
                UUID.randomUUID().toString());

        assertThat(boleta.total()).as("precio con que se separó").isEqualByComparingTo("179.80");
        assertThat(boleta.cliente().id()).isEqualTo(clienteDni);
        assertThat(boleta.pagos()).extracting(VentaResponse.Pago::metodo)
                .containsExactly(MetodoPago.ADELANTO, MetodoPago.EFECTIVO);
        assertThat(boleta.pagos().getFirst().monto()).isEqualByComparingTo("80.00");
        assertThat(stock(jeanA, tienda)).as("no se descuenta dos veces").isEqualTo(3);
        SeparacionResponse entregada = separacionService.obtener(s.id());
        assertThat(entregada.estado()).isEqualTo(Separacion.Estado.ENTREGADA);
        assertThat(entregada.comprobante()).isEqualTo(boleta.numero());

        ResumenCaja caja = cajaService.miCaja().resumen();
        assertThat(caja.efectivoEsperado()).as("100 + 50 de adelanto + 99.80 del saldo; el adelanto aplicado no suma")
                .isEqualByComparingTo("249.80");
        assertThat(caja.adelantosPorMetodo()).containsEntry(MetodoPago.YAPE, new BigDecimal("30.00"));

        assertThatThrownBy(() -> separacionService.entregar(s.id(), new EntregarSeparacionRequest(TipoComprobante.BOLETA,
                serieBoleta, null, null, null, List.of(pago(MetodoPago.EFECTIVO, "99.80", null)), null, null),
                UUID.randomUUID().toString())).isInstanceOf(BusinessException.class).hasMessageContaining("ya se entregó");
        assertThatThrownBy(() -> anulacionService.anular(boleta.id(), new AnularVentaRequest("prueba")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("nota de crédito");
    }

    @Test
    void siYaPagoTodoSeEntregaSinPagosNuevos() {
        SeparacionResponse s = separar(clienteDni, pago(MetodoPago.TRANSFERENCIA, "89.90", null), item(jeanB, 1, null));

        VentaResponse nota = separacionService.entregar(s.id(), new EntregarSeparacionRequest(TipoComprobante.NOTA_VENTA,
                serieNotaVenta, null, null, null, List.of(), null, null), UUID.randomUUID().toString());

        assertThat(nota.pagos()).singleElement().satisfies(p -> {
            assertThat(p.metodo()).isEqualTo(MetodoPago.ADELANTO);
            assertThat(p.monto()).isEqualByComparingTo("89.90");
        });
    }

    @Test
    void anularDevuelveLasPrendasYElAdelantoSiSeIndica() {
        SeparacionResponse s = separar(clienteDni, pago(MetodoPago.EFECTIVO, "40.00", null), item(jeanA, 2, null));

        SeparacionResponse anulada = separacionService.anular(s.id(),
                new AnularSeparacionRequest("El cliente desistió", MetodoPago.EFECTIVO, null), s.version());

        assertThat(anulada.estado()).isEqualTo(Separacion.Estado.ANULADA);
        assertThat(anulada.adelanto()).isEqualByComparingTo("0.00");
        assertThat(stock(jeanA, tienda)).isEqualTo(5);
        assertThat(cajaService.miCaja().resumen().efectivoEsperado()).as("el adelanto entró y salió")
                .isEqualByComparingTo("100.00");
        assertThatThrownBy(() -> separacionService.abonar(s.id(), pago(MetodoPago.EFECTIVO, "10.00", null), null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("anulada");
    }

    @Test
    void anularSinDevolverDejaElAdelantoEnLaCaja() {
        SeparacionResponse s = separar(clienteDni, pago(MetodoPago.EFECTIVO, "40.00", null), item(jeanA, 1, null));

        separacionService.anular(s.id(), new AnularSeparacionRequest("No recogió", null, null), s.version());

        assertThat(stock(jeanA, tienda)).isEqualTo(5);
        assertThat(cajaService.miCaja().resumen().efectivoEsperado()).isEqualByComparingTo("140.00");
    }

    @Test
    void reglas() {
        assertThatThrownBy(() -> separar(null, pago(MetodoPago.EFECTIVO, "10.00", null), item(jeanA, 1, null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> separar(clienteService.obtenerGenericoEntidad().getId(), pago(MetodoPago.EFECTIVO, "10.00", null),
                item(jeanA, 1, null))).isInstanceOf(BusinessException.class).hasMessageContaining("DNI o RUC");
        assertThatThrownBy(() -> separar(clienteDni, pago(MetodoPago.EFECTIVO, "100.00", null), item(jeanA, 1, null)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("no puede superar");
        assertThatThrownBy(() -> separar(clienteDni, pago(MetodoPago.ADELANTO, "10.00", null), item(jeanA, 1, null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> separar(clienteDni, pago(MetodoPago.EFECTIVO, "10.00", null), item(jeanA, 6, null)))
                .as("no se separa más de lo que hay").isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> ventaService.crear(new com.allstore.api.venta.dto.VentaRequest(TipoComprobante.NOTA_VENTA,
                serieNotaVenta, null, null, List.of(item(jeanA, 1, null)), List.of(pago(MetodoPago.ADELANTO, "89.90", null)),
                null, null, null, null))).as("ADELANTO no lo elige la caja").isInstanceOf(BusinessException.class);
    }

    @Test
    void vencidaAvisaYSePuedeExtender() {
        SeparacionResponse s = separar(clienteDni, pago(MetodoPago.EFECTIVO, "10.00", null), item(jeanB, 1, null));
        Separacion entidad = separacionRepository.findById(s.id()).orElseThrow();
        entidad.setVence(hoy.minusDays(3));
        separacionRepository.flush();

        SeparacionResponse vencida = separacionService.obtener(s.id());
        assertThat(vencida.vencida()).isTrue();
        assertThat(separacionService.alertas()).isNotEmpty();
        assertThat(separacionService.listar(tienda, null, "VENCIDA", null, org.springframework.data.domain.PageRequest.of(0, 50))
                .content()).extracting(SeparacionResponse::id).contains(s.id());

        SeparacionResponse extendida = separacionService.extender(s.id(), vencida.version());
        assertThat(extendida.vence()).isEqualTo(hoy.plusDays(7));
        assertThat(extendida.vencida()).isFalse();
    }

    @Test
    void contabilidadReciboYKardex() {
        empresaService.guardar(new EmpresaRequest("20000000001", "EMPRESA PRUEBA SAC", null, "Jr. Prueba 1", "150115",
                null, null, null, null, null));
        SeparacionResponse s = separar(clienteDni, pago(MetodoPago.EFECTIVO, "50.00", null), item(jeanA, 1, null));
        VentaResponse boleta = separacionService.entregar(s.id(), new EntregarSeparacionRequest(TipoComprobante.BOLETA,
                serieBoleta, null, null, null, List.of(pago(MetodoPago.YAPE, "39.90", null)), null, null),
                UUID.randomUUID().toString());

        List<AsientoResponse> asientos = asientoService.libroDiario(YearMonth.from(hoy)).asientos();
        assertThat(asientos).filteredOn(a -> a.documento().equals("Separación " + s.numero())).singleElement()
                .satisfies(a -> assertThat(a.lineas()).extracting(AsientoResponse.Linea::cuenta).containsExactly("1011", "122"));
        assertThat(asientos).filteredOn(a -> a.documento().endsWith(boleta.numero())).singleElement()
                .satisfies(a -> {
                    assertThat(a.lineas()).extracting(AsientoResponse.Linea::cuenta).contains("122", "1041");
                    assertThat(a.debe()).isEqualByComparingTo(a.haber());
                });

        byte[] recibo = separacionService.recibo(s.id(), FormatoImpresion.TICKET).contenido();
        assertThat(recibo).startsWith("%PDF".getBytes());
    }

    private SeparacionResponse separar(Long clienteId, PagoRequest adelanto, VentaItemRequest... items) {
        return separacionService.crear(new SeparacionRequest(clienteId, null, null, List.of(items), null, adelanto),
                UUID.randomUUID().toString());
    }

    private static PagoRequest pago(MetodoPago metodo, String monto, String recibido) {
        return new PagoRequest(metodo, new BigDecimal(monto), recibido == null ? null : new BigDecimal(recibido), null);
    }
}
