package com.allstore.api.venta.entity;

import com.allstore.api.vendedor.entity.Vendedor;
import com.allstore.api.caja.entity.CajaSesion;
import com.allstore.api.cliente.entity.Cliente;
import com.allstore.api.common.entity.BaseEntity;
import com.allstore.api.empresa.dto.NumeroComprobante;
import com.allstore.api.empresa.entity.Establecimiento;
import com.allstore.api.empresa.entity.Serie;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.empresa.entity.TipoComprobanteConverter;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Documento de venta: nota de venta, boleta, factura, nota de crédito o nota de débito. El
 * usuario que lo emitió es created_by (BaseEntity).
 */
@Getter
@Setter
@Entity
@Table(name = "comprobante")
public class Comprobante extends BaseEntity {

    @Convert(converter = TipoComprobanteConverter.class)
    @Column(name = "tipo_comprobante", nullable = false, length = 2, updatable = false)
    private TipoComprobante tipoComprobante;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "serie_id", updatable = false)
    private Serie serieRef;

    /** Código de la serie (B001), copiado para mostrar y buscar sin unir tablas. */
    @Column(name = "serie", nullable = false, length = 4, updatable = false)
    private String serie;

    @Column(nullable = false, updatable = false)
    private long correlativo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "establecimiento_id", updatable = false)
    private Establecimiento establecimiento;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cliente_id", updatable = false)
    private Cliente cliente;

    @Column(name = "cliente_tipo_documento", nullable = false, length = 1, updatable = false)
    private String clienteTipoDocumento;

    @Column(name = "cliente_numero_documento", nullable = false, length = 15, updatable = false)
    private String clienteNumeroDocumento;

    @Column(name = "cliente_nombre", nullable = false, length = 200, updatable = false)
    private String clienteNombre;

    @Column(name = "cliente_direccion", length = 250, updatable = false)
    private String clienteDireccion;

    /** A dónde se lleva lo vendido: copia de una dirección de entrega del cliente; null = lo recoge. */
    @Column(name = "entrega_direccion", length = 250, updatable = false)
    private String entregaDireccion;

    @Column(name = "entrega_ubigeo", length = 6, updatable = false)
    private String entregaUbigeo;

    @Column(name = "fecha_emision", nullable = false, updatable = false)
    private OffsetDateTime fechaEmision;

    @Column(nullable = false, length = 3)
    private String moneda = "PEN";

    @Column(name = "op_gravadas", nullable = false, precision = 12, scale = 2)
    private BigDecimal opGravadas = BigDecimal.ZERO;

    /** Valor referencial (sin IGV) de las bonificaciones: no suma al total. */
    @Column(name = "op_gratuitas", nullable = false, precision = 12, scale = 2)
    private BigDecimal opGratuitas = BigDecimal.ZERO;

    @Column(name = "op_exoneradas", nullable = false, precision = 12, scale = 2)
    private BigDecimal opExoneradas = BigDecimal.ZERO;

    @Column(name = "op_inafectas", nullable = false, precision = 12, scale = 2)
    private BigDecimal opInafectas = BigDecimal.ZERO;

    @Column(name = "total_descuento", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalDescuento = BigDecimal.ZERO;

    @Column(name = "total_igv", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalIgv = BigDecimal.ZERO;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private EstadoComprobante estado = EstadoComprobante.EMITIDO;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "comprobante_origen_id", updatable = false)
    private Comprobante comprobanteOrigen;

    /** Celular al que se envía por WhatsApp, elegido al emitir (con código de país, solo dígitos). */
    @Column(name = "whatsapp_entrega", length = 20)
    private String whatsappEntrega;

    /** Correo al que se envía, elegido al emitir (si no, el del cliente). */
    @Column(name = "correo_entrega", length = 120)
    private String correoEntrega;

    /** Clave Idempotency-Key de la solicitud que lo emitió (para reconocer los reintentos). */
    @Column(name = "clave_idempotencia", length = 64, updatable = false)
    private String claveIdempotencia;

    /** SHA-256 de lo que pidió esa solicitud. */
    @Column(name = "huella_solicitud", length = 64, updatable = false)
    private String huellaSolicitud;

    /** Clave Idempotency-Key con que se anuló (para reconocer los reintentos) y su huella. */
    @Column(name = "clave_anulacion", length = 64)
    private String claveAnulacion;

    @Column(name = "huella_anulacion", length = 64)
    private String huellaAnulacion;

    /** Comprobante rechazado por SUNAT al que este reemplaza (misma venta, con otro número). */
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reemplaza_id", updatable = false)
    private Comprobante reemplazaA;

    @Column(name = "motivo_anulacion", length = 250)
    private String motivoAnulacion;

    @Column(name = "fecha_anulacion")
    private OffsetDateTime fechaAnulacion;

    @Column(length = 500)
    private String observacion;

    /** Se cobró a precio por mayor (por llegar al mínimo de prendas o porque el cajero lo marcó). */
    @Column(name = "por_mayor", nullable = false, updatable = false)
    private boolean porMayor;

    /** Precio por mayor dado a pedido del cajero aunque no se llegó al mínimo de prendas. */
    @Column(name = "por_mayor_manual", nullable = false, updatable = false)
    private boolean porMayorManual;

    /**
     * Solo notas: código del motivo (Catálogo 09 en la de crédito, Catálogo 10 en la de débito) y
     * su sustento. Se lee con getMotivoNotaCredito / getMotivoNotaDebito.
     */
    @Column(name = "motivo_nota", length = 2, updatable = false)
    private String motivoNota;

    @Column(length = 250, updatable = false)
    private String sustento;

    /** Caja en la que se cobró (venta) o se devolvió el dinero (nota de crédito). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "caja_sesion_id", updatable = false)
    private CajaSesion cajaSesion;

    /** Quien atendió al cliente (gana la comisión); null si no se indicó. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendedor_id")
    private Vendedor vendedor;

    /**
     * Código aleatorio del enlace público con que el cliente descarga su comprobante sin iniciar
     * sesión (UUID: imposible de adivinar o recorrer).
     */
    @Column(name = "codigo_consulta", nullable = false, updatable = false)
    private UUID codigoConsulta = UUID.randomUUID();

    @OneToMany(mappedBy = "comprobante", cascade = CascadeType.ALL)
    @OrderBy("item")
    private List<ComprobanteDetalle> detalles = new ArrayList<>();

    @OneToMany(mappedBy = "comprobante", cascade = CascadeType.ALL)
    @OrderBy("id")
    private List<ComprobantePago> pagos = new ArrayList<>();

    public void agregarDetalle(ComprobanteDetalle detalle) {
        detalle.setComprobante(this);
        detalle.setItem(detalles.size() + 1);
        detalles.add(detalle);
    }

    public void agregarPago(ComprobantePago pago) {
        pago.setComprobante(this);
        pagos.add(pago);
    }

    /** Copia del cliente al momento de emitir. */
    public void asignarCliente(Cliente c) {
        this.cliente = c;
        this.clienteTipoDocumento = c.getTipoDocumento().getCodigoSunat();
        this.clienteNumeroDocumento = c.getNumeroDocumento();
        this.clienteNombre = c.getNombre();
        this.clienteDireccion = c.getDireccion();
    }

    /**
     * Copia el cliente tal como figura en otro comprobante: una nota de crédito debe ir al mismo
     * cliente que el comprobante que modifica, aunque luego se haya editado su ficha.
     */
    public void copiarClienteDe(Comprobante origen) {
        this.cliente = origen.cliente;
        this.clienteTipoDocumento = origen.clienteTipoDocumento;
        this.clienteNumeroDocumento = origen.clienteNumeroDocumento;
        this.clienteNombre = origen.clienteNombre;
        this.clienteDireccion = origen.clienteDireccion;
    }

    /** Dirección de entrega elegida en la venta. */
    public void asignarEntrega(com.allstore.api.cliente.entity.ClienteDireccion d) {
        this.entregaDireccion = d.getDireccion();
        this.entregaUbigeo = d.getUbigeo();
    }

    /** Misma entrega que otro comprobante (la boleta de una nota de venta, la reemisión de un rechazado). */
    public void copiarEntregaDe(Comprobante origen) {
        this.entregaDireccion = origen.entregaDireccion;
        this.entregaUbigeo = origen.entregaUbigeo;
    }

    /** Totales del comprobante = suma de sus líneas, separando la base por tipo de afectación. */
    public void recalcularTotales() {
        opGravadas = BigDecimal.ZERO;
        opExoneradas = BigDecimal.ZERO;
        opInafectas = BigDecimal.ZERO;
        totalDescuento = BigDecimal.ZERO;
        totalIgv = BigDecimal.ZERO;
        total = BigDecimal.ZERO;
        opGratuitas = BigDecimal.ZERO;
        for (ComprobanteDetalle d : detalles) {
            if (d.isGratuito()) {
                // No se cobra: solo su valor referencial, aparte de las operaciones que suman al total.
                opGratuitas = opGratuitas.add(d.getValorVenta());
                continue;
            }
            switch (d.getTipoAfectacionIgv().charAt(0)) {
                case '1' -> opGravadas = opGravadas.add(d.getValorVenta());
                case '2' -> opExoneradas = opExoneradas.add(d.getValorVenta());
                default -> opInafectas = opInafectas.add(d.getValorVenta());
            }
            totalDescuento = totalDescuento.add(d.getDescuento());
            totalIgv = totalIgv.add(d.getIgv());
            total = total.add(d.getTotal());
        }
    }

    public MotivoNotaCredito getMotivoNotaCredito() {
        return tipoComprobante == TipoComprobante.NOTA_CREDITO && motivoNota != null
                ? MotivoNotaCredito.desdeCodigo(motivoNota) : null;
    }

    public void setMotivoNotaCredito(MotivoNotaCredito motivo) {
        this.motivoNota = motivo.getCodigo();
    }

    public MotivoNotaDebito getMotivoNotaDebito() {
        return tipoComprobante == TipoComprobante.NOTA_DEBITO && motivoNota != null
                ? MotivoNotaDebito.desdeCodigo(motivoNota) : null;
    }

    public void setMotivoNotaDebito(MotivoNotaDebito motivo) {
        this.motivoNota = motivo.getCodigo();
    }

    public String getNumeroImpreso() {
        return NumeroComprobante.formatoImpreso(serie, correlativo);
    }

    public BigDecimal getVuelto() {
        return pagos.stream().map(ComprobantePago::getVuelto).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
