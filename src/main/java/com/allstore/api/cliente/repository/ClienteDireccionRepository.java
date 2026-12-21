package com.allstore.api.cliente.repository;

import com.allstore.api.cliente.entity.ClienteDireccion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ClienteDireccionRepository extends JpaRepository<ClienteDireccion, Long> {

    List<ClienteDireccion> findByClienteIdAndActivoTrueOrderByNombre(Long clienteId);

    long countByClienteIdAndActivoTrue(Long clienteId);

    boolean existsByClienteIdAndActivoTrueAndNombreIgnoreCaseAndIdNot(Long clienteId, String nombre, Long id);
}
