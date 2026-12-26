package com.allstore.api.respaldo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Ejecuta pg_dump y pg_restore, las herramientas oficiales de PostgreSQL. La contraseña viaja solo en
 * el entorno del proceso hijo: ni en la línea de comandos (la vería cualquiera en la lista de
 * procesos) ni en el log.
 */
@Component
class HerramientasPostgres {

    private static final Duration LIMITE = Duration.ofMinutes(30);
    private static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");
    private static final Path INSTALACIONES_WINDOWS = Path.of("C:/Program Files/PostgreSQL");

    private final Conexion conexion;
    private final String usuario;
    private final String password;
    private final String carpetaConfigurada;

    HerramientasPostgres(@Value("${spring.datasource.url}") String url, @Value("${spring.datasource.username}") String usuario,
                         @Value("${spring.datasource.password:}") String password, RespaldoProperties propiedades) {
        this.conexion = Conexion.desde(url);
        this.usuario = usuario;
        this.password = password;
        this.carpetaConfigurada = propiedades.herramientas();
    }

    /** Servidor, puerto y base de una URL {@code jdbc:postgresql://servidor:puerto/base?parametros}. */
    record Conexion(String servidor, int puerto, String base, String sslmode) {

        static Conexion desde(String url) {
            URI uri = URI.create(url.substring("jdbc:".length()));
            String sslmode = uri.getQuery() == null ? null : Stream.of(uri.getQuery().split("&"))
                    .filter(p -> p.startsWith("sslmode=")).map(p -> p.substring("sslmode=".length())).findFirst().orElse(null);
            return new Conexion(uri.getHost(), uri.getPort() == -1 ? 5432 : uri.getPort(), uri.getPath().substring(1), sslmode);
        }
    }

    String base() {
        return conexion.base();
    }

    /** Copia completa en el formato comprimido de PostgreSQL; toma una foto coherente sin detener las ventas. */
    void copiar(Path destino) throws IOException {
        ejecutar(List.of(programa("pg_dump"), "--format=custom", "--no-owner", "--no-privileges", "--no-password",
                "--host=" + conexion.servidor(), "--port=" + conexion.puerto(), "--username=" + usuario,
                "--file=" + destino, conexion.base()), destino);
    }

    /** Lee la copia de principio a fin (descomprime todas las tablas): una copia cortada o dañada falla aquí. */
    void verificar(Path copia) throws IOException {
        ejecutar(List.of(programa("pg_restore"), "--file=-", copia.toString()), copia);
    }

    private void ejecutar(List<String> comando, Path copia) throws IOException {
        String nombre = Path.of(comando.getFirst()).getFileName().toString();
        Path salidaDeError = Files.createTempFile("allstore-respaldo", ".log");
        try {
            ProcessBuilder constructor = new ProcessBuilder(comando)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(salidaDeError.toFile());
            Map<String, String> entorno = constructor.environment();
            entorno.put("PGPASSWORD", password);
            entorno.put("PGCONNECT_TIMEOUT", "15");
            entorno.put("LC_MESSAGES", "C");
            if (conexion.sslmode() != null) {
                entorno.put("PGSSLMODE", conexion.sslmode());
            }
            Process proceso;
            try {
                proceso = constructor.start();
            } catch (IOException e) {
                throw new IOException("No se encontró " + nombre + ": instala las herramientas de PostgreSQL o indica su carpeta en RESPALDO_HERRAMIENTAS", e);
            }
            try {
                if (!proceso.waitFor(LIMITE.toMinutes(), TimeUnit.MINUTES)) {
                    throw new IOException(nombre + " no terminó en " + LIMITE.toMinutes() + " minutos");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Se interrumpió " + nombre + " (la aplicación se está cerrando)", e);
            } finally {
                proceso.destroyForcibly();
            }
            if (proceso.exitValue() != 0) {
                String detalle = new String(Files.readAllBytes(salidaDeError), StandardCharsets.UTF_8).strip();
                throw new IOException(nombre + " falló con " + copia.getFileName() + ": "
                        + (detalle.length() > 500 ? detalle.substring(0, 500) + "…" : detalle));
            }
        } finally {
            Files.deleteIfExists(salidaDeError);
        }
    }

    /** La carpeta configurada; si no, en Windows la versión más alta instalada; si no, la del PATH. */
    String programa(String nombre) {
        String archivo = WINDOWS ? nombre + ".exe" : nombre;
        if (StringUtils.hasText(carpetaConfigurada)) {
            return Path.of(carpetaConfigurada.trim(), archivo).toString();
        }
        if (WINDOWS && Files.isDirectory(INSTALACIONES_WINDOWS)) {
            try (Stream<Path> versiones = Files.list(INSTALACIONES_WINDOWS)) {
                List<Path> candidatos = new ArrayList<>(versiones.map(v -> v.resolve("bin").resolve(archivo)).filter(Files::isRegularFile).toList());
                candidatos.sort(Comparator.comparingDouble(HerramientasPostgres::version).reversed());
                if (!candidatos.isEmpty()) {
                    return candidatos.getFirst().toString();
                }
            } catch (IOException e) {
                // Sin permiso para listar: queda el PATH.
            }
        }
        return archivo;
    }

    /** {@code .../PostgreSQL/17/bin/pg_dump.exe} → 17 */
    private static double version(Path programa) {
        try {
            return Double.parseDouble(programa.getParent().getParent().getFileName().toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
