#!/usr/bin/env bash
# Reemplaza la base por una copia de seguridad. La base actual no se borra: queda con otro nombre.
#   sudo bash restaurar.sh /var/lib/allstore/respaldos/allstore_AAAAMMDD-HHMMSS.dump
set -euo pipefail
# shellcheck source=despliegue/comun.sh
. "$(dirname "$0")/comun.sh"
exigir_root
COPIA=${1:-}
[ -f "$COPIA" ] || fallar "indica el archivo de la copia (.dump)"
"$PG_BIN/pg_restore" --file=/dev/null "$COPIA" || fallar "la copia está dañada"

if [ "${2:-}" != --si ]; then
    echo "Todo lo registrado después de esa copia dejará de verse, también ventas ya enviadas a SUNAT."
    read -rp "Escribe RESTAURAR para continuar: " respuesta
    [ "$respuesta" = RESTAURAR ] || fallar "cancelado; no se cambió nada"
fi

PUERTO=$(puerto_pg)
NUEVA=${BASE}_restaurando
GUARDADA=${BASE}_antes_$(date +%Y%m%d_%H%M%S)
decir "Cargando la copia en una base aparte"
sql -c "drop database if exists $NUEVA with (force)"
como_postgres createdb -p "$PUERTO" -O allstore -E UTF8 -T template0 "$NUEVA"
# Con el usuario de la aplicación, para que las tablas sean suyas.
PGPASSWORD=$(sed -n 's/^DB_PASSWORD=//p' "$CONFIG/.env") "$PG_BIN/pg_restore" --exit-on-error --no-owner \
    -h 127.0.0.1 -p "$PUERTO" -U allstore -d "$NUEVA" "$COPIA" \
    || { sql -c "drop database if exists $NUEVA with (force)"; fallar "no se pudo cargar la copia; el sistema sigue como estaba"; }

decir "Cambio de base (unos segundos sin sistema)"
systemctl stop allstore
sql -c "alter database $BASE rename to $GUARDADA" || { systemctl start allstore; fallar "la base está en uso por otro programa; no se cambió nada"; }
sql -c "alter database $NUEVA rename to $BASE"
systemctl start allstore || true
if ! esperar_arranque; then
    mostrar_log
    systemctl stop allstore || true
    sql -c "alter database $BASE rename to $NUEVA"
    sql -c "alter database $GUARDADA rename to $BASE"
    systemctl start allstore || true
    fallar "el sistema no arrancó con la copia (motivo arriba). Se volvió a la base que había"
fi
decir "Restaurado. La base anterior quedó guardada como $GUARDADA"
echo "Cuando compruebes que todo está bien, puedes borrarla:  sudo -u postgres dropdb -p $PUERTO $GUARDADA"
