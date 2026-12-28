package com.allstore.api.respaldo;

import com.allstore.api.bitacora.entity.AccionBitacora;
import com.allstore.api.bitacora.service.Bitacora;
import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.common.exception.ResourceNotFoundException;
import com.allstore.api.config.JpaAuditingConfig;
import com.allstore.api.respaldo.RespaldoResponse.Copia;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Copias de seguridad de la base de datos. Cada copia se escribe con otro nombre, se lee completa para
 * comprobar que sirve y recién entonces toma el suyo: lo que aparece en la lista se puede restaurar.
 *
 * <p>Restaurar no se hace desde aquí (reemplaza todos los datos): los pasos están en el README.
 */
@Slf4j
@Service
public class RespaldoService {

    private static final DateTimeFormatter EN_NOMBRE = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter EN_MENSAJE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final String EXTENSION = ".dump";
    private static final String PARCIAL = ".parcial";
    /** Tiempo que se le da a una copia nueva para salir del servidor (se suben cada hora) antes de avisar. */
    private static final int HORAS_PARA_SUBIR = 3;

    private final RespaldoProperties propiedades;
    private final HerramientasPostgres herramientas;
    private final Bitacora bitacora;
    private final TransactionTemplate transaccion;
    private final Path carpeta;
    private final Path segundaCarpeta;
    private final Path marcaSubida;
    private final Pattern nombreValido;

    /** Una a la vez: la automática y la que pida el administrador no se pisan. */
    private final ReentrantLock enCurso = new ReentrantLock();
    private volatile String error;
    private volatile String errorSegundaCarpeta;

    RespaldoService(RespaldoProperties propiedades, HerramientasPostgres herramientas, Bitacora bitacora,
                    PlatformTransactionManager transacciones) {
        this.propiedades = propiedades;
        this.herramientas = herramientas;
        this.bitacora = bitacora;
        this.transaccion = new TransactionTemplate(transacciones);
        this.carpeta = Path.of(propiedades.carpeta()).toAbsolutePath().normalize();
        this.segundaCarpeta = StringUtils.hasText(propiedades.segundaCarpeta())
                ? Path.of(propiedades.segundaCarpeta().trim()).toAbsolutePath().normalize() : null;
        this.marcaSubida = StringUtils.hasText(propiedades.marcaSubida()) ? Path.of(propiedades.marcaSubida().trim()) : null;
        this.nombreValido = Pattern.compile(Pattern.quote(herramientas.base()) + "_(\\d{8}-\\d{6})" + Pattern.quote(EXTENSION));
    }

    /**
     * Revisa cada 10 minutos si ya toca una copia. Se guía por la fecha de la última y no por un horario:
     * si el equipo estuvo apagado a esa hora, la hace al encender. Corre en su propio hilo para no
     * detener los envíos a SUNAT, que comparten el programador de tareas.
     */
    @Scheduled(initialDelay = 2, fixedDelay = 10, timeUnit = TimeUnit.MINUTES)
    void siToca() {
        if (propiedades.habilitado() && toca(LocalDateTime.now(JpaAuditingConfig.ZONA_LIMA))) {
            Thread.ofVirtual().name("respaldo").start(() -> {
                try {
                    copiar();
                } catch (BusinessException e) {
                    log.warn("Copia de seguridad automática: {}", e.getMessage());
                }
            });
        }
    }

    boolean toca(LocalDateTime ahora) {
        return copias(carpeta).stream().findFirst()
                .map(c -> !fecha(c).orElseThrow().plusHours(propiedades.cadaHoras()).isAfter(ahora))
                .orElse(true);
    }

    /** La que pide el administrador; queda en la bitácora. */
    public Copia crear() {
        Copia copia = copiar();
        transaccion.executeWithoutResult(t -> bitacora.registrar(AccionBitacora.RESPALDO_CREADO, "Respaldo", null,
                "Hizo una copia de seguridad: " + copia.nombre()));
        return copia;
    }

    /** Copia para descargar; queda en la bitácora porque se lleva todos los datos del negocio. */
    public Path paraDescargar(String nombre) {
        Path archivo = fecha(nombre).map(f -> carpeta.resolve(nombre)).filter(Files::isRegularFile)
                .orElseThrow(() -> new ResourceNotFoundException("No existe la copia de seguridad " + nombre));
        transaccion.executeWithoutResult(t -> bitacora.registrar(AccionBitacora.RESPALDO_DESCARGADO, "Respaldo", null,
                "Descargó la copia de seguridad " + nombre));
        return archivo;
    }

    public RespaldoResponse estado() {
        return new RespaldoResponse(propiedades.habilitado(), propiedades.cadaHoras(), enCurso.isLocked(), carpeta.toString(),
                segundaCarpeta == null ? null : segundaCarpeta.toString(), error, errorSegundaCarpeta,
                marcaSubida != null, ultimaSubida().map(RespaldoService::enLima).orElse(null),
                errorSubida(LocalDateTime.now(JpaAuditingConfig.ZONA_LIMA)).orElse(null),
                copias(carpeta).stream().map(this::detalle).toList());
    }

    Optional<String> error() {
        return Optional.ofNullable(error);
    }

    Optional<String> errorSegundaCarpeta() {
        return Optional.ofNullable(errorSegundaCarpeta);
    }

    /** Por qué la última copia todavía no está fuera del servidor; vacío si ya se subió o aún está a tiempo. */
    Optional<String> errorSubida(LocalDateTime ahora) {
        if (marcaSubida == null) {
            return Optional.empty();
        }
        Optional<LocalDateTime> subida = ultimaSubida();
        // La más antigua sin subir: con una copia nueva cada pocas horas, mirar solo la última daría siempre plazo.
        return copias(carpeta).stream().map(c -> fecha(c).orElseThrow())
                .filter(c -> subida.isEmpty() || c.isAfter(subida.get())).min(Comparator.naturalOrder())
                .filter(c -> c.plusHours(HORAS_PARA_SUBIR).isBefore(ahora))
                .map(c -> subida.isEmpty() ? "Nunca se han subido copias fuera del servidor"
                        : "Las copias no se suben fuera del servidor desde el " + EN_MENSAJE.format(subida.get()));
    }

    private Optional<LocalDateTime> ultimaSubida() {
        if (marcaSubida == null || !Files.isRegularFile(marcaSubida)) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDateTime.ofInstant(Files.getLastModifiedTime(marcaSubida).toInstant(), JpaAuditingConfig.ZONA_LIMA));
        } catch (IOException e) {
            log.warn("No se pudo leer {}: {}", marcaSubida, e.getMessage());
            return Optional.empty();
        }
    }

    private static OffsetDateTime enLima(LocalDateTime fecha) {
        return fecha.atZone(JpaAuditingConfig.ZONA_LIMA).toOffsetDateTime();
    }

    private Copia copiar() {
        if (!enCurso.tryLock()) {
            throw new BusinessException("Ya se está haciendo una copia de seguridad. Espera a que termine");
        }
        Path parcial = null;
        try {
            LocalDateTime ahora = LocalDateTime.now(JpaAuditingConfig.ZONA_LIMA).truncatedTo(ChronoUnit.SECONDS);
            String nombre = herramientas.base() + "_" + EN_NOMBRE.format(ahora) + EXTENSION;
            Files.createDirectories(carpeta);
            borrarAMedias();
            parcial = carpeta.resolve(nombre + PARCIAL);
            herramientas.copiar(parcial);
            herramientas.verificar(parcial);
            Path copia = Files.move(parcial, carpeta.resolve(nombre), StandardCopyOption.ATOMIC_MOVE);
            error = null;
            log.info("Copia de seguridad lista: {} ({} KB)", copia, Files.size(copia) / 1024);
            llevarASegundaCarpeta(copia);
            limpiar(carpeta, ahora);
            return detalle(nombre);
        } catch (IOException e) {
            error = e.getMessage();
            log.error("No se pudo hacer la copia de seguridad: {}", e.getMessage());
            throw new BusinessException("No se pudo hacer la copia de seguridad: " + e.getMessage());
        } finally {
            borrar(parcial);
            enCurso.unlock();
        }
    }

    /** Si falla (USB desconectado, red caída), la copia principal ya está hecha: solo se avisa. */
    private void llevarASegundaCarpeta(Path copia) {
        if (segundaCarpeta == null) {
            return;
        }
        Path parcial = segundaCarpeta.resolve(copia.getFileName() + PARCIAL);
        try {
            Files.createDirectories(segundaCarpeta);
            Files.copy(copia, parcial, StandardCopyOption.REPLACE_EXISTING);
            if (Files.mismatch(copia, parcial) != -1) {
                throw new IOException("la copia quedó distinta del original");
            }
            Files.move(parcial, segundaCarpeta.resolve(copia.getFileName()), StandardCopyOption.REPLACE_EXISTING);
            errorSegundaCarpeta = null;
            limpiar(segundaCarpeta, fecha(copia.getFileName().toString()).orElseThrow());
        } catch (IOException e) {
            errorSegundaCarpeta = "No se pudo guardar en " + segundaCarpeta + ": " + e.getMessage();
            log.warn("Copia de seguridad: {}", errorSegundaCarpeta);
        } finally {
            borrar(parcial);
        }
    }

    /** Restos de una copia que se cortó al apagarse el equipo: con el turno tomado, ninguna está en curso. */
    private void borrarAMedias() throws IOException {
        try (Stream<Path> archivos = Files.list(carpeta)) {
            archivos.filter(a -> {
                String nombre = a.getFileName().toString();
                return nombre.endsWith(PARCIAL) && fecha(nombre.substring(0, nombre.length() - PARCIAL.length())).isPresent();
            }).toList().forEach(RespaldoService::borrar);
        }
    }

    private void limpiar(Path donde, LocalDateTime ahora) {
        List<String> nombres = copias(donde);
        List<LocalDateTime> sobrantes = PoliticaRetencion.porBorrar(nombres.stream().map(n -> fecha(n).orElseThrow()).toList(),
                ahora, propiedades.conservarTodasDias(), propiedades.conservarDias(), propiedades.conservarMeses());
        nombres.stream().filter(n -> sobrantes.contains(fecha(n).orElseThrow())).forEach(n -> borrar(donde.resolve(n)));
    }

    /** Solo las de esta base y con nuestro nombre: cualquier otro archivo de la carpeta ni se lista ni se borra. */
    private List<String> copias(Path donde) {
        if (!Files.isDirectory(donde)) {
            return List.of();
        }
        try (Stream<Path> archivos = Files.list(donde)) {
            return archivos.filter(Files::isRegularFile).map(a -> a.getFileName().toString())
                    .filter(n -> fecha(n).isPresent()).sorted(Comparator.reverseOrder()).toList();
        } catch (IOException e) {
            log.warn("No se pudo leer la carpeta de copias {}: {}", donde, e.getMessage());
            return List.of();
        }
    }

    private Optional<LocalDateTime> fecha(String nombre) {
        Matcher partes = nombreValido.matcher(nombre);
        if (!partes.matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDateTime.parse(partes.group(1), EN_NOMBRE));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private Copia detalle(String nombre) {
        long bytes;
        try {
            bytes = Files.size(carpeta.resolve(nombre));
        } catch (IOException e) {
            bytes = 0;
        }
        return new Copia(nombre, enLima(fecha(nombre).orElseThrow()), bytes);
    }

    private static void borrar(Path archivo) {
        if (archivo == null) {
            return;
        }
        try {
            Files.deleteIfExists(archivo);
        } catch (IOException e) {
            log.warn("No se pudo borrar {}: {}", archivo, e.getMessage());
        }
    }
}
