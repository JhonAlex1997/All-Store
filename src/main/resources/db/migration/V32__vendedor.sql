-- Vendedores: quien atiende al cliente (puede ser distinto de quien cobra en la caja). No necesitan
-- usuario en el sistema. Su comisión es un porcentaje de lo vendido menos las devoluciones.
create table vendedor (
    id                  bigserial primary key,
    nombre              varchar(120)  not null,
    documento           varchar(15),
    porcentaje_comision numeric(5,2)  not null default 0 check (porcentaje_comision between 0 and 100),
    activo              boolean       not null default true,
    version             bigint        not null default 0,
    created_at          timestamptz   not null,
    updated_at          timestamptz   not null,
    created_by          varchar(50),
    updated_by          varchar(50)
);
create unique index ux_vendedor_nombre on vendedor (upper(nombre));

-- Vendedor de la venta; la nota de crédito y la boleta que reemplaza a una nota de venta heredan el
-- del comprobante original (así la devolución descuenta de su comisión).
alter table comprobante add column vendedor_id bigint references vendedor (id);
create index ix_comprobante_vendedor on comprobante (vendedor_id);
