package com.allstore.api.separacion.repository;

import com.allstore.api.separacion.entity.SeparacionPago;
import com.allstore.api.venta.entity.MetodoPago;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface SeparacionPagoRepository extends JpaRepository<SeparacionPago, Long> {

    Optional<SeparacionPago> findByClaveIdempotencia(String clave);

    interface PorMetodo {
        MetodoPago getMetodo();

        BigDecimal getMonto();
    }

    /** Para el cuadre de una caja: abonos menos devoluciones de adelantos, por medio de pago. */
    @Query("""
            select p.metodo as metodo,
                   sum(case when p.tipo = com.allstore.api.separacion.entity.SeparacionPago.Tipo.ABONO then p.monto
                            else -p.monto end) as monto
            from SeparacionPago p where p.cajaSesion.id = :cajaId
            group by p.metodo
            """)
    List<PorMetodo> netoPorMetodo(@Param("cajaId") Long cajaId);
}
