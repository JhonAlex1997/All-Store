package com.allstore.api.facturacion.api;

import com.allstore.api.facturacion.config.SunatProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * API del SIRE: descarga la propuesta que SUNAT armó para el Registro de Ventas (RVIE) o de Compras
 * (RCE). Es asíncrona: se pide, SUNAT entrega un ticket y, cuando termina, el archivo.
 *
 * <p>Solo lee. Aceptar o reemplazar la propuesta y generar el registro tienen efecto tributario y los
 * hace la empresa en el portal de SUNAT.
 */
@Component
public class ClienteSire {

    private static final String ALCANCE = "https://api-sire.sunat.gob.pe";
    private static final String LIBROS = "/contribuyente/migeigv/libros";
    private static final String TICKETS = LIBROS + "/rvierce/gestionprocesosmasivos/web/masivo";
    /** codOrigenEnvio: 2 = por servicio web. codTipoArchivo: 0 = texto. */
    private static final String POR_API = "2";
    private static final String TEXTO = "0";
    private static final String CON_ERRORES = "03";
    private static final String TERMINADO = "06";

    public enum Libro {
        VENTAS("140000"), COMPRAS("080000");

        private final String codigo;

        Libro(String codigo) {
            this.codigo = codigo;
        }
    }

    /**
     * @param descripcion cómo describe SUNAT el estado
     * @param codProceso  lo pide la descarga
     */
    public record Ticket(boolean terminado, boolean conErrores, String descripcion, String codProceso, List<Archivo> archivos) {
    }

    /** @param tipo código que se devuelve tal cual al descargarlo; puede ser null */
    public record Archivo(String nombre, String tipo) {
    }

    private final ApiSunatProperties properties;
    private final SunatProperties sunat;
    private final SesionApiSunat sesion;

    public ClienteSire(ApiSunatProperties properties, SunatProperties sunat, JsonMapper json) {
        this.properties = properties;
        this.sunat = sunat;
        this.sesion = new SesionApiSunat(json, "el SIRE de SUNAT");
    }

    public boolean configurado() {
        return properties.sireConfigurado() && StringUtils.hasText(sunat.usuarioSol()) && StringUtils.hasText(sunat.claveSol());
    }

    /** Pide la propuesta del periodo (AAAAMM) y devuelve el número de ticket. */
    public String pedirPropuesta(String ruc, Libro libro, String periodo) throws IOException {
        byte[] respuesta = libro == Libro.VENTAS
                ? get(ruc, LIBROS + "/rvie/propuesta/web/propuesta/" + periodo + "/exportapropuesta", Map.of("codTipoArchivo", TEXTO))
                : get(ruc, LIBROS + "/rce/propuesta/web/propuesta/" + periodo + "/exportacioncomprobantepropuesta",
                        Map.of("codTipoArchivo", TEXTO, "codOrigenEnvio", POR_API));
        String ticket = SesionApiSunat.texto(sesion.leer(respuesta), "numTicket");
        if (ticket == null) {
            throw new IOException("El SIRE no entregó el número de ticket");
        }
        return ticket;
    }

    public Ticket consultar(String ruc, Libro libro, String periodo, String ticket) throws IOException {
        Map<String, String> parametros = new LinkedHashMap<>();
        parametros.put("perIni", periodo);
        parametros.put("perFin", periodo);
        parametros.put("page", "1");
        parametros.put("perPage", "20");
        parametros.put("numTicket", ticket);
        parametros.put("codLibro", libro.codigo);
        parametros.put("codOrigenEnvio", POR_API);
        JsonNode registros = sesion.leer(get(ruc, TICKETS + "/consultaestadotickets", parametros)).get("registros");
        if (registros != null && registros.isArray()) {
            for (JsonNode registro : registros) {
                if (ticket.equals(SesionApiSunat.texto(registro, "numTicket"))) {
                    return ticket(registro);
                }
            }
        }
        // Recién creado puede tardar en aparecer en la lista.
        return new Ticket(false, false, "SUNAT aún no lo registra", null, List.of());
    }

    public byte[] descargar(String ruc, Libro libro, String periodo, String numTicket, Ticket ticket, Archivo archivo) throws IOException {
        Map<String, String> parametros = new LinkedHashMap<>();
        parametros.put("nomArchivoReporte", archivo.nombre());
        // El manual pide devolver el valor recibido aunque sea nulo.
        parametros.put("codTipoArchivoReporte", String.valueOf(archivo.tipo()));
        parametros.put("codLibro", libro.codigo);
        parametros.put("perTributario", periodo);
        parametros.put("codProceso", String.valueOf(ticket.codProceso()));
        parametros.put("numTicket", numTicket);
        return get(ruc, TICKETS + "/archivoreporte", parametros);
    }

    private static Ticket ticket(JsonNode registro) {
        List<Archivo> archivos = new ArrayList<>();
        JsonNode lista = registro.get("archivoReporte");
        if (lista != null && lista.isArray()) {
            for (JsonNode a : lista) {
                String nombre = SesionApiSunat.texto(a, "nomArchivoReporte");
                // SUNAT escribe el campo con errata ("Achivo"); se acepta también bien escrito.
                String tipo = SesionApiSunat.texto(a, "codTipoAchivoReporte");
                if (nombre != null) {
                    archivos.add(new Archivo(nombre, tipo != null ? tipo : SesionApiSunat.texto(a, "codTipoArchivoReporte")));
                }
            }
        }
        String estado = SesionApiSunat.texto(registro, "codEstadoProceso");
        return new Ticket(TERMINADO.equals(estado), CON_ERRORES.equals(estado), SesionApiSunat.texto(registro, "desEstadoProceso"),
                SesionApiSunat.texto(registro, "codProceso"), archivos);
    }

    private byte[] get(String ruc, String ruta, Map<String, String> parametros) throws IOException {
        ApiSunatProperties.Credenciales credenciales = properties.sire();
        Map<String, String> formulario = new LinkedHashMap<>();
        formulario.put("grant_type", "password");
        formulario.put("scope", ALCANCE);
        formulario.put("client_id", credenciales.clientId());
        formulario.put("client_secret", credenciales.clientSecret());
        formulario.put("username", ruc + sunat.usuarioSol());
        formulario.put("password", sunat.claveSol());
        String consulta = parametros.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
        return sesion.pedir(properties.urlSeguridad() + "/clientessol/"
                        + URLEncoder.encode(credenciales.clientId(), StandardCharsets.UTF_8) + "/oauth2/token/", formulario,
                HttpRequest.Builder::GET, URI.create(properties.urlSire() + ruta + "?" + consulta));
    }
}
