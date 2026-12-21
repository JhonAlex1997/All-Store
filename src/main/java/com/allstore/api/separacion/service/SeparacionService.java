package com.allstore.api.separacion.service;

import com.allstore.api.alerta.dto.Alerta;
import com.allstore.api.alerta.service.FuenteAlertas;
import com.allstore.api.caja.entity.CajaSesion;
import com.allstore.api.caja.service.CajaService;
import com.allstore.api.cliente.entity.Cliente;
import com.allstore.api.cliente.entity.TipoDocumentoIdentidad;
import com.allstore.api.cliente.service.ClienteService;
import com.allstore.api.common.dto.PageResponse;
import com.allstore.api.common.exception.AccesoDenegadoException;
import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.common.exception.ResourceNotFoundException;
import com.allstore.api.common.version.Versiones;
import com.allstore.api.config.JpaAuditingConfig;
import com.allstore.api.impresion.FormatoImpresion;
import com.allstore.api.impresion.ImpresionService;
import com.allstore.api.inventario.entity.MotivoMovimiento;
import com.allstore.api.inventario.entity.MovimientoInventario;
import com.allstore.api.inventario.service.InventarioService;
import com.allstore.api.producto.entity.ProductoVariante;
import com.allstore.api.promocion.entity.Campana;
import com.allstore.api.promocion.repository.CampanaRepository;
import com.allstore.api.seguridad.service.UsuarioEnSesion;
import com.allstore.api.separacion.dto.AnularSeparacionRequest;
import com.allstore.api.separacion.dto.EntregarSeparacionRequest;
import com.allstore.api.separacion.dto.SeparacionRequest;
import com.allstore.api.separacion.dto.SeparacionResponse;
import com.allstore.api.separacion.entity.Separacion;
import com.allstore.api.separacion.entity.SeparacionDetalle;
import com.allstore.api.separacion.entity.SeparacionPago;
import com.allstore.api.separacion.repository.SeparacionPagoRepository;
import com.allstore.api.separacion.repository.SeparacionRepository;
import com.allstore.api.vendedor.service.VendedorService;
import com.allstore.api.venta.dto.PagoRequest;
import com.allstore.api.venta.dto.VentaItemRequest;
import com.allstore.api.venta.dto.VentaRequest;
import com.allstore.api.venta.dto.VentaResponse;
import com.allstore.api.venta.entity.Comprobante;
import com.allstore.api.venta.entity.MetodoPago;
import com.allstore.api.venta.repository.ComprobanteRepository;
import com.allstore.api.venta.service.VentaService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Separaciones con adelanto: las prendas se apartan (salen del stock disponible), el adelanto entra a la
 * caja que lo recibe con un recibo interno, y al entregar se emite el comprobante por el total con el
 * adelanto aplicado. Plazo de {@value Separacion#DIAS_PLAZO} días para recoger, que se puede extender.
 */
@Service
@RequiredArgsConstructor
public class SeparacionService implements FuenteAlertas {

    public static final String REFERENCIA_SEPARACION = "SEPARACION";

    private final SeparacionRepository separacionRepository;
    private final SeparacionPagoRepository pagoRepository;
    private final VentaService ventaService;
    private final ClienteService clienteService;
    private final VendedorService vendedorService;
    private final InventarioService inventarioService;
    private final CajaService cajaService;
    private final ComprobanteRepository comprobanteRepository;
    private final CampanaRepository campanaRepository;
    private final ImpresionService impresionService;
    private final UsuarioEnSesion usuarioEnSesion;

    // ---------- Separar ----------

    /**
     * Separa las prendas en el local donde el cajero tiene la caja abierta: calcula precios como una venta,
     * aparta el stock y registra el primer abono en esa caja.
     *
     * @param clave Idempotency-Key: un reintento con la misma clave devuelve la misma separación
     */
    @Transactional
    public SeparacionResponse crear(SeparacionRequest request, String clave) {
        if (StringUtils.hasText(clave)) {
            Optional<Separacion> previa = separacionRepository.findByClaveIdempotencia(clave);
            if (previa.isPresent()) {
                return respuesta(previa.get());
            }
        }
        Long local = cajaService.establecimientoDeMiCaja().orElseThrow(() ->
                new BusinessException("Abre tu caja para separar: el adelanto entra a tu caja y las prendas salen de tu local"));
        CajaSesion caja = cajaService.bloquearCajaPara(local);
        if (request.clienteId() == null) {
            throw new BusinessException("Indica el cliente que separa (con su DNI o RUC)");
        }
        Cliente cliente = clienteService.obtenerEntidad(request.clienteId());
        if (cliente.isGenerico()) {
            throw new BusinessException("Identifica al cliente con su DNI o RUC: es quien vuelve a recoger");
        }
        if (!cliente.isActivo()) {
            throw new BusinessException("El cliente " + cliente.getNombre() + " está inactivo");
        }
        Comprobante calculo = ventaService.cotizar(request.items(), request.porMayor(), local);

        Separacion separacion = new Separacion();
        separacion.setEstablecimiento(caja.getEstablecimiento());
        separacion.asignarCliente(cliente);
        if (request.vendedorId() != null) {
            separacion.setVendedor(vendedorService.paraVenta(request.vendedorId()));
        }
        separacion.setObservacion(StringUtils.hasText(request.observacion()) ? request.observacion().trim() : null);
        OffsetDateTime ahora = OffsetDateTime.now(JpaAuditingConfig.ZONA_LIMA);
        separacion.setFechaEmision(ahora);
        separacion.setVence(ahora.toLocalDate().plusDays(Separacion.DIAS_PLAZO));
        separacion.setClaveIdempotencia(StringUtils.hasText(clave) ? clave : null);
        separacion.tomarLineas(calculo);
        separacion.agregarPago(abono(request.adelanto(), caja, separacion.getSaldo(), null));
        separacionRepository.saveAndFlush(separacion);

        List<MovimientoInventario> movimientos = inventarioService.registrar(local, MotivoMovimiento.SEPARACION,
                separacion.getDetalles().stream().map(d -> new InventarioService.Linea(d.getVariante().getId(), d.getCantidad())).toList(),
                null);
        String documento = "Separación " + separacion.getNumeroImpreso();
        movimientos.forEach(m -> m.referenciar(REFERENCIA_SEPARACION, separacion.getId(), documento));
        return respuesta(separacion);
    }

    /** Otro abono al adelanto, en la caja abierta del local de la separación. */
    @Transactional
    public SeparacionResponse abonar(Long id, PagoRequest request, String clave) {
        if (StringUtils.hasText(clave) && pagoRepository.findByClaveIdempotencia(clave).isPresent()) {
            return obtener(id);
        }
        Separacion separacion = bloquear(id);
        exigirPendiente(separacion);
        CajaSesion caja = cajaService.bloquearCajaPara(separacion.getEstablecimiento().getId());
        separacion.agregarPago(abono(request, caja, separacion.getSaldo(), clave));
        separacionRepository.flush();
        return respuesta(separacion);
    }

    /** Más días para recoger: {@value Separacion#DIAS_PLAZO} desde hoy o desde el vencimiento, lo que sea más tarde. */
    @Transactional
    public SeparacionResponse extender(Long id, Long version) {
        Separacion separacion = obtenerEntidad(id);
        exigirPendiente(separacion);
        Versiones.verificar(version, separacion, "esta separación");
        LocalDate hoy = LocalDate.now(JpaAuditingConfig.ZONA_LIMA);
        LocalDate desde = separacion.getVence().isAfter(hoy) ? separacion.getVence() : hoy;
        separacion.setVence(desde.plusDays(Separacion.DIAS_PLAZO));
        separacionRepository.flush();
        return respuesta(separacion);
    }

    /**
     * Anula: las prendas vuelven al stock. Si se indica un método, el adelanto se devuelve desde la caja
     * abierta del local; si no, el cliente no lo recupera (según lo acordado al separar).
     */
    @Transactional
    public SeparacionResponse anular(Long id, AnularSeparacionRequest request, Long version) {
        Separacion separacion = bloquear(id);
        exigirPendiente(separacion);
        Versiones.verificar(version, separacion, "esta separación");
        if (request.metodoDevolucion() != null && separacion.getAdelanto().signum() > 0) {
            if (!request.metodoDevolucion().esDinero()) {
                throw new BusinessException("Indica cómo se devuelve el adelanto: efectivo, tarjeta, Yape, Plin o transferencia");
            }
            CajaSesion caja = cajaService.bloquearCajaPara(separacion.getEstablecimiento().getId());
            SeparacionPago devolucion = new SeparacionPago();
            devolucion.setTipo(SeparacionPago.Tipo.DEVOLUCION);
            devolucion.setCajaSesion(caja);
            devolucion.setMetodo(request.metodoDevolucion());
            devolucion.setMonto(separacion.getAdelanto());
            devolucion.setReferencia(StringUtils.hasText(request.referencia()) ? request.referencia().trim() : null);
            separacion.agregarPago(devolucion);
        }
        List<MovimientoInventario> movimientos = inventarioService.registrar(separacion.getEstablecimiento().getId(),
                MotivoMovimiento.LIBERACION_SEPARACION,
                separacion.getDetalles().stream().map(d -> new InventarioService.Linea(d.getVariante().getId(), d.getCantidad())).toList(),
                null);
        String documento = "Anulación de separación " + separacion.getNumeroImpreso();
        movimientos.forEach(m -> m.referenciar(REFERENCIA_SEPARACION, separacion.getId(), documento));
        separacion.setEstado(Separacion.Estado.ANULADA);
        separacion.setMotivoAnulacion(request.motivo().trim());
        separacionRepository.flush();
        return respuesta(separacion);
    }

    // ---------- Entregar ----------

    /**
     * El cliente recoge: comprobante por el total con las prendas y precios separados, el adelanto aplicado
     * y los pagos del saldo. La separación queda ENTREGADA y enlazada al comprobante.
     */
    @Transactional
    public VentaResponse entregar(Long id, EntregarSeparacionRequest request, String clave) {
        Separacion separacion = bloquear(id);
        exigirVisible(separacion);
        List<PagoRequest> pagos = request.pagos() == null ? List.of() : request.pagos();
        VentaRequest venta = new VentaRequest(request.tipoComprobante(), request.serieId(),
                request.clienteId() != null ? request.clienteId() : separacion.getCliente().getId(), request.observacion(),
                separacion.getDetalles().stream().map(d -> new VentaItemRequest(d.getVariante().getId(), d.getCantidad(), null, d.isGratuito())).toList(),
                pagos, null, request.whatsapp(), request.correo(), request.vendedorId(), request.direccionEntregaId());
        VentaResponse respuesta = ventaService.crearDesdeSeparacion(venta, clave, separacion);
        if (separacion.getEstado() == Separacion.Estado.PENDIENTE) {
            separacion.setEstado(Separacion.Estado.ENTREGADA);
            separacion.setComprobante(comprobanteRepository.getReferenceById(respuesta.id()));
        }
        return respuesta;
    }

    // ---------- Consultar ----------

    @Transactional(readOnly = true)
    public SeparacionResponse obtener(Long id) {
        Separacion separacion = obtenerEntidad(id);
        exigirVisible(separacion);
        return respuesta(separacion);
    }

    /**
     * @param vigencia con estado PENDIENTE: "VENCIDA" o "EN_PLAZO"; null = todas
     * @param busqueda número (12 o SP01-00000012), nombre o documento del cliente
     */
    @Transactional(readOnly = true)
    public PageResponse<SeparacionResponse> listar(Long establecimientoId, Separacion.Estado estado, String vigencia,
                                                   String busqueda, Pageable pageable) {
        Boolean vencidas = vigencia == null ? null : switch (vigencia.toUpperCase(Locale.ROOT)) {
            case "VENCIDA" -> true;
            case "EN_PLAZO" -> false;
            default -> throw new BusinessException("La vigencia es VENCIDA o EN_PLAZO");
        };
        if (vencidas != null) {
            estado = Separacion.Estado.PENDIENTE;
        }
        if (!usuarioEnSesion.veTodo()) {
            // El cajero atiende las separaciones del local donde tiene la caja abierta.
            establecimientoId = cajaService.establecimientoDeMiCaja().orElseThrow(() ->
                    new BusinessException("Abre tu caja para ver las separaciones de tu local"));
        }
        String texto = StringUtils.hasText(busqueda) ? busqueda.trim() : null;
        String patron = texto == null ? null : "%" + texto.toUpperCase(Locale.ROOT) + "%";
        Long numero = texto == null ? null : numeroDe(texto);
        LocalDate hoy = LocalDate.now(JpaAuditingConfig.ZONA_LIMA);
        return PageResponse.of(separacionRepository.buscar(establecimientoId, estado, vencidas, hoy, patron, numero, pageable)
                .map(this::respuesta));
    }

    @Transactional(readOnly = true)
    public ImpresionService.Pdf recibo(Long id, FormatoImpresion formato) {
        Separacion separacion = obtenerEntidad(id);
        exigirVisible(separacion);
        return impresionService.generarSeparacion(respuesta(separacion), formato);
    }

    /** Separaciones con el plazo vencido: las prendas siguen apartadas hasta que se entreguen o se anulen. */
    @Override
    @Transactional(readOnly = true)
    public List<Alerta> alertas() {
        long vencidas = separacionRepository.countByEstadoAndVenceBefore(Separacion.Estado.PENDIENTE,
                LocalDate.now(JpaAuditingConfig.ZONA_LIMA));
        if (vencidas == 0) {
            return List.of();
        }
        return List.of(Alerta.general(Alerta.Nivel.ADVERTENCIA, Alerta.Tipo.SEPARACION_VENCIDA, vencidas
                + (vencidas == 1 ? " separación pasó" : " separaciones pasaron") + " su plazo para recoger y sus prendas "
                + "siguen apartadas: en Separaciones extiende el plazo, entrégalas o anúlalas"));
    }

    // ---------- Reglas ----------

    private SeparacionPago abono(PagoRequest request, CajaSesion caja, BigDecimal saldo, String clave) {
        if (!request.metodo().esDinero()) {
            throw new BusinessException("El adelanto se paga con efectivo, tarjeta, Yape, Plin o transferencia");
        }
        BigDecimal monto = request.monto().setScale(2);
        if (monto.signum() <= 0) {
            throw new BusinessException("El adelanto debe ser mayor a cero");
        }
        if (monto.compareTo(saldo) > 0) {
            throw new BusinessException("El adelanto (S/ " + monto + ") no puede superar lo que falta pagar (S/ " + saldo + ")");
        }
        SeparacionPago pago = new SeparacionPago();
        pago.setTipo(SeparacionPago.Tipo.ABONO);
        pago.setCajaSesion(caja);
        pago.setMetodo(request.metodo());
        pago.setMonto(monto);
        pago.setReferencia(StringUtils.hasText(request.referencia()) ? request.referencia().trim() : null);
        pago.setClaveIdempotencia(StringUtils.hasText(clave) ? clave : null);
        if (request.montoRecibido() != null) {
            if (request.metodo() != MetodoPago.EFECTIVO) {
                throw new BusinessException("El monto recibido y el vuelto solo aplican a pagos en efectivo");
            }
            if (request.montoRecibido().compareTo(monto) < 0) {
                throw new BusinessException("El monto recibido (S/ " + request.montoRecibido() + ") es menor que el adelanto (S/ " + monto + ")");
            }
            pago.setMontoRecibido(request.montoRecibido().setScale(2));
            pago.setVuelto(request.montoRecibido().subtract(monto).setScale(2));
        }
        return pago;
    }

    private Separacion obtenerEntidad(Long id) {
        return separacionRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Separación", id));
    }

    private Separacion bloquear(Long id) {
        Separacion separacion = separacionRepository.bloquear(id).orElseThrow(() -> new ResourceNotFoundException("Separación", id));
        exigirVisible(separacion);
        return separacion;
    }

    private static void exigirPendiente(Separacion separacion) {
        switch (separacion.getEstado()) {
            case ENTREGADA -> throw new BusinessException("La separación " + separacion.getNumeroImpreso() + " ya se entregó");
            case ANULADA -> throw new BusinessException("La separación " + separacion.getNumeroImpreso() + " está anulada");
            case PENDIENTE -> {
            }
        }
    }

    /**
     * El administrador ve todas; el cajero, las de su local con caja abierta (el cliente puede volver a
     * recoger con cualquier cajero) y las que hizo él.
     */
    private void exigirVisible(Separacion separacion) {
        if (usuarioEnSesion.veTodo() || usuarioEnSesion.nombre().equalsIgnoreCase(separacion.getCreatedBy())) {
            return;
        }
        boolean mismoLocal = cajaService.establecimientoDeMiCaja()
                .map(local -> local.equals(separacion.getEstablecimiento().getId())).orElse(false);
        if (!mismoLocal) {
            throw new AccesoDenegadoException("Solo puedes ver las separaciones del local donde tienes la caja abierta");
        }
    }

    /** "12", "SP01-12" o "SP01-00000012" → 12. */
    private static Long numeroDe(String texto) {
        String digitos = texto.toUpperCase(Locale.ROOT).replaceFirst("^SP01-?", "");
        return digitos.matches("\\d{1,12}") ? Long.parseLong(digitos) : null;
    }

    private SeparacionResponse respuesta(Separacion s) {
        LocalDate hoy = LocalDate.now(JpaAuditingConfig.ZONA_LIMA);
        boolean pendiente = s.getEstado() == Separacion.Estado.PENDIENTE;
        boolean vencida = s.estaVencida(hoy);
        List<Long> campanaIds = s.getDetalles().stream().map(SeparacionDetalle::getCampanaId).filter(Objects::nonNull)
                .distinct().toList();
        Map<Long, String> campanas = campanaIds.isEmpty() ? Map.of() : campanaRepository.findAllById(campanaIds).stream()
                .collect(Collectors.toMap(Campana::getId, Campana::getNombre));
        List<SeparacionResponse.Linea> lineas = s.getDetalles().stream().map(d -> {
            ProductoVariante v = d.getVariante();
            return new SeparacionResponse.Linea(d.getItem(), v.getId(), v.getProducto().getId(), v.getProducto().getCodigo(),
                    v.getProducto().getNombre(), v.getTalla().getCodigo(), v.getColor().getNombre(), d.getSku(),
                    d.getDescripcion(), d.getCantidad(), d.getPrecioUnitario(), d.getDescuento(),
                    d.getCampanaId() != null ? campanas.get(d.getCampanaId()) : null, d.getTotal(), d.isGratuito());
        }).toList();
        Cliente c = s.getCliente();
        TipoDocumentoIdentidad tipo = TipoDocumentoIdentidad.desdeCodigoSunat(s.getClienteTipoDocumento());
        SeparacionResponse.Cliente cliente = new SeparacionResponse.Cliente(c.getId(), tipo.name(),
                s.getClienteNumeroDocumento(), s.getClienteNombre(), s.getClienteDireccion(), c.getTelefono());
        return new SeparacionResponse(s.getId(), s.getNumeroImpreso(), s.getFechaEmision(), s.getVence(), s.getEstado(),
                vencida, pendiente && !vencida ? (int) ChronoUnit.DAYS.between(hoy, s.getVence()) : null,
                s.getEstablecimiento().getId(), s.getEstablecimiento().getNombre(), cliente,
                s.getVendedor() != null ? s.getVendedor().getId() : null, s.getVendedor() != null ? s.getVendedor().getNombre() : null,
                s.isPorMayor(), lineas, s.getDetalles().stream().mapToInt(SeparacionDetalle::getCantidad).sum(),
                s.getOpGravadas(), s.getOpExoneradas(), s.getOpInafectas(), s.getTotalDescuento(), s.getTotalIgv(), s.getTotal(),
                s.getAdelanto(), s.getSaldo(), s.getPagos().stream().map(SeparacionResponse.Pago::from).toList(),
                s.getObservacion(), s.getComprobante() != null ? s.getComprobante().getId() : null,
                s.getComprobante() != null ? s.getComprobante().getNumeroImpreso() : null, s.getMotivoAnulacion(),
                s.getCreatedBy(), s.getVersion());
    }
}
