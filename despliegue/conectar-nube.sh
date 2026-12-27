#!/usr/bin/env bash
# Conecta Google Drive u OneDrive para guardar ahí las copias de seguridad.
#   sudo bash conectar-nube.sh drive|onedrive
# Entra al servidor con este túnel, para que el permiso se dé en el navegador de tu PC:
#   ssh -L 53682:localhost:53682 root@SERVIDOR
set -euo pipefail
# shellcheck source=despliegue/comun.sh
. "$(dirname "$0")/comun.sh"
exigir_root

rclone_app() { (cd "$DATOS" && runuser -u allstore -- rclone --config "$RCLONE_CONF" "$@"); }
case ${1:-} in
    drive)
        echo "Abre en el navegador de tu PC el enlace que saldrá abajo y acepta. Solo podrá ver los archivos que él mismo cree."
        rclone_app config create copias drive scope drive.file ;;
    onedrive)
        echo "Responde las preguntas: nombre «copias», tipo «onedrive» y lo demás con Enter. Abre el enlace en tu PC."
        rclone_app config ;;
    *) fallar "indica drive u onedrive" ;;
esac
rclone_app mkdir copias:AllStore || fallar "no se pudo escribir en la nube; repite la conexión"
systemctl start allstore-copias.service || { journalctl -u allstore-copias -n 20 --no-pager >&2; fallar "la nube está conectada, pero la subida falló"; }
decir "Nube conectada. En la carpeta AllStore están:"
rclone_app ls copias:AllStore
