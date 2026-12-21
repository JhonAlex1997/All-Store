-- Direcciones de entrega de un cliente (un mayorista recibe en varios locales). La dirección fiscal
-- sigue en cliente.direccion; estas solo dicen a dónde se lleva la mercadería.
create table cliente_direccion (
    id          bigserial primary key,
    cliente_id  bigint        not null references cliente (id),
    nombre      varchar(60)   not null,
    direccion   varchar(250)  not null,
    ubigeo      varchar(6)    check (ubigeo ~ '^[0-9]{6}$'),
    referencia  varchar(150),
    contacto    varchar(100),
    telefono    varchar(20),
    activo      boolean       not null default true,
    version     bigint        not null default 0,
    created_at  timestamptz   not null,
    updated_at  timestamptz   not null,
    created_by  varchar(50),
    updated_by  varchar(50)
);
create index ix_cliente_direccion_cliente on cliente_direccion (cliente_id);
create unique index ux_cliente_direccion_nombre on cliente_direccion (cliente_id, upper(nombre)) where activo;

-- Dónde se entrega lo vendido: copia de la dirección elegida (como los datos del cliente), para que el
-- comprobante no cambie si luego se edita. La guía de remisión la propone como punto de llegada.
alter table comprobante add column entrega_direccion varchar(250);
alter table comprobante add column entrega_ubigeo varchar(6);

-- Operaciones gratuitas (bonificaciones): la línea va a valor referencial con total cero. Este es el
-- valor de venta referencial (sin IGV) de esas líneas, que SUNAT recibe en el tributo 9996.
alter table comprobante add column op_gratuitas numeric(12,2) not null default 0;
