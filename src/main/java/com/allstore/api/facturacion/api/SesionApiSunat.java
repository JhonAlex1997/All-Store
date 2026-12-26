package com.allstore.api.facturacion.api;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Llamadas a una API de SUNAT con token OAuth2: lo pide, lo reutiliza hasta que vence y lo renueva si lo rechazan. */
final class SesionApiSunat {

    /** Margen para renovar el token antes de que venza. */
    private static final Duration MARGEN_TOKEN = Duration.ofMinutes(2);

    private record Token(String valor, Instant vence) {
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final JsonMapper json;
    private final String servicio;
    private Token token;

    /** @param servicio cómo nombrarlo en los mensajes de error */
    SesionApiSunat(JsonMapper json, String servicio) {
        this.json = json;
        this.servicio = servicio;
    }

    /**
     * Envía la petición con el token vigente; si SUNAT lo rechaza (401), lo renueva y reintenta una vez.
     *
     * @param urlToken   de dónde sale el token
     * @param formulario lo que se envía para pedirlo (lleva secretos: nunca va a los mensajes de error)
     * @return la respuesta 200; cualquier otra es un error con el motivo que dio SUNAT
     */
    byte[] pedir(String urlToken, Map<String, String> formulario, Function<HttpRequest.Builder, HttpRequest.Builder> peticion,
                 URI direccion) throws IOException {
        HttpResponse<byte[]> respuesta = conToken(token(urlToken, formulario, false), direccion, peticion);
        if (respuesta.statusCode() == 401) {
            respuesta = conToken(token(urlToken, formulario, true), direccion, peticion);
        }
        if (respuesta.statusCode() != 200) {
            throw new IOException(servicio + " respondió HTTP " + respuesta.statusCode() + motivo(respuesta.body()));
        }
        return respuesta.body();
    }

    JsonNode leer(byte[] cuerpo) throws IOException {
        try {
            return json.readTree(cuerpo);
        } catch (RuntimeException e) {
            throw new IOException(servicio + " respondió algo que no se reconoce: " + recortar(cuerpo), e);
        }
    }

    static String texto(JsonNode nodo, String campo) {
        JsonNode valor = nodo == null ? null : nodo.get(campo);
        return valor == null || valor.isNull() ? null : valor.asString();
    }

    private HttpResponse<byte[]> conToken(String valor, URI direccion, Function<HttpRequest.Builder, HttpRequest.Builder> peticion)
            throws IOException {
        return llamar(peticion.apply(HttpRequest.newBuilder(direccion).timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + valor).header("Accept", "application/json")).build());
    }

    private synchronized String token(String url, Map<String, String> formulario, boolean renovar) throws IOException {
        if (!renovar && token != null && Instant.now().isBefore(token.vence())) {
            return token.valor();
        }
        String cuerpo = formulario.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpResponse<byte[]> respuesta = llamar(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo)).build());
        if (respuesta.statusCode() != 200) {
            throw new IOException("SUNAT no aceptó las credenciales de " + servicio + " (HTTP " + respuesta.statusCode() + ")"
                    + motivo(respuesta.body()));
        }
        JsonNode datos = leer(respuesta.body());
        String valor = texto(datos, "access_token");
        if (valor == null) {
            throw new IOException("SUNAT no entregó el token de " + servicio);
        }
        long segundos = datos.has("expires_in") ? datos.get("expires_in").asLong(3600) : 3600;
        token = new Token(valor, Instant.now().plusSeconds(segundos).minus(MARGEN_TOKEN));
        return valor;
    }

    private HttpResponse<byte[]> llamar(HttpRequest peticion) throws IOException {
        try {
            return http.send(peticion, HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Consulta interrumpida", e);
        } catch (IOException e) {
            // El de Java suele venir sin mensaje cuando no hay conexión.
            throw new IOException("No hay conexión con " + servicio + (e.getMessage() == null ? "" : ": " + e.getMessage()), e);
        }
    }

    /** Las API de SUNAT explican el error de varias formas: {msg, errors:[{cod, msg}]}, {message} o {error_description}. */
    private String motivo(byte[] cuerpo) {
        JsonNode datos;
        try {
            datos = json.readTree(cuerpo);
        } catch (RuntimeException e) {
            return "";
        }
        StringBuilder motivo = new StringBuilder();
        for (String campo : new String[]{"msg", "message", "error_description", "error"}) {
            String valor = texto(datos, campo);
            if (valor != null && !valor.isBlank()) {
                motivo.append(": ").append(valor);
                break;
            }
        }
        JsonNode errores = datos == null ? null : datos.get("errors");
        if (errores != null && errores.isArray()) {
            for (JsonNode e : errores) {
                motivo.append(motivo.isEmpty() ? ": " : " | ").append(texto(e, "cod")).append(" ").append(texto(e, "msg"));
            }
        }
        return motivo.length() > 400 ? motivo.substring(0, 400) + "…" : motivo.toString();
    }

    private static String recortar(byte[] cuerpo) {
        String texto = new String(cuerpo, StandardCharsets.UTF_8);
        return texto.substring(0, Math.min(200, texto.length()));
    }
}
