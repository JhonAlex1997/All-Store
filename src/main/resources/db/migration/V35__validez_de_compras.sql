-- Lo que respondió SUNAT al consultar la validez de la factura o boleta del proveedor.
-- Vacío = todavía no se consulta.
alter table compra
    add column validez_estado        varchar(20),
    add column validez_contribuyente varchar(2),
    add column validez_domicilio     varchar(2),
    add column validez_observaciones varchar(500),
    add column validez_fecha         timestamptz;
