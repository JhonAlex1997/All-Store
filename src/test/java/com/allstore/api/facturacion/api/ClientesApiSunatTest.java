package com.allstore.api.facturacion.api;

import com.allstore.api.facturacion.api.ApiSunatProperties.Credenciales;
import com.allstore.api.facturacion.api.ClienteSire.Libro;
import com.allstore.api.facturacion.config.EntornoSunat;
import com.allstore.api.facturacion.config.SunatProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Consulta de validez y SIRE contra un servidor local que imita a SUNAT (no hay entorno de pruebas para
 * ninguno): token, forma de cada petición y lectura de las respuestas.
 */
class ClientesApiSunatTest {

    private static final String LIBROS = "/sire/contribuyente/migeigv/libros";

    private final JsonMapper json = JsonMapper.builder().build();
    private HttpServer servidor;
    private ClienteValidez validez;
    private ClienteSire sire;

    private final List<Map<String, String>> tokensPedidos = new ArrayList<>();
    private final List<String> peticiones = new ArrayList<>();
    private String ultimoCuerpo;
    private String ultimaAutorizacion;
    private int rechazosPorToken;
    private int estadoHttp = 200;
    private String respuesta = "{}";

    @BeforeEach
    void levantarSunatSimulada() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/seguridad/", this::token);
        servidor.createContext("/", this::api);
        servidor.start();
        String base = "http://127.0.0.1:" + servidor.getAddress().getPort();
        ApiSunatProperties propiedades = new ApiSunatProperties(new Credenciales("id-validez", "s3creto"),
                new Credenciales("id-sire", "s3creto"), base + "/seguridad", base + "/validez", base + "/sire");
        validez = new ClienteValidez(propiedades, json);
        sire = new ClienteSire(propiedades, new SunatProperties(true, EntornoSunat.BETA, null, null, "MODDATOS", "moddatos", null,
                null, 30000, 8, null), json);
    }

    @AfterEach
    void apagar() {
        servidor.stop(0);
    }

    @Test
    void consultaLaValidezConLosDatosDelComprobante() throws Exception {
        respuesta = """
                {"success":true,"message":"Operation Success! ","data":{"estadoCp":"1","estadoRuc":"00","condDomiRuc":"12",
                 "observaciones":["- El comprobante consta en los registros"]}}""";

        ClienteValidez.Resultado r = consultarFactura();

        assertThat(r).isEqualTo(new ClienteValidez.Resultado("1", "00", "12", List.of("- El comprobante consta en los registros")));
        assertThat(peticiones).containsExactly("POST /validez/contribuyente/contribuyentes/20000000001/validarcomprobante");
        assertThat(ultimaAutorizacion).isEqualTo("Bearer token-1");
        JsonNode cuerpo = json.readTree(ultimoCuerpo);
        assertThat(cuerpo.get("numRuc").asString()).isEqualTo("20100047218");
        assertThat(cuerpo.get("codComp").asString()).isEqualTo("01");
        assertThat(cuerpo.get("numeroSerie").asString()).isEqualTo("F001");
        assertThat(cuerpo.get("numero").asString()).isEqualTo("123");
        assertThat(cuerpo.get("fechaEmision").asString()).isEqualTo("05/11/2026");
        assertThat(cuerpo.get("monto").asString()).isEqualTo("118.00");
        assertThat(tokensPedidos).singleElement().satisfies(t -> assertThat(t).containsEntry("ruta", "/seguridad/clientesextranet/id-validez/oauth2/token/")
                .containsEntry("grant_type", "client_credentials").containsEntry("scope", "https://api.sunat.gob.pe/v1/contribuyente/contribuyentes")
                .containsEntry("client_id", "id-validez").containsEntry("client_secret", "s3creto"));
    }

    @Test
    void reutilizaElTokenYLoRenuevaSiSunatLoRechaza() throws Exception {
        respuesta = "{\"success\":true,\"data\":{\"estadoCp\":\"0\"}}";
        assertThat(consultarFactura()).isEqualTo(new ClienteValidez.Resultado("0", null, null, List.of()));
        consultarFactura();
        assertThat(tokensPedidos).hasSize(1);

        rechazosPorToken = 1;
        consultarFactura();
        assertThat(tokensPedidos).hasSize(2);
        assertThat(ultimaAutorizacion).isEqualTo("Bearer token-2");
    }

    @Test
    void explicaElMotivoCuandoSunatNoResponde() {
        respuesta = "{\"success\":false,\"message\":\"Datos incorrectos\"}";
        assertThatThrownBy(this::consultarFactura).isInstanceOf(IOException.class).hasMessageContaining("Datos incorrectos");
        estadoHttp = 422;
        respuesta = "{\"cod\":\"422\",\"msg\":\"Unprocessable\",\"errors\":[{\"cod\":\"1070\",\"msg\":\"Periodo no habilitado\"}]}";
        assertThatThrownBy(() -> sire.pedirPropuesta("20000000001", Libro.VENTAS, "202611"))
                .hasMessage("el SIRE de SUNAT respondió HTTP 422: Unprocessable | 1070 Periodo no habilitado");
        servidor.stop(0);
        assertThatThrownBy(this::consultarFactura).isInstanceOf(IOException.class).hasMessageContaining("No hay conexión");
    }

    @Test
    void pideLaPropuestaDelSireConsultaElTicketYDescargaElArchivo() throws Exception {
        respuesta = "{\"numTicket\":\"20260300000001\"}";
        assertThat(sire.pedirPropuesta("20000000001", Libro.VENTAS, "202611")).isEqualTo("20260300000001");
        assertThat(sire.pedirPropuesta("20000000001", Libro.COMPRAS, "202611")).isEqualTo("20260300000001");
        assertThat(peticiones.get(0)).isEqualTo("GET " + LIBROS + "/rvie/propuesta/web/propuesta/202611/exportapropuesta?codTipoArchivo=0");
        assertThat(peticiones.get(1)).startsWith("GET " + LIBROS + "/rce/propuesta/web/propuesta/202611/exportacioncomprobantepropuesta?")
                .contains("codTipoArchivo=0", "codOrigenEnvio=2");
        assertThat(tokensPedidos).singleElement().satisfies(t -> assertThat(t).containsEntry("ruta", "/seguridad/clientessol/id-sire/oauth2/token/")
                .containsEntry("grant_type", "password").containsEntry("scope", "https://api-sire.sunat.gob.pe")
                .containsEntry("username", "20000000001MODDATOS").containsEntry("password", "moddatos"));

        respuesta = "{\"registros\":[]}";
        assertThat(sire.consultar("20000000001", Libro.COMPRAS, "202611", "20260300000001").terminado()).isFalse();
        respuesta = """
                {"registros":[{"numTicket":"otro","codEstadoProceso":"03"},{"numTicket":"20260300000001","codEstadoProceso":"06",
                 "desEstadoProceso":"Terminado","codProceso":"10","archivoReporte":[{"codTipoAchivoReporte":null,"nomArchivoReporte":"LE 1.zip"}]}]}""";
        ClienteSire.Ticket ticket = sire.consultar("20000000001", Libro.COMPRAS, "202611", "20260300000001");
        assertThat(ticket).isEqualTo(new ClienteSire.Ticket(true, false, "Terminado", "10", List.of(new ClienteSire.Archivo("LE 1.zip", null))));
        assertThat(peticiones.getLast()).startsWith("GET " + LIBROS + "/rvierce/gestionprocesosmasivos/web/masivo/consultaestadotickets?")
                .contains("perIni=202611", "perFin=202611", "page=1", "perPage=20", "numTicket=20260300000001", "codLibro=080000", "codOrigenEnvio=2");

        respuesta = "contenido";
        assertThat(sire.descargar("20000000001", Libro.COMPRAS, "202611", "20260300000001", ticket, ticket.archivos().getFirst()))
                .asString(StandardCharsets.UTF_8).isEqualTo("contenido");
        assertThat(peticiones.getLast()).startsWith("GET " + LIBROS + "/rvierce/gestionprocesosmasivos/web/masivo/archivoreporte?")
                .contains("nomArchivoReporte=LE+1.zip", "codTipoArchivoReporte=null", "codLibro=080000", "perTributario=202611", "codProceso=10",
                        "numTicket=20260300000001");
    }

    @Test
    void sinCredencialesNoEstaConfigurado() {
        ApiSunatProperties vacias = new ApiSunatProperties(new Credenciales("", ""), null, "x", "x", "x");
        assertThat(new ClienteValidez(vacias, json).configurado()).isFalse();
        assertThat(vacias.sireConfigurado()).isFalse();
        assertThat(validez.configurado()).isTrue();
        assertThat(sire.configurado()).isTrue();
    }

    private ClienteValidez.Resultado consultarFactura() throws IOException {
        return validez.consultar("20000000001", "20100047218", "01", "F001", "123", LocalDate.of(2026, 11, 5), new BigDecimal("118"));
    }

    private void token(HttpExchange e) throws IOException {
        String cuerpo = new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, String> formulario = Stream.of(cuerpo.split("&")).map(p -> p.split("=", 2))
                .collect(Collectors.toMap(p -> p[0], p -> URLDecoder.decode(p[1], StandardCharsets.UTF_8)));
        formulario.put("ruta", e.getRequestURI().getPath());
        tokensPedidos.add(formulario);
        responder(e, 200, "{\"access_token\":\"token-" + tokensPedidos.size() + "\",\"token_type\":\"JWT\",\"expires_in\":3600}");
    }

    private void api(HttpExchange e) throws IOException {
        peticiones.add(e.getRequestMethod() + " " + e.getRequestURI());
        ultimaAutorizacion = e.getRequestHeaders().getFirst("Authorization");
        ultimoCuerpo = new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (rechazosPorToken > 0) {
            rechazosPorToken--;
            responder(e, 401, "{}");
        } else {
            responder(e, estadoHttp, respuesta);
        }
    }

    private static void responder(HttpExchange e, int estado, String cuerpo) throws IOException {
        byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
        e.sendResponseHeaders(estado, bytes.length);
        e.getResponseBody().write(bytes);
        e.close();
    }
}
