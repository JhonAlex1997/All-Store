package com.allstore.api.contabilidad.service;

import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.facturacion.api.ClienteSire.Libro;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Lee la propuesta del SIRE: texto separado por "|" con los títulos en la primera línea. Las columnas se
 * ubican por su título y no por su posición, porque SUNAT agrega columnas; si falta una que se necesita,
 * se rechaza el archivo en vez de comparar con datos equivocados.
 */
final class PropuestaSire {

    /** Tope de lo que se descomprime, para que un archivo dañado no agote la memoria. */
    private static final int MAXIMO_BYTES = 200 * 1024 * 1024;

    record Linea(String tipo, String serie, String numero, String fecha, String contraparteDocumento, String contraparte,
                 BigDecimal igv, BigDecimal total) {
    }

    private PropuestaSire() {
    }

    static List<Linea> leer(Libro libro, byte[] archivo) {
        List<Linea> lineas = new ArrayList<>();
        for (String texto : textos(archivo)) {
            lineas.addAll(leerTexto(libro, texto));
        }
        return lineas;
    }

    private static List<Linea> leerTexto(Libro libro, String texto) {
        List<String> filas = texto.replace("\uFEFF", "").lines().filter(f -> !f.isBlank()).toList();
        if (filas.isEmpty()) {
            return List.of();
        }
        Map<String, Integer> columnas = new HashMap<>();
        String[] titulos = filas.getFirst().split("\\|", -1);
        for (int i = 0; i < titulos.length; i++) {
            columnas.putIfAbsent(normalizar(titulos[i]), i);
        }
        int tipo = columna(columnas, "tipo cp doc");
        int serie = columna(columnas, "serie del cdp");
        int numero = columna(columnas, "nro cp o doc nro inicial rango");
        int documento = columna(columnas, "nro doc identidad");
        int igv = columna(columnas, libro == Libro.VENTAS ? "igv ipm" : "igv ipm dg");
        int total = columna(columnas, "total cp");
        Integer fecha = columnas.get("fecha de emision");
        Integer nombre = columnas.get("apellidos nombres razon social");

        List<Linea> lineas = new ArrayList<>();
        for (String fila : filas.subList(1, filas.size())) {
            String[] campos = fila.split("\\|", -1);
            if (campos.length <= total) {
                throw noReconocido("una línea tiene menos campos que los títulos");
            }
            lineas.add(new Linea(campos[tipo].trim(), campos[serie].trim(), campos[numero].trim(), opcional(campos, fecha),
                    campos[documento].trim(), opcional(campos, nombre), importe(campos[igv]), importe(campos[total])));
        }
        return lineas;
    }

    private static int columna(Map<String, Integer> columnas, String titulo) {
        Integer posicion = columnas.get(titulo);
        if (posicion == null) {
            throw noReconocido("falta la columna \"" + titulo + "\"");
        }
        return posicion;
    }

    private static String opcional(String[] campos, Integer posicion) {
        return posicion == null || posicion >= campos.length || campos[posicion].isBlank() ? null : campos[posicion].trim();
    }

    private static BigDecimal importe(String valor) {
        try {
            return valor.isBlank() ? BigDecimal.ZERO.setScale(2) : new BigDecimal(valor.trim()).setScale(2, java.math.RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            throw noReconocido("\"" + valor + "\" no es un importe");
        }
    }

    /** "Nro CP o Doc. Nro Inicial (Rango)" → "nro cp o doc nro inicial rango" */
    private static String normalizar(String titulo) {
        return Normalizer.normalize(titulo, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** SUNAT entrega un ZIP con uno o varios textos; si ya viene el texto, se usa tal cual. */
    private static List<String> textos(byte[] archivo) {
        if (archivo.length < 2 || archivo[0] != 'P' || archivo[1] != 'K') {
            return List.of(new String(archivo, StandardCharsets.UTF_8));
        }
        List<String> textos = new ArrayList<>();
        int restante = MAXIMO_BYTES;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archivo))) {
            for (ZipEntry entrada = zip.getNextEntry(); entrada != null; entrada = zip.getNextEntry()) {
                if (entrada.isDirectory()) {
                    continue;
                }
                byte[] contenido = zip.readNBytes(restante);
                restante -= contenido.length;
                if (restante <= 0) {
                    throw noReconocido("es demasiado grande");
                }
                textos.add(new String(contenido, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("La propuesta del SIRE llegó dañada", e);
        }
        return textos;
    }

    private static BusinessException noReconocido(String motivo) {
        return new BusinessException("La propuesta del SIRE no tiene el formato esperado (" + motivo
                + "). Descárgala desde el portal de SUNAT y avisa a soporte");
    }
}
