#!/usr/bin/env bash
# Instala una versión nueva: copia la base, cambia de versión y, si no arranca, vuelve a la anterior.
# Se ejecuta desde la carpeta del paquete nuevo:  sudo bash actualizar.sh
set -euo pipefail
AQUI=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=despliegue/comun.sh
. "$AQUI/comun.sh"
exigir_root
[ -e "$APP/actual" ] && [ -f "$CONFIG/.env" ] || fallar "AllStore no está instalado; usa instalar.sh"
[ -f "$AQUI/VERSION" ] || fallar "ejecútalo desde la carpeta del paquete nuevo"

ANTERIOR=$(readlink -f "$APP/actual")
NUEVA=$APP/versiones/$(cat "$AQUI/VERSION")
[ "$ANTERIOR" != "$NUEVA" ] || fallar "esa versión ya está en uso"

decir "Copia de la base antes de actualizar"
COPIA=$ANTES/${BASE}_$(date +%Y%m%d-%H%M%S).dump
# La escribe root: postgres no entra a esa carpeta.
como_postgres "$PG_BIN/pg_dump" -p "$(puerto_pg)" -Fc --no-owner --no-privileges "$BASE" > "$COPIA"
"$PG_BIN/pg_restore" --file=/dev/null "$COPIA"
echo "$COPIA"

decir "Cambio de versión (unos segundos sin sistema)"
instalar_version "$AQUI"
systemctl stop allstore
usar_version "$NUEVA"
systemctl start allstore || true
if ! esperar_arranque; then
    mostrar_log
    systemctl stop allstore || true
    usar_version "$ANTERIOR"
    systemctl start allstore || true
    if esperar_arranque; then
        fallar "la versión nueva no arrancó (motivo arriba). Se volvió a la anterior y el sistema está funcionando"
    fi
    fallar "ni la versión nueva ni la anterior arrancan. Restaura la base: sudo bash $APP/bin/restaurar.sh $COPIA"
fi

# Quedan las 5 últimas copias y, además de la actual y la anterior, ninguna versión.
find "$ANTES" -maxdepth 1 -name "${BASE}_*.dump" -printf '%f\n' | sort -r | tail -n +6 | while read -r copia; do
    rm -f "${ANTES:?}/${copia:?}"
done
for carpeta in "$APP"/versiones/*/; do
    version=$(basename "$carpeta")
    if [ "$APP/versiones/$version" != "$NUEVA" ] && [ "$APP/versiones/$version" != "$ANTERIOR" ]; then
        rm -rf "${APP:?}/versiones/${version:?}"
    fi
done
decir "Actualizado a $(cat "$APP/actual/VERSION")"
