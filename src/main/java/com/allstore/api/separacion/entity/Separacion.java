package com.allstore.api.separacion.entity;

import com.allstore.api.cliente.entity.Cliente;
import com.allstore.api.common.entity.EntidadVersionada;
import com.allstore.api.empresa.entity.Establecimiento;
import com.allstore.api.vendedor.entity.Vendedor;
import com.allstore.api.venta.entity.Comprobante;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Generated;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Prendas que un cliente apartó con un adelanto para recogerlas hasta {@link #vence}. Las prendas ya
 * salieron del stock disponible; al entregar se emite el comprobante por el total y el adelanto se
 * descuenta de lo que falta pagar.
 */
@Getter
@Setter
@Entity
@Table(name = "separacion")
public class Separacion extends EntidadVersionada {

    /** Días para recoger desde que se separa (o desde que se extiende el plazo). */
    public static final int DIAS_PLAZO = 7;

    public enum Estado { PENDIENTE, ENTREGADA, ANULADA }

    @Generated
    @Column(nullable = false, unique = true, insertable = false, updatable = false)
    private Long numero;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "establecimiento_id")
    private Establecimiento establecimiento;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cliente_id")
    private Cliente cliente;

    @Column(name = "cliente_tipo_documento", nullable = false, length = 1)
    private String clienteTipoDocumento;

    @Column(name = "cliente_numero_documento", length = 15)
    private String clienteNumeroDocumento;

    @Column(name = "cliente_nombre", nullable = false, length = 200)
    private String clienteNombre;

    @Column(name = "cliente_direccion", length = 250)
    private String clienteDireccion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendedor_id")
    private Vendedor vendedor;

    @Column(name = "fecha_emision", nullable = false)
    private OffsetDateTime fechaEmision;

    /** Último día (inclusive) para recoger. */
    @Column(nullable = false)
    private LocalDate vence;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Estado estado = Estado.PENDIENTE;

    @Column(name = "por_mayor", nullable = false)
    private boolean porMayor;

    @Column(name = "por_mayor_manual", nullable = false)
    private boolean porMayorManual;

    @Column(name = "op_gravadas", nullable = false, precision = 12, scale = 2)
    private BigDecimal opGravadas = BigDecimal.ZERO;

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

    /** Lo abonado menos lo devuelto. */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal adelanto = BigDecimal.ZERO;

    @Column(length = 500)
    private String observacion;

    /** El comprobante emitido al entregar. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "comprobante_id")
    private Comprobante comprobante;

    @Column(name = "motivo_anulacion", length = 250)
    private String motivoAnulacion;

    @Column(name = "clave_idempotencia", length = 64, unique = true)
    private String claveIdempotencia;

    @OneToMany(mappedBy = "separacion", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("item")
    private List<SeparacionDetalle> detalles = new ArrayList<>();

    @OneToMany(mappedBy = "separacion", cascade = CascadeType.ALL)
    @OrderBy("id")
    private List<SeparacionPago> pagos = new ArrayList<>();

    /** "SP01-00000012". */
    public String getNumeroImpreso() {
        return numero == null ? "SP01-(nueva)" : "SP01-%08d".formatted(numero);
    }

    public BigDecimal getSaldo() {
        return total.subtract(adelanto);
    }

    public boolean estaVencida(LocalDate hoy) {
        return estado == Estado.PENDIENTE && hoy.isAfter(vence);
    }

    public void asignarCliente(Cliente c) {
        this.cliente = c;
        this.clienteTipoDocumento = c.getTipoDocumento().getCodigoSunat();
        this.clienteNumeroDocumento = c.getNumeroDocumento();
        this.clienteNombre = c.getNombre();
        this.clienteDireccion = c.getDireccion();
    }

    /** Líneas y totales del cálculo de la caja. */
    public void tomarLineas(Comprobante calculo) {
        detalles.clear();
        calculo.getDetalles().forEach(d -> {
            SeparacionDetalle linea = new SeparacionDetalle();
            linea.copiarDe(d);
            linea.setSeparacion(this);
            linea.setItem(detalles.size() + 1);
            detalles.add(linea);
        });
        porMayor = calculo.isPorMayor();
        porMayorManual = calculo.isPorMayorManual();
        opGravadas = calculo.getOpGravadas();
        opExoneradas = calculo.getOpExoneradas();
        opInafectas = calculo.getOpInafectas();
        totalDescuento = calculo.getTotalDescuento();
        totalIgv = calculo.getTotalIgv();
        total = calculo.getTotal();
    }

    public void agregarPago(SeparacionPago pago) {
        pago.setSeparacion(this);
        pagos.add(pago);
        adelanto = pago.getTipo() == SeparacionPago.Tipo.ABONO ? adelanto.add(pago.getMonto()) : adelanto.subtract(pago.getMonto());
    }
}
