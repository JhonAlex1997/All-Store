-- Separaciones: el cliente aparta prendas con un adelanto y las recoge después. Las prendas salen del
-- stock disponible al separar (no se venden a otro); el adelanto entra a la caja que lo recibe con un
-- recibo interno, y al entregar se emite la boleta, factura o nota de venta por el total, con el
-- adelanto como parte del pago. Si se anula, las prendas vuelven al stock.
create sequence separacion_numero_seq;

create table separacion (
    id                  bigserial primary key,
    numero              bigint        not null unique default nextval('separacion_numero_seq'),
    establecimiento_id  bigint        not null references establecimiento (id),
    cliente_id          bigint        not null references cliente (id),
    cliente_tipo_documento   varchar(1)   not null,
    cliente_numero_documento varchar(15),
    cliente_nombre      varchar(200)  not null,
    cliente_direccion   varchar(250),
    vendedor_id         bigint        references vendedor (id),
    fecha_emision       timestamptz   not null,
    -- Último día para recoger (inclusive); se puede extender.
    vence               date          not null,
    estado              varchar(10)   not null default 'PENDIENTE' check (estado in ('PENDIENTE', 'ENTREGADA', 'ANULADA')),
    por_mayor           boolean       not null default false,
    por_mayor_manual    boolean       not null default false,
    op_gravadas         numeric(12,2) not null default 0,
    op_exoneradas       numeric(12,2) not null default 0,
    op_inafectas        numeric(12,2) not null default 0,
    total_descuento     numeric(12,2) not null default 0,
    total_igv           numeric(12,2) not null default 0,
    total               numeric(12,2) not null default 0,
    -- Lo abonado menos lo devuelto.
    adelanto            numeric(12,2) not null default 0 check (adelanto >= 0),
    observacion         varchar(500),
    comprobante_id      bigint        references comprobante (id),
    motivo_anulacion    varchar(250),
    clave_idempotencia  varchar(64)   unique,
    version             bigint        not null default 0,
    created_at          timestamptz   not null,
    updated_at          timestamptz   not null,
    created_by          varchar(50),
    updated_by          varchar(50),
    constraint ck_separacion_adelanto check (adelanto <= total)
);
create index ix_separacion_fecha on separacion (fecha_emision);
create index ix_separacion_cliente on separacion (cliente_id);
create index ix_separacion_estado_vence on separacion (estado, vence);

create table separacion_detalle (
    id                  bigserial primary key,
    separacion_id       bigint        not null references separacion (id) on delete cascade,
    item                integer       not null,
    variante_id         bigint        not null references producto_variante (id),
    sku                 varchar(60)   not null,
    descripcion         varchar(250)  not null,
    unidad_medida       varchar(3)    not null,
    tipo_afectacion_igv varchar(2)    not null,
    cantidad            integer       not null check (cantidad > 0),
    precio_unitario     numeric(12,2) not null check (precio_unitario >= 0),
    descuento           numeric(12,2) not null default 0 check (descuento >= 0),
    descuento_campana   numeric(12,2) not null default 0 check (descuento_campana >= 0),
    campana_id          bigint        references campana (id),
    valor_venta         numeric(12,2) not null,
    igv                 numeric(12,2) not null,
    total               numeric(12,2) not null check (total >= 0),
    constraint ux_separacion_detalle_item unique (separacion_id, item)
);

-- Abonos (dinero que entra) y devoluciones del adelanto (al anular), cada uno en la caja donde ocurrió:
-- cuentan en su cuadre por medio de pago.
create table separacion_pago (
    id                  bigserial primary key,
    separacion_id       bigint        not null references separacion (id),
    tipo                varchar(10)   not null check (tipo in ('ABONO', 'DEVOLUCION')),
    caja_sesion_id      bigint        not null references caja_sesion (id),
    metodo              varchar(20)   not null check (metodo in (
                            'EFECTIVO', 'TARJETA_DEBITO', 'TARJETA_CREDITO', 'YAPE', 'PLIN', 'TRANSFERENCIA')),
    monto               numeric(12,2) not null check (monto > 0),
    monto_recibido      numeric(12,2),
    vuelto              numeric(12,2) not null default 0 check (vuelto >= 0),
    referencia          varchar(50),
    clave_idempotencia  varchar(64)   unique,
    created_at          timestamptz   not null,
    updated_at          timestamptz   not null,
    created_by          varchar(50),
    updated_by          varchar(50)
);
create index ix_separacion_pago_separacion on separacion_pago (separacion_id);
create index ix_separacion_pago_caja on separacion_pago (caja_sesion_id);

-- Al entregar, el adelanto va como un pago más del comprobante: no es dinero nuevo (ya entró a la caja
-- con cada abono), así que no cuenta en el efectivo esperado.
alter table comprobante_pago drop constraint comprobante_pago_metodo_check;
alter table comprobante_pago add constraint comprobante_pago_metodo_check check (metodo in (
    'EFECTIVO', 'TARJETA_DEBITO', 'TARJETA_CREDITO', 'YAPE', 'PLIN', 'TRANSFERENCIA', 'ADELANTO'));

alter table movimiento_inventario drop constraint movimiento_inventario_motivo_check;
alter table movimiento_inventario add constraint movimiento_inventario_motivo_check check (motivo in (
    'INVENTARIO_INICIAL', 'AJUSTE_ENTRADA', 'AJUSTE_SALIDA', 'TRASLADO_ENTRADA', 'TRASLADO_SALIDA',
    'VENTA', 'ANULACION_VENTA', 'DEVOLUCION_VENTA', 'ANULACION_DEVOLUCION',
    'COMPRA', 'ANULACION_COMPRA', 'PRODUCCION', 'ANULACION_PRODUCCION', 'SEPARACION', 'LIBERACION_SEPARACION'));
