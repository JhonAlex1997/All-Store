package com.allstore.api.respaldo;

import com.allstore.api.bitacora.service.Bitacora;
import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.common.exception.ResourceNotFoundException;
import com.allstore.api.config.JpaAuditingConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Copias de verdad, con pg_dump sobre la base de pruebas, y una restauración completa en otra base. */
@SpringBootTest
@Transactional
class RespaldoServiceTest {

    private static final String RESTAURADA = "allstore_prueba_restauracion";

    @Autowired private Bitacora bitacora;
    @Autowired private PlatformTransactionManager transacciones;
    @Autowired private JdbcTemplate jdbc;
    @Value("${spring.datasource.url}") private String url;
    @Value("${spring.datasource.username}") private String usuario;
    @Value("${spring.datasource.password}") private String password;
    @Value("${app.respaldo.herramientas}") private String herramientas;
    @TempDir private Path carpeta;

    @Test
    void laCopiaSeRestauraConTodosSusDatos() throws Exception {
        RespaldoService servicio = servicio(password, null);
        RespaldoResponse.Copia copia = servicio.crear();

        assertThat(copia.nombre()).matches("allstore_test_\\d{8}-\\d{6}\\.dump");
        assertThat(copia.bytes()).isPositive();
        assertThat(servicio.estado().copias()).containsExactly(copia);
        assertThat(archivos(carpeta)).as("no queda la copia a medias").containsExactly(copia.nombre());

        JdbcTemplate administracion = conexion("postgres");
        administracion.execute("drop database if exists " + RESTAURADA);
        administracion.execute("create database " + RESTAURADA);
        try {
            restaurar(servicio.paraDescargar(copia.nombre()));
            JdbcTemplate restaurada = conexion(RESTAURADA);
            for (String tabla : List.of("flyway_schema_history", "color", "talla", "categoria")) {
                String contar = "select count(*) from " + tabla;
                assertThat(restaurada.queryForObject(contar, Long.class)).as(tabla).isPositive()
                        .isEqualTo(conexion("allstore_test").queryForObject(contar, Long.class));
            }
        } finally {
            administracion.execute("drop database if exists " + RESTAURADA + " with (force)");
        }
        assertThat(jdbc.queryForList("select accion from bitacora where entidad = 'Respaldo' order by id", String.class))
                .containsSubsequence("RESPALDO_CREADO", "RESPALDO_DESCARGADO");
    }

    @Test
    void laLlevaALaSegundaCarpetaYSiNoPuedeSoloAvisa() throws Exception {
        Path usb = carpeta.resolve("usb");
        RespaldoService conUsb = servicio(password, usb);
        String nombre = conUsb.crear().nombre();
        assertThat(usb.resolve(nombre)).hasSameBinaryContentAs(carpeta.resolve(nombre));
        assertThat(new AlertasRespaldo(conUsb).alertas()).isEmpty();

        // Un archivo donde debería haber una carpeta: como un USB que no se puede escribir.
        Path ocupado = Files.writeString(carpeta.resolve("ocupado"), "x");
        Files.delete(carpeta.resolve(nombre));
        RespaldoService sinUsb = servicio(password, ocupado);
        assertThat(sinUsb.crear().bytes()).isPositive();
        assertThat(new AlertasRespaldo(sinUsb).alertas()).singleElement()
                .satisfies(a -> assertThat(a.mensaje()).contains("quedó solo en el servidor"));
    }

    @Test
    void siFallaAvisaSinDejarRestosNiMostrarLaClave() throws Exception {
        RespaldoService servicio = new RespaldoService(propiedades(null), new HerramientasPostgres(
                url.replace("/allstore_test", "/allstore_base_que_no_existe"), usuario, password, propiedades(null)), bitacora, transacciones);

        assertThatThrownBy(servicio::crear).isInstanceOf(BusinessException.class).hasMessageContaining("No se pudo hacer la copia")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(password));
        assertThat(archivos(carpeta)).isEmpty();
        assertThat(new AlertasRespaldo(servicio).alertas()).singleElement()
                .satisfies(a -> assertThat(a.nivel().name()).isEqualTo("CRITICA"));
    }

    @Test
    void unaCopiaDanadaNoPasaLaVerificacion() throws Exception {
        HerramientasPostgres postgres = new HerramientasPostgres(url, usuario, password, propiedades(null));
        Path copia = carpeta.resolve("entera.dump");
        postgres.copiar(copia);
        postgres.verificar(copia);
        byte[] contenido = Files.readAllBytes(copia);
        Path cortada = Files.write(carpeta.resolve("cortada.dump"), java.util.Arrays.copyOf(contenido, contenido.length / 2));
        assertThatThrownBy(() -> postgres.verificar(cortada)).hasMessageContaining("falló");
    }

    @Test
    void tocaSegunLaUltimaCopiaYLosArchivosAjenosNoSeTocan() throws Exception {
        RespaldoService servicio = servicio(password, null);
        LocalDateTime ahora = LocalDateTime.now(JpaAuditingConfig.ZONA_LIMA);
        assertThat(servicio.toca(ahora)).as("sin copias").isTrue();
        Files.writeString(carpeta.resolve("otra_base_20200101-000000.dump"), "ajeno");
        Files.writeString(carpeta.resolve("allstore_test_20200101-000000.dump"), "vieja");
        assertThat(servicio.toca(ahora)).as("la última es vieja").isTrue();
        Files.writeString(carpeta.resolve("allstore_test_20260101-000000.dump.parcial"), "se cortó la luz");

        String nueva = servicio.crear().nombre();

        assertThat(archivos(carpeta)).containsExactlyInAnyOrder(nueva, "otra_base_20200101-000000.dump");
        assertThat(servicio.toca(ahora)).isFalse();
        assertThat(servicio.toca(ahora.plusHours(13))).isTrue();
        assertThatThrownBy(() -> servicio.paraDescargar("otra_base_20200101-000000.dump")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> servicio.paraDescargar("../secreto.dump")).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void avisaSiLasCopiasDejanDeSalirDelServidor() throws Exception {
        Path marca = carpeta.resolve("subida-ok");
        RespaldoProperties propiedades = new RespaldoProperties(true, carpeta.toString(), null, 12, 3, 30, 12, marca.toString(), herramientas);
        RespaldoService servicio = new RespaldoService(propiedades, new HerramientasPostgres(url, usuario, password, propiedades), bitacora, transacciones);
        LocalDateTime copia = LocalDateTime.of(2026, 12, 1, 8, 0);
        assertThat(servicio.errorSubida(copia)).as("sin copias no hay nada que subir").isEmpty();
        Files.writeString(carpeta.resolve("allstore_test_20261201-080000.dump"), "x");
        assertThat(servicio.errorSubida(copia.plusHours(1))).as("aún está a tiempo").isEmpty();
        assertThat(servicio.errorSubida(copia.plusHours(4))).hasValueSatisfying(e -> assertThat(e).contains("Nunca"));
        assertThat(new AlertasRespaldo(servicio).alertas()).singleElement()
                .satisfies(a -> assertThat(a.nivel().name()).isEqualTo("CRITICA"));

        Files.writeString(marca, "");
        Files.setLastModifiedTime(marca, FileTime.from(copia.plusHours(1).atZone(JpaAuditingConfig.ZONA_LIMA).toInstant()));
        assertThat(servicio.errorSubida(copia.plusHours(4))).as("subida").isEmpty();
        assertThat(servicio.estado().ultimaSubida().toLocalDateTime()).isEqualTo(copia.plusHours(1));

        // Dejó de subir: la copia más nueva no le da plazo a la anterior, que ya lo pasó.
        Files.writeString(carpeta.resolve("allstore_test_20261201-200000.dump"), "x");
        Files.writeString(carpeta.resolve("allstore_test_20261202-080000.dump"), "x");
        assertThat(servicio.errorSubida(LocalDateTime.of(2026, 12, 2, 9, 0)))
                .hasValueSatisfying(e -> assertThat(e).contains("desde el 01/12/2026 09:00"));
    }

    @Test
    void entiendeLaDireccionDeLaBase() {
        assertThat(HerramientasPostgres.Conexion.desde("jdbc:postgresql://db.interna:6543/tienda?user=x&sslmode=require"))
                .isEqualTo(new HerramientasPostgres.Conexion("db.interna", 6543, "tienda", "require"));
        assertThat(HerramientasPostgres.Conexion.desde("jdbc:postgresql://localhost/tienda"))
                .isEqualTo(new HerramientasPostgres.Conexion("localhost", 5432, "tienda", null));
    }

    private RespaldoService servicio(String clave, Path segunda) {
        RespaldoProperties propiedades = propiedades(segunda);
        return new RespaldoService(propiedades, new HerramientasPostgres(url, usuario, clave, propiedades), bitacora, transacciones);
    }

    private RespaldoProperties propiedades(Path segunda) {
        return new RespaldoProperties(true, carpeta.toString(), segunda == null ? null : segunda.toString(), 12, 3, 30, 12, null, herramientas);
    }

    /** Como lo indica el README: pg_restore sobre una base nueva. */
    private void restaurar(Path copia) throws Exception {
        String programa = new HerramientasPostgres(url, usuario, password, propiedades(null)).programa("pg_restore");
        HerramientasPostgres.Conexion c = HerramientasPostgres.Conexion.desde(url);
        List<String> comando = new ArrayList<>(List.of(programa, "--exit-on-error", "--no-owner", "--host=" + c.servidor(),
                "--port=" + c.puerto(), "--username=" + usuario, "--dbname=" + RESTAURADA, copia.toString()));
        ProcessBuilder proceso = new ProcessBuilder(comando).redirectErrorStream(true);
        proceso.environment().put("PGPASSWORD", password);
        Process p = proceso.start();
        String salida = new String(p.getInputStream().readAllBytes());
        assertThat(p.waitFor()).as(salida).isZero();
    }

    private JdbcTemplate conexion(String base) {
        return new JdbcTemplate(new DriverManagerDataSource(url.replace("/allstore_test", "/" + base), usuario, password));
    }

    private static List<String> archivos(Path carpeta) throws Exception {
        try (Stream<Path> archivos = Files.list(carpeta)) {
            return archivos.map(a -> a.getFileName().toString()).toList();
        }
    }
}
