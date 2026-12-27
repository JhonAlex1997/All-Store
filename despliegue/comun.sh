# Lo que comparten los scripts del servidor. No se ejecuta solo.
# shellcheck shell=bash disable=SC2034

APP=/opt/allstore                    # versiones instaladas; "actual" apunta a la que está en uso
CONFIG=/etc/allstore                 # .env y certificado digital: los secretos
DATOS=/var/lib/allstore              # copias de seguridad
COPIAS=$DATOS/respaldos
ANTES=$DATOS/antes-de-actualizar     # una copia por actualización, aparte de las automáticas
MARCA=$DATOS/subida-ok               # su fecha = última vez que las copias salieron del servidor
RCLONE_CONF=$DATOS/rclone/rclone.conf
PG_BIN=/usr/lib/postgresql/17/bin
BASE=allstore
SALUD=http://127.0.0.1:8080/actuator/health

decir() { printf '\n\033[1m==> %s\033[0m\n' "$*"; }
fallar() { printf '\n\033[31mERROR: %s\033[0m\n' "$*" >&2; exit 1; }
exigir_root() { [ "$(id -u)" -eq 0 ] || fallar "ejecútalo con sudo"; }

# Los clústeres de PostgreSQL usan puertos consecutivos: si ya había otra versión, la 17 no está en el 5432.
puerto_pg() { pg_lsclusters -h | awk '$1 == 17 && $2 == "main" { print $3 }'; }
como_postgres() { (cd / && runuser -u postgres -- "$@"); }
sql() { como_postgres psql -p "$(puerto_pg)" -v ON_ERROR_STOP=1 -qAt "$@"; }

# Espera a que la aplicación responda (la primera vez crea las tablas).
esperar_arranque() {
    local i
    for ((i = 0; i < ${INTENTOS_ARRANQUE:-90}; i++)); do
        if curl -fsS -m 5 "$SALUD" 2>/dev/null | grep -q '"UP"'; then return 0; fi
        sleep 2
    done
    return 1
}

mostrar_log() { journalctl -u allstore -n "${1:-40}" --no-pager >&2 || true; }

# Copia la versión de la carpeta del paquete a su lugar definitivo. Uso: instalar_version CARPETA
instalar_version() {
    local paquete=$1 version destino
    [ -f "$paquete/allstore.jar" ] && [ -f "$paquete/web/index.html" ] && [ -f "$paquete/VERSION" ] \
        || fallar "la carpeta $paquete no es un paquete de AllStore completo"
    version=$(cat "$paquete/VERSION")
    [[ $version =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || fallar "versión no válida: $version"
    destino=$APP/versiones/$version
    install -d -m 755 "$APP" "$APP/versiones" "$APP/bin"
    if [ "$(readlink -f "$APP/actual" 2>/dev/null)" != "$destino" ]; then
        rm -rf "${APP:?}/versiones/${version:?}"
        install -d -m 755 "$destino"
        cp -r "$paquete/allstore.jar" "$paquete/web" "$paquete/VERSION" "$destino/"
        chmod -R u=rwX,go=rX "$destino"
        chown -R root:root "$destino"
    fi
    install -m 644 "$paquete/comun.sh" "$APP/bin/comun.sh"
    install -m 755 "$paquete/actualizar.sh" "$paquete/restaurar.sh" "$paquete/subir-copias.sh" "$paquete/conectar-nube.sh" "$APP/bin/"
}

# Cambia de versión de una sola vez, sin un instante en que "actual" no exista.
usar_version() {
    ln -sfn "$1" "$APP/actual.nuevo"
    mv -T "$APP/actual.nuevo" "$APP/actual"
}
