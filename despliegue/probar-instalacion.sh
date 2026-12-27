#!/usr/bin/env bash
# Prueba de punta a punta en un Ubuntu 24.04 desechable (la corre el CI): instala, entra por https,
# copia, sube, restaura, actualiza y comprueba que una versión rota se revierte.
#   sudo bash probar-instalacion.sh allstore-VERSION.tar.gz
# NO la ejecutes en el servidor real.
set -Eeuo pipefail
trap 'echo "Se detuvo en la línea $LINENO: $BASH_COMMAND" >&2' ERR
[ "${CI:-}" = true ] || { echo "Solo para el CI o una máquina desechable (CI=true)" >&2; exit 1; }
PAQUETE=$(readlink -f "$1")
DOMINIO=allstore.test
TMP=$(mktemp -d)
tar -xzf "$PAQUETE" -C "$TMP" --strip-components=1
# shellcheck source=despliegue/comun.sh
. "$TMP/comun.sh"
echo "127.0.0.1 $DOMINIO" >> /etc/hosts
# Las máquinas del CI traen Apache; el servidor de verdad se entrega vacío.
systemctl disable --now apache2 2>/dev/null || true

comprobar() { # descripción, valor esperado, valor obtenido
    if [ "$2" = "$3" ]; then echo "  ok   $1"; else echo "  FALLA $1: se esperaba «$2» y llegó «$3»" >&2; exit 1; fi
}
web() { curl -sS --cacert /etc/nginx/allstore-prueba/fullchain.pem "$@"; }
estado() { web -o /dev/null -w '%{http_code}' "$@"; }
json() { python3 -c 'import json, sys; print(json.load(sys.stdin)[sys.argv[1]])' "$1"; }
entrar() { web -f -H 'Content-Type: application/json' -d "{\"username\":\"admin\",\"password\":\"$1\"}" "https://$DOMINIO/api/auth/login" | json accessToken; }

decir "PRUEBA: instalar"
bash "$TMP/instalar.sh" --dominio $DOMINIO --certificado-prueba | tee "$TMP/salida"
INICIAL=$(sed -n 's/^ *Contraseña inicial: *//p' "$TMP/salida")
[ -n "$INICIAL" ] || fallar "no mostró la contraseña inicial"
comprobar "página de inicio" 200 "$(estado "https://$DOMINIO/")"
comprobar "una ruta interna carga la aplicación" 200 "$(estado "https://$DOMINIO/ventas/nueva")"
comprobar "un archivo viejo da 404" 404 "$(estado "https://$DOMINIO/chunk-AAAAAAAA.js")"
comprobar "http redirige a https" "301 https://$DOMINIO/x" "$(curl -sS -o /dev/null -w '%{http_code} %{redirect_url}' "http://$DOMINIO/x")"
comprobar "la API exige sesión" 401 "$(estado "https://$DOMINIO/api/ventas")"
comprobar "salud pública" 200 "$(estado "https://$DOMINIO/actuator/health")"
comprobar "métricas sin publicar" 404 "$(estado "https://$DOMINIO/actuator/prometheus")"
comprobar "Swagger apagado" 0 "$(web "https://$DOMINIO/v3/api-docs" | grep -c '"openapi"' || true)"
comprobar "política de contenido" 1 "$(web -I "https://$DOMINIO/" | grep -ic '^content-security-policy' || true)"
comprobar "la API solo escucha dentro del servidor" 1 "$(ss -ltnH 'sport = :8080' | grep -c '127.0.0.1' || true)"
comprobar "permisos del .env" "640 root allstore" "$(stat -c '%a %U %G' /etc/allstore/.env)"
comprobar "la contraseña inicial no queda escrita" 0 "$(grep -c '^ADMIN_PASSWORD_INICIAL=' /etc/allstore/.env || true)"

TOKEN=$(entrar "$INICIAL")
NUEVA="Prueba-$(openssl rand -hex 6)-1"
web -f -o /dev/null -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
    -d "{\"passwordActual\":\"$INICIAL\",\"passwordNueva\":\"$NUEVA\"}" "https://$DOMINIO/api/auth/cambiar-password"
TOKEN=$(entrar "$NUEVA")
echo "  ok   el administrador entra y cambia su contraseña"

decir "PRUEBA: repetir la instalación no cambia nada"
antes=$(sha256sum /etc/allstore/.env)
bash "$TMP/instalar.sh" --dominio $DOMINIO --certificado-prueba > "$TMP/salida2"
comprobar "el .env se conserva" "$antes" "$(sha256sum /etc/allstore/.env)"
TOKEN=$(entrar "$NUEVA")

decir "PRUEBA: copia y subida"
COPIA=$COPIAS/$(web -f -X POST -H "Authorization: Bearer $TOKEN" "https://$DOMINIO/api/sistema/respaldos" | json nombre)
[ -s "$COPIA" ] || fallar "no está la copia $COPIA"
if systemctl start allstore-copias.service; then fallar "sin nube conectada debía fallar"; fi
[ ! -e "$MARCA" ] || fallar "marcó una subida que no hubo"
# Una carpeta local hace de nube.
install -d -o allstore -g allstore "$DATOS/nube"
runuser -u allstore -- rclone --config "$RCLONE_CONF" config create copias alias remote "$DATOS/nube" >/dev/null
systemctl start allstore-copias.service
cmp "$COPIA" "$DATOS/nube/AllStore/$(basename "$COPIA")"
[ -e "$MARCA" ] || fallar "no marcó la subida"
comprobar "el sistema muestra la subida" False "$(web -f -H "Authorization: Bearer $TOKEN" "https://$DOMINIO/api/sistema/respaldos" | python3 -c 'import json, sys; print(json.load(sys.stdin)["ultimaSubida"] is None)')"

decir "PRUEBA: restaurar"
sql -d "$BASE" -c "create table despues_de_la_copia (id int)"
bash "$APP/bin/restaurar.sh" "$COPIA" --si
comprobar "volvió a la copia" "" "$(sql -d "$BASE" -c "select to_regclass('despues_de_la_copia')")"
comprobar "la base anterior se conserva" 1 "$(sql -c "select count(*) from pg_database where datname like 'allstore_antes_%'")"
entrar "$NUEVA" >/dev/null
echo "  ok   se entra con la base restaurada"

decir "PRUEBA: actualizar"
echo prueba-2 > "$TMP/VERSION"
bash "$TMP/actualizar.sh"
comprobar "versión en uso" prueba-2 "$(cat "$APP/actual/VERSION")"
entrar "$NUEVA" >/dev/null

decir "PRUEBA: una versión rota se revierte"
echo prueba-rota > "$TMP/VERSION"
echo "esto no es un jar" > "$TMP/allstore.jar"
if INTENTOS_ARRANQUE=30 bash "$TMP/actualizar.sh"; then fallar "aceptó una versión rota"; fi
comprobar "sigue la versión buena" prueba-2 "$(cat "$APP/actual/VERSION")"
entrar "$NUEVA" >/dev/null
decir "TODO BIEN"
