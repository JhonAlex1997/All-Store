package com.allstore.api.producto.repository;

import com.allstore.api.producto.entity.ProductoVariante;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ProductoVarianteRepository extends JpaRepository<ProductoVariante, Long> {

    @Query("""
            select v from ProductoVariante v
            join fetch v.producto join fetch v.talla join fetch v.color
            where v.id in :ids
            """)
    List<ProductoVariante> findAllConDetalle(@Param("ids") Collection<Long> ids);

    /**
     * Catálogo de la caja: prendas activas cuyo modelo (nombre o código), SKU o código de barras coincide,
     * ordenadas por modelo (primero los que empiezan con lo escrito), talla y color.
     * <p>
     * El nombre se compara sin tildes y debe tener las tres palabras en cualquier orden ({@code %} = sin palabra).
     * <p>
     * Cada criterio va en su propia rama del UNION ALL (el IN ya ignora repetidos) para que la base use los índices trigram (V28 y V36);
     * con un solo OR que mezcla producto y prenda recorría todo el catálogo en cada búsqueda.
     */
    @Query("""
            select v from ProductoVariante v
            join fetch v.producto p join fetch p.categoria join fetch v.talla t join fetch v.color c
            where v.activo = true and p.activo = true
              and v.id in (
                  select v1.id from ProductoVariante v1 where v1.producto.id in (
                      select p1.id from Producto p1
                      where function('translate' as String, upper(p1.nombre), 'ÁÉÍÓÚÜÑáéíóúüñ', 'AEIOUUNAEIOUUN') like :palabra1
                        and function('translate' as String, upper(p1.nombre), 'ÁÉÍÓÚÜÑáéíóúüñ', 'AEIOUUNAEIOUUN') like :palabra2
                        and function('translate' as String, upper(p1.nombre), 'ÁÉÍÓÚÜÑáéíóúüñ', 'AEIOUUNAEIOUUN') like :palabra3)
                  union all
                  select v4.id from ProductoVariante v4 where v4.producto.id in (
                      select p4.id from Producto p4 where upper(p4.codigo) like :patron)
                  union all
                  select v2.id from ProductoVariante v2 where upper(v2.sku) like :patron
                  union all
                  select v3.id from ProductoVariante v3 where v3.codigoBarras = :exacto)
            order by case when function('translate' as String, upper(p.nombre), 'ÁÉÍÓÚÜÑáéíóúüñ', 'AEIOUUNAEIOUUN') like :inicio then 0 else 1 end,
                     p.nombre, p.id, t.orden, t.codigo, c.nombre
            """)
    List<ProductoVariante> buscarParaVenta(@Param("palabra1") String palabra1, @Param("palabra2") String palabra2,
                                           @Param("palabra3") String palabra3, @Param("inicio") String inicio,
                                           @Param("patron") String patron, @Param("exacto") String exacto,
                                           org.springframework.data.domain.Pageable pagina);

    /** Todas las prendas activas de esos modelos, para mostrarlas en la caja. */
    @Query("""
            select v from ProductoVariante v
            join fetch v.producto p join fetch p.categoria join fetch v.talla t join fetch v.color c
            where v.activo = true and p.id in :productos
            order by t.orden, t.codigo, c.nombre
            """)
    List<ProductoVariante> deModelos(@Param("productos") Collection<Long> productos);

    /** Modelos con stock en el local, del más al menos vendido ahí desde esa fecha. */
    @Query("""
            select p.id from ComprobanteDetalle d join d.comprobante c join d.variante v join v.producto p
            where c.establecimiento.id = :establecimientoId and c.fechaEmision >= :desde
              and c.estado = com.allstore.api.venta.entity.EstadoComprobante.EMITIDO
              and c.tipoComprobante in (com.allstore.api.empresa.entity.TipoComprobante.BOLETA,
                                        com.allstore.api.empresa.entity.TipoComprobante.FACTURA,
                                        com.allstore.api.empresa.entity.TipoComprobante.NOTA_VENTA)
              and p.activo = true
              and exists (select s.id from Stock s where s.variante.producto.id = p.id and s.variante.activo = true
                          and s.establecimiento.id = :establecimientoId and s.cantidad > 0)
            group by p.id
            order by sum(d.cantidad) desc, p.id desc
            """)
    List<Long> modelosMasVendidos(@Param("establecimientoId") Long establecimientoId,
                                  @Param("desde") java.time.OffsetDateTime desde,
                                  org.springframework.data.domain.Pageable pagina);

    /** Modelos con stock en el local, del más nuevo al más antiguo. */
    @Query("""
            select p.id from Producto p
            where p.activo = true
              and exists (select s.id from Stock s where s.variante.producto.id = p.id and s.variante.activo = true
                          and s.establecimiento.id = :establecimientoId and s.cantidad > 0)
            order by p.id desc
            """)
    List<Long> modelosConStock(@Param("establecimientoId") Long establecimientoId,
                               org.springframework.data.domain.Pageable pagina);

    /** Búsqueda para el punto de venta: acepta el código de barras escaneado o el SKU. */
    @Query("""
            select v from ProductoVariante v
            join fetch v.producto join fetch v.talla join fetch v.color
            where v.codigoBarras = :codigo or upper(v.sku) = upper(:codigo)
            """)
    Optional<ProductoVariante> findByCodigoBarrasOrSku(@Param("codigo") String codigo);
}
