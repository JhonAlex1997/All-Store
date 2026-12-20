package com.allstore.api.venta.entity;

public enum MetodoPago {
    EFECTIVO,
    TARJETA_DEBITO,
    TARJETA_CREDITO,
    YAPE,
    PLIN,
    TRANSFERENCIA,
    /**
     * Solo lo pone el sistema al entregar una separación: lo que el cliente ya abonó. No es dinero nuevo
     * (entró a la caja con cada abono), así que no cuenta en el efectivo esperado.
     */
    ADELANTO;

    /** Los medios con que el cliente paga o se le devuelve dinero (ADELANTO no se elige). */
    public boolean esDinero() {
        return this != ADELANTO;
    }
}
