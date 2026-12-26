package com.allstore.api.contabilidad.service;

import com.allstore.api.bitacora.entity.AccionBitacora;
import com.allstore.api.bitacora.service.Bitacora;
import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.config.JpaAuditingConfig;
import com.allstore.api.empresa.entity.TipoComprobante;
import com.allstore.api.empresa.service.EmpresaService;
import com.allstore.api.facturacion.entity.EnvioSunat;
import com.allstore.api.facturacion.repository.EnvioSunatRepository;
import com.allstore.api.impresion.FormatoImpresion;
import com.allstore.api.impresion.ImpresionService;
import com.allstore.api.reporte.exportacion.Columna;
import com.allstore.api.reporte.exportacion.Exportador;
import com.allstore.api.reporte.exportacion.Reporte;
import com.allstore.api.venta.entity.Comprobante;
import com.allstore.api.venta.repository.ComprobanteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Los comprobantes de un mes en un ZIP para el contador: XML firmado, constancia de SUNAT (CDR) y PDF de
 * cada factura, boleta y nota; XML y CDR de las guías y de las bajas; y un resumen con el estado de cada uno.
 *
 * <p>Se arma en un archivo temporal, comprobante por comprobante: un mes de campaña no cabe en memoria.
 */
@Service
public class PaqueteContadorService {

    private static final Set<TipoComprobante> TIPOS = EnumSet.of(TipoComprobante.FACTURA, TipoComprobante.BOLETA,
            TipoComprobante.NOTA_CREDITO, TipoComprobante.NOTA_DEBITO);

    private final ComprobanteRepository comprobanteRepository;
    private final EnvioSunatRepository envioRepository;
    private final ImpresionService impresionService;
    private final EmpresaService empresaService;
    private final Exportador exportador;
    private final Bitacora bitacora;
    private final TransactionTemplate transaccion;

    PaqueteContadorService(ComprobanteRepository comprobanteRepository, EnvioSunatRepository envioRepository,
                           ImpresionService impresionService, EmpresaService empresaService, Exportador exportador, Bitacora bitacora,
                           PlatformTransactionManager transacciones) {
        this.comprobanteRepository = comprobanteRepository;
        this.envioRepository = envioRepository;
        this.impresionService = impresionService;
        this.empresaService = empresaService;
        this.exportador = exportador;
        this.bitacora = bitacora;
        this.transaccion = new TransactionTemplate(transacciones);
    }

    /** @param archivo temporal: quien lo recibe lo borra */
    public record Paquete(String nombre, Path archivo) {
    }

    private record Fila(String documento, LocalDate fecha, String clienteDocumento, String cliente, BigDecimal gravado, BigDecimal igv,
                        BigDecimal total, String estado, String estadoSunat, String respuestaSunat, boolean xml, boolean cdr) {
    }

    public Paquete generar(YearMonth periodo, boolean conPdf) {
        if (periodo.isAfter(YearMonth.now(JpaAuditingConfig.ZONA_LIMA))) {
            throw new BusinessException("El periodo " + periodo + " todavía no empieza");
        }
        String ruc = empresaService.obtenerEntidad().getRuc();
        OffsetDateTime desde = periodo.atDay(1).atStartOfDay(JpaAuditingConfig.ZONA_LIMA).toOffsetDateTime();
        OffsetDateTime hasta = periodo.plusMonths(1).atDay(1).atStartOfDay(JpaAuditingConfig.ZONA_LIMA).toOffsetDateTime();
        List<Comprobante> comprobantes = comprobanteRepository.emitidosEntre(desde, hasta, TIPOS);
        List<EnvioSunat> otros = new ArrayList<>(envioRepository.deGuias(desde, hasta));
        // Las bajas van con el mes de los comprobantes que anulan, aunque se hayan enviado al mes siguiente.
        otros.addAll(envioRepository.deResumenes(periodo.atDay(1), periodo.atEndOfMonth()));
        if (comprobantes.isEmpty() && otros.isEmpty()) {
            throw new BusinessException("No hay comprobantes electrónicos en " + periodo);
        }

        Path archivo = null;
        try {
            archivo = Files.createTempFile("allstore-contador", ".zip");
            List<Fila> filas = new ArrayList<>();
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archivo), StandardCharsets.UTF_8)) {
                for (Comprobante c : comprobantes) {
                    EnvioSunat envio = envioRepository.findByComprobanteId(c.getId()).orElse(null);
                    agregarArchivosSunat(zip, envio);
                    if (conPdf) {
                        ImpresionService.Pdf pdf = impresionService.generar(c.getId(), FormatoImpresion.A4);
                        agregar(zip, "PDF/" + pdf.nombreArchivo(), pdf.contenido());
                    }
                    filas.add(fila(c, envio));
                }
                for (EnvioSunat envio : otros) {
                    agregarArchivosSunat(zip, envio);
                    filas.add(fila(envio));
                }
                agregar(zip, "resumen.csv", exportador.csv(resumen(periodo, filas)));
            }
            transaccion.executeWithoutResult(t -> bitacora.registrar(AccionBitacora.PAQUETE_CONTADOR, "Contabilidad", null,
                    "Descargó los comprobantes de " + periodo + " para el contador (" + filas.size() + " documentos)"));
            return new Paquete("comprobantes-" + ruc + "-" + periodo + ".zip", archivo);
        } catch (IOException | RuntimeException e) {
            borrar(archivo);
            throw e instanceof IOException io ? new UncheckedIOException("No se pudo armar el archivo del contador", io) : (RuntimeException) e;
        }
    }

    private static void agregarArchivosSunat(ZipOutputStream zip, EnvioSunat envio) throws IOException {
        if (envio == null) {
            return;
        }
        if (envio.tieneXml()) {
            agregar(zip, "XML/" + envio.getNombreArchivo() + ".xml", envio.getXmlFirmado().getBytes(StandardCharsets.UTF_8));
        }
        if (envio.getCdr() != null) {
            agregar(zip, "CDR/R-" + envio.getNombreArchivo() + ".zip", envio.getCdr());
        }
    }

    private static void agregar(ZipOutputStream zip, String nombre, byte[] contenido) throws IOException {
        zip.putNextEntry(new ZipEntry(nombre));
        zip.write(contenido);
        zip.closeEntry();
    }

    private static Fila fila(Comprobante c, EnvioSunat envio) {
        return new Fila(c.getTipoComprobante().getDescripcion() + " " + c.getNumeroImpreso(), fecha(c.getFechaEmision()),
                c.getClienteNumeroDocumento(), c.getClienteNombre(), c.getOpGravadas(), c.getTotalIgv(), c.getTotal(),
                c.getEstado().name(), envio == null ? null : envio.getEstado().name(), envio == null ? null : envio.getDescripcionRespuesta(),
                envio != null && envio.tieneXml(), envio != null && envio.getCdr() != null);
    }

    private static Fila fila(EnvioSunat envio) {
        LocalDate fecha = envio.getGuia() != null ? fecha(envio.getGuia().getFechaEmision()) : envio.getResumen().getFechaGeneracion();
        return new Fila(envio.getDocumento(), fecha, null, null, null, null, null, null, envio.getEstado().name(),
                envio.getDescripcionRespuesta(), envio.tieneXml(), envio.getCdr() != null);
    }

    private static Reporte<Fila> resumen(YearMonth periodo, List<Fila> filas) {
        return new Reporte<>("resumen", "Comprobantes " + periodo, periodo.atDay(1), periodo.atEndOfMonth(), filas, List.of(
                Columna.texto("Documento", Fila::documento),
                Columna.fecha("Fecha", Fila::fecha),
                Columna.texto("Doc. cliente", Fila::clienteDocumento),
                Columna.texto("Cliente", Fila::cliente),
                Columna.moneda("Base gravada", Fila::gravado),
                Columna.moneda("IGV", Fila::igv),
                Columna.moneda("Total", Fila::total),
                Columna.texto("Estado", Fila::estado),
                Columna.texto("Estado SUNAT", Fila::estadoSunat),
                Columna.texto("Respuesta SUNAT", Fila::respuestaSunat),
                Columna.siNo("Tiene XML", Fila::xml),
                Columna.siNo("Tiene CDR", Fila::cdr)));
    }

    private static LocalDate fecha(OffsetDateTime momento) {
        return momento.atZoneSameInstant(JpaAuditingConfig.ZONA_LIMA).toLocalDate();
    }

    private static void borrar(Path archivo) {
        if (archivo != null) {
            try {
                Files.deleteIfExists(archivo);
            } catch (IOException e) {
                archivo.toFile().deleteOnExit();
            }
        }
    }
}
