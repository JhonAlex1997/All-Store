package com.allstore.api.venta.entity;

import com.allstore.api.producto.entity.ProductoVariante;
import jakarta.persistence.Column;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Una prenda con el precio calculado igual que en la caja (por mayor, campaña, descuento) y que se
 * respeta después: la línea de una proforma o de una separación. Al cobrarla se copia tal cual a la venta.
 */
@Getter
@Setter
@MappedSuperclass
public abstract class LineaCotizada {

    @Column(nullable = false)
    private int item;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "variante_id")
    private ProductoVariante variante;

    @Column(nullable = false, length = 60)
    private String sku;

    @Column(nullable = false, length = 250)
    private String descripcion;

    @Column(name = "unidad_medida", nullable = false, length = 3)
    private String unidadMedida;

    @Column(name = "tipo_afectacion_igv", nullable = false, length = 2)
    private String tipoAfectacionIgv;

    @Column(nullable = false)
    private int cantidad;

    @Column(name = "precio_unitario", nullable = false, precision = 12, scale = 2)
    private BigDecimal precioUnitario;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal descuento;

    @Column(name = "descuento_campana", nullable = false, precision = 12, scale = 2)
    private BigDecimal descuentoCampana = BigDecimal.ZERO;

    @Column(name = "campana_id")
    private Long campanaId;

    @Column(name = "valor_venta", nullable = false, precision = 12, scale = 2)
    private BigDecimal valorVenta;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal igv;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;

    /** Bonificación: va a valor referencial y no se cobra. */
    public boolean isGratuito() {
        return com.allstore.api.venta.service.CalculoIgv.esGratuita(tipoAfectacionIgv);
    }

    /** Toma la línea tal como la calculó la caja. */
    public void copiarDe(ComprobanteDetalle d) {
        variante = d.getVariante();
        sku = d.getSku();
        descripcion = d.getDescripcion();
        unidadMedida = d.getUnidadMedida();
        tipoAfectacionIgv = d.getTipoAfectacionIgv();
        cantidad = d.getCantidad();
        precioUnitario = d.getPrecioUnitario();
        descuento = d.getDescuento();
        descuentoCampana = d.getDescuentoCampana();
        campanaId = d.getCampanaId();
        valorVenta = d.getValorVenta();
        igv = d.getIgv();
        total = d.getTotal();
    }

    /** La línea para la venta que la cobra: los mismos precios. */
    public ComprobanteDetalle aDetalleDeVenta() {
        ComprobanteDetalle d = new ComprobanteDetalle();
        d.setVariante(variante);
        d.setSku(sku);
        d.setDescripcion(descripcion);
        d.setUnidadMedida(unidadMedida);
        d.setTipoAfectacionIgv(tipoAfectacionIgv);
        d.setCantidad(cantidad);
        d.setPrecioUnitario(precioUnitario);
        d.setDescuento(descuento);
        d.setDescuentoCampana(descuentoCampana);
        d.setCampanaId(campanaId);
        d.setValorVenta(valorVenta);
        d.setIgv(igv);
        d.setTotal(total);
        return d;
    }
}
