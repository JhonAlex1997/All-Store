package com.allstore.api.compra.dto;

import java.util.List;

/**
 * Resultado de consultar en SUNAT las facturas y boletas de compra de un mes.
 *
 * @param consultados cuántas se consultaron ahora (las que ya estaban conformes no se repiten)
 * @param conformes   cuántas del mes están conformes, contando las de antes
 * @param observados  las que no: hay que revisarlas antes de usar su crédito fiscal
 * @param error       por qué se cortó la consulta; null si se completó
 */
public record ValidezPeriodoResponse(int consultados, int conformes, List<CompraResponse> observados, String error) {
}
