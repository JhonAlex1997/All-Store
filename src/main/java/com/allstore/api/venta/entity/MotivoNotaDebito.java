package com.allstore.api.venta.entity;

import java.util.Arrays;

/**
 * Motivos de nota de débito del Catálogo 10 de SUNAT que aplican a la tienda. Ninguno mueve
 * mercadería: la nota aumenta lo que el cliente paga por un comprobante ya emitido.
 *
 * <p>Las penalidades tienen su propio código (13) desde el 1 de enero de 2027 y son siempre operaciones
 * inafectas del IGV; antes iban con el 03 "Penalidades / otros conceptos", que pasa a "Otros conceptos".
 * Las notas de penalidad emitidas antes con el 03 se leen como "Otros conceptos".
 */
public enum MotivoNotaDebito {

    INTERESES_MORA("01", "Intereses por mora"),
    AUMENTO_VALOR("02", "Aumento en el valor"),
    OTROS_CONCEPTOS("03", "Otros conceptos"),
    PENALIDADES("13", "Penalidades");

    private final String codigo;
    private final String descripcion;

    MotivoNotaDebito(String codigo, String descripcion) {
        this.codigo = codigo;
        this.descripcion = descripcion;
    }

    public String getCodigo() {
        return codigo;
    }

    public String getDescripcion() {
        return descripcion;
    }

    public static MotivoNotaDebito desdeCodigo(String codigo) {
        return Arrays.stream(values()).filter(m -> m.codigo.equals(codigo)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Motivo de nota de débito desconocido: " + codigo));
    }
}
