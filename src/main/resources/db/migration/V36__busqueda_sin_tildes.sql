-- La caja busca el nombre del modelo sin distinguir tildes ("clasico" encuentra "Clásico").
-- La expresión debe ser la misma que usa ProductoVarianteRepository.buscarParaVenta.
create index ix_producto_nombre_sin_tildes_trgm on producto
    using gin (translate(upper(nombre), 'ÁÉÍÓÚÜÑáéíóúüñ', 'AEIOUUNAEIOUUN') gin_trgm_ops);
