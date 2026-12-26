package com.allstore.api.facturacion.api;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Consulta integrada de validez de comprobantes de SUNAT: dice si una factura o boleta existe con ese
 * emisor, número, fecha e importe, y cómo están el RUC y el domicilio fiscal de quien la emitió.
 */
@Component
public class ClienteValidez {

    private static final String ALCANCE = "https://api.sunat.gob.pe/v1/contribuyente/contribuyentes";
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final ApiSunatProperties properties;
    private final JsonMapper json;
    private final SesionApiSunat sesion;

    public ClienteValidez(ApiSunatProperties properties, JsonMapper json) {
        this.properties = properties;
        this.json = json;
        this.sesion = new SesionApiSunat(json, "la consulta de validez de SUNAT");
    }

    /**
     * @param estado        0 no existe, 1 aceptado, 2 anulado, 3 autorizado, 4 no autorizado
     * @param contribuyente estado del RUC del emisor (00 = activo); null si SUNAT no lo informa
     * @param domicilio     condición de su domicilio fiscal (00 = habido); null si SUNAT no lo informa
     */
    public record Resultado(String estado, String contribuyente, String domicilio, List<String> observaciones) {
    }

    public boolean configurado() {
        return properties.validezConfigurada();
    }

    public Resultado consultar(String rucConsultante, String rucEmisor, String tipo, String serie, String numero,
                               LocalDate fechaEmision, BigDecimal total) throws IOException {
        ApiSunatProperties.Credenciales credenciales = properties.validez();
        Map<String, String> formulario = new LinkedHashMap<>();
        formulario.put("grant_type", "client_credentials");
        formulario.put("scope", ALCANCE);
        formulario.put("client_id", credenciales.clientId());
        formulario.put("client_secret", credenciales.clientSecret());

        Map<String, String> consulta = new LinkedHashMap<>();
        consulta.put("numRuc", rucEmisor);
        consulta.put("codComp", tipo);
        consulta.put("numeroSerie", serie);
        consulta.put("numero", numero);
        consulta.put("fechaEmision", FECHA.format(fechaEmision));
        consulta.put("monto", total.setScale(2, RoundingMode.HALF_UP).toPlainString());
        String cuerpo = json.writeValueAsString(consulta);

        JsonNode respuesta = sesion.leer(sesion.pedir(properties.urlSeguridad() + "/clientesextranet/"
                        + URLEncoder.encode(credenciales.clientId(), StandardCharsets.UTF_8) + "/oauth2/token/", formulario,
                p -> p.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(cuerpo)),
                URI.create(properties.urlValidez() + "/contribuyente/contribuyentes/" + rucConsultante + "/validarcomprobante")));
        JsonNode datos = respuesta.get("data");
        String estado = SesionApiSunat.texto(datos, "estadoCp");
        JsonNode exito = respuesta.get("success");
        if (estado == null || exito != null && !exito.asBoolean(false)) {
            String mensaje = SesionApiSunat.texto(respuesta, "message");
            throw new IOException("SUNAT no respondió la consulta de validez" + (mensaje == null ? "" : ": " + mensaje));
        }
        return new Resultado(estado, codigo(datos, "estadoRuc"), codigo(datos, "condDomiRuc"), observaciones(datos));
    }

    private static String codigo(JsonNode datos, String campo) {
        String valor = SesionApiSunat.texto(datos, campo);
        return valor == null || valor.isBlank() || valor.trim().length() > 2 ? null : valor.trim();
    }

    /** El manual lo escribe con mayúscula y las respuestas llegan en minúscula: se aceptan ambas. */
    private static List<String> observaciones(JsonNode datos) {
        JsonNode nodo = datos.has("observaciones") ? datos.get("observaciones") : datos.get("Observaciones");
        List<String> textos = new ArrayList<>();
        if (nodo != null && nodo.isArray()) {
            nodo.forEach(o -> textos.add(o.asString()));
        } else if (nodo != null && !nodo.isNull() && !nodo.asString().isBlank()) {
            textos.add(nodo.asString());
        }
        return textos;
    }
}
