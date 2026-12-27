package com.allstore.api.respaldo;

import com.allstore.api.alerta.dto.Alerta;
import com.allstore.api.alerta.dto.Alerta.Nivel;
import com.allstore.api.alerta.dto.Alerta.Tipo;
import com.allstore.api.alerta.service.FuenteAlertas;
import com.allstore.api.config.JpaAuditingConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Una copia de seguridad que falla en silencio es como no tenerla: se avisa hasta que una salga bien. */
@Component
@RequiredArgsConstructor
class AlertasRespaldo implements FuenteAlertas {

    private final RespaldoService respaldos;

    @Override
    public List<Alerta> alertas() {
        return Stream.of(
                respaldos.error().map(e -> Alerta.general(Nivel.CRITICA, Tipo.RESPALDO,
                        "La última copia de seguridad falló y se volverá a intentar. " + e)),
                respaldos.errorSegundaCarpeta().map(e -> Alerta.general(Nivel.ADVERTENCIA, Tipo.RESPALDO,
                        "La copia de seguridad quedó solo en el servidor. " + e)),
                respaldos.errorSubida(LocalDateTime.now(JpaAuditingConfig.ZONA_LIMA)).map(e -> Alerta.general(Nivel.CRITICA, Tipo.RESPALDO,
                        e + ": si el servidor se pierde, se pierden también las copias"))
        ).flatMap(Optional::stream).toList();
    }
}
