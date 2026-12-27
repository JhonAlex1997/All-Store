package com.allstore.api.seguridad.repository;

import com.allstore.api.seguridad.entity.Rol;
import com.allstore.api.seguridad.entity.Usuario;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UsuarioRepository extends JpaRepository<Usuario, Long> {

    Optional<Usuario> findByUsernameIgnoreCase(String username);

    /**
     * Para el ingreso: los intentos sobre un mismo usuario pasan de a uno. Sin el bloqueo, muchas claves enviadas
     * en el mismo instante leían el contador antes de que subiera y se probaban más de las permitidas.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from Usuario u where upper(u.username) = upper(:username)")
    Optional<Usuario> buscarParaIngresar(@Param("username") String username);

    boolean existsByUsernameIgnoreCase(String username);

    List<Usuario> findAllByOrderByUsernameAsc();

    long countByRolAndActivoTrue(Rol rol);
}
