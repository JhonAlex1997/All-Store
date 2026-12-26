package com.allstore.api.contabilidad.service;

import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.contabilidad.dto.ComparacionSireResponse;
import com.allstore.api.empresa.service.EmpresaService;
import com.allstore.api.facturacion.api.ClienteSire;
import com.allstore.api.facturacion.api.ClienteSire.Libro;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Trae del SIRE la propuesta del mes y la compara con el registro del sistema, para saber si conviene
 * aceptarla o reemplazarla. No guarda ni envía nada: la decisión se toma en el portal de SUNAT.
 */
@Service
@RequiredArgsConstructor
public class SireService {

    private static final DateTimeFormatter AAAAMM = DateTimeFormatter.ofPattern("yyyyMM");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final ClienteSire cliente;
    private final EmpresaService empresaService;
    private final RegistroVentasService registroVentasService;
    private final RegistroComprasService registroComprasService;

    /** Pide la propuesta. SUNAT la prepara aparte: el avance se consulta con el ticket. */
    public ComparacionSireResponse pedir(Libro libro, YearMonth periodo) {
        exigirConfiguracion();
        if (!SireFechas.disponible(periodo)) {
            throw new BusinessException(SireFechas.disponibleDesde(periodo));
        }
        try {
            return ComparacionSireResponse.enProceso(cliente.pedirPropuesta(ruc(), libro, AAAAMM.format(periodo)), "Solicitada");
        } catch (IOException e) {
            throw noSePudo(e);
        }
    }

    /** Si SUNAT ya terminó, descarga la propuesta y la compara; si no, informa el avance. */
    public ComparacionSireResponse comparar(Libro libro, YearMonth periodo, String numTicket) {
        exigirConfiguracion();
        String ruc = ruc();
        String mes = AAAAMM.format(periodo);
        List<PropuestaSire.Linea> propuesta = new ArrayList<>();
        try {
            ClienteSire.Ticket ticket = cliente.consultar(ruc, libro, mes, numTicket);
            if (ticket.conErrores()) {
                throw new BusinessException("SUNAT no pudo preparar la propuesta (" + ticket.descripcion() + "). Vuelve a pedirla");
            }
            if (!ticket.terminado()) {
                return ComparacionSireResponse.enProceso(numTicket, ticket.descripcion());
            }
            if (ticket.archivos().isEmpty()) {
                throw new BusinessException("SUNAT terminó sin entregar un archivo: puede que no tenga comprobantes para " + periodo
                        + ". Revísalo en el portal del SIRE");
            }
            for (ClienteSire.Archivo archivo : ticket.archivos()) {
                propuesta.addAll(PropuestaSire.leer(libro, cliente.descargar(ruc, libro, mes, numTicket, ticket, archivo)));
            }
        } catch (IOException e) {
            throw noSePudo(e);
        }
        return ComparadorSire.comparar(numTicket, propuesta, libro == Libro.VENTAS ? ventas(periodo) : compras(periodo),
                libro == Libro.COMPRAS);
    }

    private List<ComparadorSire.Propio> ventas(YearMonth periodo) {
        return registroVentasService.generar(periodo).registros().stream()
                .map(r -> new ComparadorSire.Propio(r.comprobanteId(), "", linea(r.tipoComprobante(), r.serie(), String.valueOf(r.numero()),
                        r.fechaEmision(), r.clienteNumeroDocumento(), r.clienteNombre(), r.igv(), r.total())))
                .toList();
    }

    /** Las boletas y tickets de compra no se cruzan: SUNAT no los propone. */
    private List<ComparadorSire.Propio> compras(YearMonth periodo) {
        return registroComprasService.generar(periodo).registros().stream().filter(r -> r.propuestoPorSunat())
                .map(r -> new ComparadorSire.Propio(r.compraId(), r.proveedorNumeroDocumento(), linea(r.tipoComprobante(), r.serie(),
                        r.numero(), r.fechaEmision(), r.proveedorNumeroDocumento(), r.proveedorNombre(), r.igv(), r.total())))
                .toList();
    }

    private static PropuestaSire.Linea linea(String tipo, String serie, String numero, LocalDate fecha, String documento, String nombre,
                                             BigDecimal igv, BigDecimal total) {
        return new PropuestaSire.Linea(tipo, serie, numero, FECHA.format(fecha), documento, nombre, igv, total);
    }

    private String ruc() {
        return empresaService.obtenerEntidad().getRuc();
    }

    private void exigirConfiguracion() {
        if (!cliente.configurado()) {
            throw new BusinessException("Falta configurar la conexión con el SIRE: genera las credenciales de API en el menú SOL de SUNAT "
                    + "y pon SUNAT_SIRE_CLIENT_ID, SUNAT_SIRE_CLIENT_SECRET, SUNAT_USUARIO_SOL y SUNAT_CLAVE_SOL en el servidor");
        }
    }

    private static BusinessException noSePudo(IOException e) {
        return new BusinessException("No se pudo consultar el SIRE: " + e.getMessage());
    }
}
