package com.allstore.api.venta;

import com.allstore.api.caja.dto.ProductoCajaResponse;
import com.allstore.api.caja.service.CatalogoCajaService;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.inventario.entity.MotivoMovimiento;
import com.allstore.api.inventario.service.InventarioService;
import com.allstore.api.producto.dto.ProductoCreateRequest;
import com.allstore.api.producto.dto.ProductoDetalleResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Búsqueda de la caja: prendas del modelo con su stock en el local y sin cargar todo el catálogo. */
class CatalogoCajaIntegrationTest extends TiendaDePrueba {

    @Autowired private CatalogoCajaService catalogo;

    @Test
    void buscaPorNombreYTraeTallasPreciosYStockDelLocal() {
        List<ProductoCajaResponse> resultado = catalogo.buscar("jean prueba", tienda);

        assertThat(resultado).hasSize(1);
        ProductoCajaResponse jean = resultado.getFirst();
        assertThat(jean.codigo()).isEqualTo("PRUEBA-VTA");
        assertThat(jean.variantes()).extracting(ProductoCajaResponse.Variante::varianteId).containsExactly(jeanA, jeanB);
        assertThat(jean.variantes()).extracting(ProductoCajaResponse.Variante::stock).containsExactly(5, 10);
        assertThat(jean.variantes().getFirst().precio()).isEqualByComparingTo("89.90");
        assertThat(jean.variantes().getFirst().precioCampana()).isNull();
    }

    @Test
    void elStockEsDelLocalPedido() {
        // En el almacén no se registró inventario.
        assertThat(catalogo.buscar("PRUEBA-VTA", almacen).getFirst().variantes())
                .extracting(ProductoCajaResponse.Variante::stock).containsOnly(0);
    }

    @Test
    void encuentraPorCodigoDeBarras() {
        String barras = catalogo.buscar("jean prueba", tienda).getFirst().variantes().get(1).codigoBarras();

        List<ProductoCajaResponse> porBarras = catalogo.buscar(barras, tienda);
        assertThat(porBarras).hasSize(1);
        assertThat(porBarras.getFirst().variantes()).extracting(ProductoCajaResponse.Variante::varianteId)
                .containsExactly(jeanB);
        assertThat(catalogo.buscar("no-existe-xyz", tienda)).isEmpty();
    }

    @Test
    void buscaSinTildesYConLasPalabrasEnCualquierOrden() {
        Long zafiro = modelo("PRUEBA-ZAF", "Zafiro Clásico Niña", jeansTalla());

        for (String texto : List.of("zafiro", "clasico zaf", "NINA zafiro clas", "niña", "zafiro clásico niña", "prueba-zaf")) {
            assertThat(catalogo.buscar(texto, tienda)).as(texto)
                    .extracting(ProductoCajaResponse::productoId).contains(zafiro);
        }
        assertThat(catalogo.buscar("zafiro rasgado", tienda)).isEmpty();
    }

    @Test
    void desdeLaPrimeraLetraYPrimeroLosQueEmpiezanAsi() {
        modelo("PRUEBA-ZA1", "Abrigo Zyx", jeansTalla());
        modelo("PRUEBA-ZA2", "Zyx Recto", jeansTalla());

        assertThat(catalogo.buscar("zyx", tienda)).extracting(ProductoCajaResponse::nombre)
                .containsExactly("Zyx Recto", "Abrigo Zyx");
        assertThat(catalogo.buscar("z", tienda)).extracting(ProductoCajaResponse::nombre).contains("Zyx Recto");
    }

    @Test
    void sinEscribirNadaSugiereLoMasVendidoConStockDelLocal() {
        Long nuevo = modelo("PRUEBA-NUE", "Modelo nuevo", jeansTalla());
        Long sinStock = productoService.crear(new ProductoCreateRequest("PRUEBA-SIN", "Modelo sin stock", null, 1L,
                new BigDecimal("50.00"), null, jeansTalla(), List.of(1L))).id();
        Long jean = catalogo.buscar("PRUEBA-VTA", tienda).getFirst().productoId();

        // Sin ventas: el más nuevo primero. Con ventas: el vendido pasa adelante.
        assertThat(catalogo.buscar("", tienda)).extracting(ProductoCajaResponse::productoId).containsExactly(nuevo, jean);
        vender(TipoComprobante.BOLETA, serieBoleta, null, List.of(item(jeanA, 1, null)), List.of(efectivo("89.90", null)));

        List<ProductoCajaResponse> sugeridos = catalogo.buscar("  ", tienda);
        assertThat(sugeridos).extracting(ProductoCajaResponse::productoId).containsExactly(jean, nuevo).doesNotContain(sinStock);
        assertThat(sugeridos.getFirst().variantes()).extracting(ProductoCajaResponse.Variante::stock).containsExactly(4, 10);
        assertThat(catalogo.buscar("", almacen)).isEmpty();
    }

    private Long modelo(String codigo, String nombre, List<Long> tallas) {
        ProductoDetalleResponse p = productoService.crear(new ProductoCreateRequest(codigo, nombre, null, 1L,
                new BigDecimal("50.00"), null, tallas, List.of(1L)));
        inventarioService.registrar(tienda, MotivoMovimiento.INVENTARIO_INICIAL,
                List.of(new InventarioService.Linea(p.variantes().getFirst().id(), 3)), null);
        return p.id();
    }

    private static List<Long> jeansTalla() {
        return List.of(3L);
    }
}
