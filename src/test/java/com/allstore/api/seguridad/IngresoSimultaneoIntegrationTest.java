package com.allstore.api.seguridad;

import com.allstore.api.common.exception.AutenticacionException;
import com.allstore.api.seguridad.dto.LoginRequest;
import com.allstore.api.seguridad.entity.Rol;
import com.allstore.api.seguridad.entity.Usuario;
import com.allstore.api.seguridad.repository.UsuarioRepository;
import com.allstore.api.seguridad.service.AuthService;
import com.allstore.api.seguridad.service.UsuarioService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Muchas claves contra un usuario en el mismo instante: el bloqueo debe saltar al quinto fallo, no después de
 * haber probado decenas. Sin @Transactional: cada intento va en su propia transacción, como un ataque real.
 */
@SpringBootTest
class IngresoSimultaneoIntegrationTest {

    @Autowired private AuthService authService;
    @Autowired private UsuarioService usuarioService;
    @Autowired private UsuarioRepository usuarioRepository;

    @Test
    void lasClavesEnviadasALaVezNoPasanDelMaximoDeIntentos() throws Exception {
        String username = "t_rafaga_" + ThreadLocalRandom.current().nextInt(1_000_000);
        Usuario usuario = usuarioService.registrar(username, "Prueba de ráfaga", Rol.CAJERO, "Prueba2026x", false);
        try (var hilos = Executors.newFixedThreadPool(8)) {
            CountDownLatch salida = new CountDownLatch(1);
            List<Future<String>> intentos = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                String clave = "Mala-clave-" + i;
                intentos.add(hilos.submit(() -> {
                    salida.await();
                    try {
                        authService.login(new LoginRequest(username, clave));
                        return "entró";
                    } catch (AutenticacionException e) {
                        return e.getMessage();
                    }
                }));
            }
            salida.countDown();
            List<String> respuestas = new ArrayList<>();
            for (Future<String> intento : intentos) {
                respuestas.add(intento.get(30, TimeUnit.SECONDS));
            }
            // El quinto fallo ya responde «bloqueado».
            assertThat(respuestas).filteredOn(r -> r.contains("incorrectos")).hasSize(Usuario.MAX_INTENTOS_FALLIDOS - 1);
            assertThat(respuestas).filteredOn(r -> r.contains("bloqueado")).hasSize(24 - Usuario.MAX_INTENTOS_FALLIDOS + 1);
        } finally {
            usuarioRepository.deleteById(usuario.getId());
        }
    }
}
