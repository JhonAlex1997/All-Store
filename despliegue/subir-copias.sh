#!/usr/bin/env bash
# Deja la nube igual que la carpeta de copias. Lo ejecuta allstore-copias.timer cada hora.
set -euo pipefail
# shellcheck source=despliegue/comun.sh
. "$(dirname "$0")/comun.sh"

[ -f "$RCLONE_CONF" ] || fallar "falta conectar la nube: sudo bash $APP/bin/conectar-nube.sh drive"
if ! compgen -G "$COPIAS/${BASE}_*.dump" >/dev/null; then
    echo "Todavía no hay copias que subir."
    exit 0
fi
inicio=$(date +%s)
# La nube sigue la misma retención que el servidor, pero nunca borra más de 10 de golpe: si alguien
# vacía la carpeta del servidor, las de la nube se salvan y sale la alerta.
rclone --config "$RCLONE_CONF" sync "$COPIAS" copias:AllStore --include "/${BASE}_*.dump" --max-delete 10 --retries 3
# Con la hora en que empezó: una copia hecha durante la subida cuenta como pendiente.
touch -d "@$inicio" "$MARCA"
echo "Copias al día en la nube."
