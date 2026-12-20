package com.allstore.api.separacion.repository;

import com.allstore.api.separacion.entity.Separacion;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;

public interface SeparacionRepository extends JpaRepository<Separacion, Long> {

    /**
     * @param estado   PENDIENTE, ENTREGADA o ANULADA; null = todas
     * @param vencidas con PENDIENTE: true = solo vencidas, false = solo en plazo; null = ambas
     * @param patron   nombre o documento del cliente en mayúsculas con %, o null
     * @param numero   número de la separación (12 o SP01-12), o null
     */
    @Query("""
            select s from Separacion s
            where (:establecimientoId is null or s.establecimiento.id = :establecimientoId)
              and (:estado is null or s.estado = :estado)
              and (:vencidas is null
                   or (:vencidas = true and s.vence < :hoy)
                   or (:vencidas = false and s.vence >= :hoy))
              and (:patron is null or upper(s.clienteNombre) like :patron or s.clienteNumeroDocumento like :patron
                   or s.numero = :numero)
            """)
    Page<Separacion> buscar(@Param("establecimientoId") Long establecimientoId,
                            @Param("estado") Separacion.Estado estado, @Param("vencidas") Boolean vencidas,
                            @Param("hoy") LocalDate hoy, @Param("patron") String patron, @Param("numero") Long numero,
                            Pageable pageable);

    /** Al abonar, entregar o anular: dos cajas no pueden tocarla a la vez. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Separacion s where s.id = :id")
    Optional<Separacion> bloquear(@Param("id") Long id);

    Optional<Separacion> findByClaveIdempotencia(String clave);

    /** Pendientes con el plazo vencido (para la alerta). */
    long countByEstadoAndVenceBefore(Separacion.Estado estado, LocalDate hoy);
}
