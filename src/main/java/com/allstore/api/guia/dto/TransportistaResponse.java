package com.allstore.api.guia.dto;

/**
 * Empresa de transporte hallada por su RUC, para llenar la guía.
 *
 * @param registroMtc solo si ya se usó en una guía anterior: el padrón de SUNAT no lo trae
 * @param estado      ACTIVO, BAJA DE OFICIO...; null si no se consultó a SUNAT
 * @param condicion   HABIDO, NO HABIDO...; null si no se consultó a SUNAT
 * @param fuente      GUIA_ANTERIOR, REGISTRADO (es un cliente) o SUNAT
 */
public record TransportistaResponse(String ruc, String razonSocial, String registroMtc, String estado, String condicion,
                                    String fuente) {
}
