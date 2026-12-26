package com.allstore.api.compra.service;

import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.common.exception.ResourceNotFoundException;
import com.allstore.api.compra.dto.CompraResponse;
import com.allstore.api.compra.dto.ValidezPeriodoResponse;
import com.allstore.api.compra.entity.Compra;
import com.allstore.api.compra.entity.TipoDocumentoCompra;
import com.allstore.api.compra.entity.ValidezCompra;
import com.allstore.api.compra.repository.CompraRepository;
import com.allstore.api.config.JpaAuditingConfig;
import com.allstore.api.empresa.service.EmpresaService;
import com.allstore.api.facturacion.api.ClienteValidez;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Pregunta a SUNAT si las facturas y boletas de los proveedores son válidas. La consulta va fuera de la
 * transacción: SUNAT puede demorar y no debe retener una conexión a la base.
 */
@Service
public class ValidezCompraService {

    private static final Set<TipoDocumentoCompra> CONSULTABLES = EnumSet.of(TipoDocumentoCompra.FACTURA, TipoDocumentoCompra.BOLETA);
    private static final int LARGO_OBSERVACIONES = 500;

    private final CompraRepository compraRepository;
    private final EmpresaService empresaService;
    private final ClienteValidez cliente;
    private final TransactionTemplate transaccion;

    ValidezCompraService(CompraRepository compraRepository, EmpresaService empresaService, ClienteValidez cliente,
                         PlatformTransactionManager transacciones) {
        this.compraRepository = compraRepository;
        this.empresaService = empresaService;
        this.cliente = cliente;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /** Los datos con que se consulta, ya fuera de la base. */
    private record Consulta(Long compraId, String rucEmpresa, String rucProveedor, Compra compra) {
    }

    public CompraResponse validar(Long compraId) {
        exigirConfiguracion();
        Consulta consulta = transaccion.execute(t -> {
            Compra compra = compraRepository.findById(compraId).orElseThrow(() -> new ResourceNotFoundException("Compra", compraId));
            if (Compra.ANULADA.equals(compra.getEstado())) {
                throw new BusinessException("La compra " + compra.getDocumento() + " está anulada");
            }
            if (!CONSULTABLES.contains(compra.getTipoDocumento())) {
                throw new BusinessException("SUNAT solo permite consultar aquí facturas y boletas");
            }
            return consulta(compra);
        });
        try {
            return consultar(consulta);
        } catch (IOException e) {
            throw new BusinessException("No se pudo consultar la validez: " + e.getMessage());
        }
    }

    /** Consulta las del mes que aún no están conformes. Si SUNAT deja de responder, guarda lo avanzado y lo informa. */
    public ValidezPeriodoResponse validarPeriodo(YearMonth periodo) {
        exigirConfiguracion();
        int conformes = 0;
        List<Consulta> pendientes = new ArrayList<>();
        List<Consulta> delMes = transaccion.execute(t -> compraRepository.delPeriodo(periodo.toString()).stream()
                .filter(c -> !Compra.ANULADA.equals(c.getEstado()) && CONSULTABLES.contains(c.getTipoDocumento()))
                .map(this::consulta).toList());
        for (Consulta c : delMes) {
            if (c.compra().getValidez() != null && c.compra().getValidez().conforme()) {
                conformes++;
            } else {
                pendientes.add(c);
            }
        }
        int consultados = 0;
        List<CompraResponse> observados = new ArrayList<>();
        for (Consulta c : pendientes) {
            try {
                CompraResponse respuesta = consultar(c);
                consultados++;
                if (respuesta.validez().conforme()) {
                    conformes++;
                } else {
                    observados.add(respuesta);
                }
            } catch (IOException e) {
                return new ValidezPeriodoResponse(consultados, conformes, observados, "Se consultaron " + consultados + " de "
                        + pendientes.size() + " y la consulta se detuvo. " + e.getMessage());
            }
        }
        return new ValidezPeriodoResponse(consultados, conformes, observados, null);
    }

    private Consulta consulta(Compra compra) {
        return new Consulta(compra.getId(), empresaService.obtenerEntidad().getRuc(), compra.getProveedor().getNumeroDocumento(), compra);
    }

    private CompraResponse consultar(Consulta consulta) throws IOException {
        Compra c = consulta.compra();
        ClienteValidez.Resultado resultado = cliente.consultar(consulta.rucEmpresa(), consulta.rucProveedor(),
                c.getTipoDocumento().getCodigo(), c.getSerie(), c.getNumero(), c.getFechaEmision(), c.getTotal());
        ValidezCompra.Estado estado;
        try {
            estado = ValidezCompra.Estado.desdeCodigo(resultado.estado());
        } catch (IllegalArgumentException e) {
            throw new IOException("SUNAT respondió un estado que no se reconoce (" + resultado.estado() + ")", e);
        }
        String observaciones = String.join(" | ", resultado.observaciones());
        ValidezCompra validez = new ValidezCompra(estado, resultado.contribuyente(), resultado.domicilio(),
                observaciones.isBlank() ? null : observaciones.substring(0, Math.min(LARGO_OBSERVACIONES, observaciones.length())),
                OffsetDateTime.now(JpaAuditingConfig.ZONA_LIMA));
        return transaccion.execute(t -> {
            Compra compra = compraRepository.findById(consulta.compraId())
                    .orElseThrow(() -> new ResourceNotFoundException("Compra", consulta.compraId()));
            compra.setValidez(validez);
            return CompraResponse.from(compra, true);
        });
    }

    private void exigirConfiguracion() {
        if (!cliente.configurado()) {
            throw new BusinessException("Falta configurar la consulta de validez: genera las credenciales en el menú SOL de SUNAT "
                    + "y ponlas en SUNAT_VALIDEZ_CLIENT_ID y SUNAT_VALIDEZ_CLIENT_SECRET del servidor");
        }
    }
}
