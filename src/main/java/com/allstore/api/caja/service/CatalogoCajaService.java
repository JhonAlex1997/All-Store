package com.allstore.api.caja.service;

import com.allstore.api.caja.dto.ProductoCajaResponse;
import com.allstore.api.config.JpaAuditingConfig;
import com.allstore.api.inventario.repository.StockRepository;
import com.allstore.api.producto.entity.ProductoVariante;
import com.allstore.api.producto.repository.ProductoVarianteRepository;
import com.allstore.api.promocion.service.CampanaService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Búsqueda de prendas para la caja: una sola consulta con tallas, colores, stock del local y campañas. */
@Service
@RequiredArgsConstructor
public class CatalogoCajaService {

    /** Suficiente para un par de modelos con todas sus tallas y colores sin cargar el catálogo entero. */
    static final int MAXIMO_PRENDAS = 150;
    /** Modelos que se traen en una búsqueda. */
    static final int MAXIMO_MODELOS = 40;
    /** Modelos que se muestran antes de escribir nada. */
    static final int MODELOS_SUGERIDOS = 20;
    private static final int DIAS_MAS_VENDIDOS = 30;

    private final ProductoVarianteRepository varianteRepository;
    private final StockRepository stockRepository;
    private final CampanaService campanaService;

    @Transactional(readOnly = true)
    public List<ProductoCajaResponse> buscar(String busqueda, Long establecimientoId) {
        String texto = busqueda == null ? "" : busqueda.trim();
        return armar(texto.isEmpty() ? sugeridas(establecimientoId) : coincidencias(texto), establecimientoId);
    }

    /** Sin tildes, en cualquier orden: "clasico mom" encuentra "Jean Mom Fit Clásico". */
    private List<ProductoVariante> coincidencias(String texto) {
        String sinTildes = Normalizer.normalize(texto.toUpperCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        // Máximo tres palabras; las que sobran se quedan juntas en la tercera.
        String[] palabras = sinTildes.split("\\s+", 3);
        String patron = "%" + texto.toUpperCase(Locale.ROOT) + "%";
        List<Long> modelos = varianteRepository.modelosQueCoinciden(
                "%" + palabras[0] + "%",
                palabras.length > 1 ? "%" + palabras[1] + "%" : "%",
                palabras.length > 2 ? "%" + palabras[2] + "%" : "%",
                sinTildes + "%", patron, PageRequest.of(0, MAXIMO_MODELOS));
        // Primero los modelos que coinciden, completos; después las prendas sueltas halladas por su código.
        List<ProductoVariante> variantes = new ArrayList<>(completos(modelos));
        varianteRepository.porCodigo(patron, texto, PageRequest.of(0, MAXIMO_PRENDAS)).stream()
                .filter(v -> !modelos.contains(v.getProducto().getId()))
                .forEach(variantes::add);
        if (variantes.size() <= MAXIMO_PRENDAS) {
            return variantes;
        }
        // El tope pudo cortar el último modelo a la mitad: mejor no mostrarlo que mostrarlo sin algunas tallas.
        Long cortado = variantes.get(MAXIMO_PRENDAS).getProducto().getId();
        List<ProductoVariante> caben = variantes.subList(0, MAXIMO_PRENDAS);
        List<ProductoVariante> enteros = caben.stream().filter(v -> !v.getProducto().getId().equals(cortado)).toList();
        return enteros.isEmpty() ? caben : enteros;
    }

    /** Antes de escribir: lo más vendido del último mes en el local y, si falta, los modelos más nuevos con stock. */
    private List<ProductoVariante> sugeridas(Long establecimientoId) {
        PageRequest tope = PageRequest.of(0, MODELOS_SUGERIDOS);
        Set<Long> modelos = new LinkedHashSet<>(varianteRepository.modelosMasVendidos(establecimientoId,
                OffsetDateTime.now(JpaAuditingConfig.ZONA_LIMA).minusDays(DIAS_MAS_VENDIDOS), tope));
        if (modelos.size() < MODELOS_SUGERIDOS) {
            modelos.addAll(varianteRepository.modelosConStock(establecimientoId, tope));
        }
        List<Long> orden = modelos.stream().limit(MODELOS_SUGERIDOS).toList();
        return completos(orden);
    }

    /** Todas las prendas de esos modelos, en el orden de los modelos. */
    private List<ProductoVariante> completos(List<Long> modelos) {
        if (modelos.isEmpty()) {
            return List.of();
        }
        return varianteRepository.deModelos(modelos).stream()
                .sorted(Comparator.comparingInt(v -> modelos.indexOf(v.getProducto().getId())))
                .toList();
    }

    private List<ProductoCajaResponse> armar(List<ProductoVariante> variantes, Long establecimientoId) {
        if (variantes.isEmpty()) {
            return List.of();
        }
        Map<Long, Integer> stock = new HashMap<>();
        stockRepository.cantidades(variantes.stream().map(ProductoVariante::getId).toList(), establecimientoId)
                .forEach(fila -> stock.put((Long) fila[0], ((Number) fila[1]).intValue()));
        Map<Long, CampanaService.Oferta> ofertas = campanaService.mejoresOfertas(variantes, establecimientoId,
                LocalDate.now(JpaAuditingConfig.ZONA_LIMA));

        Map<Long, List<ProductoCajaResponse.Variante>> porModelo = new LinkedHashMap<>();
        Map<Long, ProductoVariante> primera = new HashMap<>();
        for (ProductoVariante v : variantes) {
            Long productoId = v.getProducto().getId();
            primera.putIfAbsent(productoId, v);
            CampanaService.Oferta oferta = ofertas.get(v.getId());
            porModelo.computeIfAbsent(productoId, id -> new ArrayList<>()).add(new ProductoCajaResponse.Variante(
                    v.getId(), v.getSku(), v.getCodigoBarras(), v.getTalla().getCodigo(), v.getColor().getNombre(),
                    v.getPrecioEfectivo(), v.getPrecioPorMayorEfectivo(),
                    oferta != null ? oferta.precio() : null, oferta != null ? oferta.campana().getNombre() : null,
                    stock.getOrDefault(v.getId(), 0)));
        }
        return porModelo.entrySet().stream().map(e -> {
            var producto = primera.get(e.getKey()).getProducto();
            return new ProductoCajaResponse(producto.getId(), producto.getCodigo(), producto.getNombre(),
                    StringUtils.hasText(producto.getCategoria().getNombre()) ? producto.getCategoria().getNombre() : null,
                    e.getValue());
        }).toList();
    }
}
