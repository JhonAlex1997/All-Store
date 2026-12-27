#!/usr/bin/env bash
# Instala AllStore en un Ubuntu 24.04 recién creado. Se puede repetir: no pisa la base ni el .env.
#
#   sudo bash instalar.sh --dominio sistema.mitienda.pe --correo yo@correo.com
#
# --certificado-prueba usa un certificado https propio (el navegador avisará): solo para probar sin dominio.
set -euo pipefail
AQUI=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=despliegue/comun.sh
. "$AQUI/comun.sh"

DOMINIO='' CORREO='' PRUEBA=no
while [ $# -gt 0 ]; do
    case $1 in
        --dominio) DOMINIO=${2:-}; shift 2 ;;
        --correo) CORREO=${2:-}; shift 2 ;;
        --certificado-prueba) PRUEBA=si; shift ;;
        *) fallar "opción desconocida: $1" ;;
    esac
done
exigir_root
[[ $DOMINIO =~ ^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$ ]] || fallar "indica el dominio en minúsculas, sin https: --dominio sistema.mitienda.pe"
[ "$PRUEBA" = si ] || [[ $CORREO == *@*.* ]] || fallar "indica tu correo (lo pide Let's Encrypt para el https): --correo yo@correo.com"
# shellcheck disable=SC1091
. /etc/os-release
[ "${ID:-}" = ubuntu ] && [ "${VERSION_ID:-}" = 24.04 ] || fallar "este instalador es para Ubuntu 24.04 (aquí hay ${PRETTY_NAME:-otro sistema})"

decir "Programas: Java 21, PostgreSQL 17, Nginx, Certbot y Rclone"
export DEBIAN_FRONTEND=noninteractive
apt-get update -q
apt-get install -yq ca-certificates curl openssl postgresql-common
/usr/share/postgresql-common/pgdg/apt.postgresql.org.sh -y
apt-get install -yq openjdk-21-jre-headless fontconfig fonts-dejavu-core postgresql-17 nginx certbot rclone ufw unattended-upgrades
JAVA=/usr/lib/jvm/java-21-openjdk-$(dpkg --print-architecture)/bin/java
[ -x "$JAVA" ] || fallar "no se encontró Java 21 en $JAVA"
timedatectl set-timezone America/Lima

decir "Usuario del sistema y carpetas"
id allstore >/dev/null 2>&1 || useradd --system --home-dir "$DATOS" --shell /usr/sbin/nologin allstore
install -d -m 750 -o root -g allstore "$CONFIG"
install -d -m 750 -o allstore -g allstore "$DATOS" "$COPIAS" /var/log/allstore
install -d -m 700 -o allstore -g allstore "$(dirname "$RCLONE_CONF")"
install -d -m 700 -o root -g root "$ANTES"

decir "Base de datos"
systemctl enable --now postgresql
# Si el servidor ya traía otra versión de PostgreSQL, Ubuntu instala la 17 sin crearle su clúster.
[ -n "$(puerto_pg)" ] || pg_createcluster 17 main --encoding UTF8 --locale C.UTF-8
pg_ctlcluster 17 main start 2>/dev/null || true
PUERTO=$(puerto_pg)
[ -n "$PUERTO" ] || fallar "PostgreSQL 17 no tiene su clúster «main»"
CLAVE_INICIAL=''
if [ ! -f "$CONFIG/.env" ]; then
    CLAVE_BD=$(openssl rand -hex 24)
    if [ -z "$(sql -c "select 1 from pg_roles where rolname = 'allstore'")" ]; then
        sql -c "create role allstore login"
    fi
    # Por la entrada estándar: en la línea de comandos la vería cualquiera en la lista de procesos.
    sql <<<"alter role allstore password '$CLAVE_BD'"
    CLAVE_INICIAL="Inicio-$(openssl rand -hex 6)-1"
    umask 077
    sed -e "s|__PUERTO__|$PUERTO|" -e "s|__CLAVE_BD__|$CLAVE_BD|" -e "s|__JWT__|$(openssl rand -hex 48)|" \
        -e "s|__DOMINIO__|$DOMINIO|g" -e "s|__CLAVE_INICIAL__|$CLAVE_INICIAL|" "$AQUI/env.plantilla" > "$CONFIG/.env.nuevo"
    chown root:allstore "$CONFIG/.env.nuevo"
    chmod 640 "$CONFIG/.env.nuevo"
    mv "$CONFIG/.env.nuevo" "$CONFIG/.env"
    umask 022
else
    echo "Ya existe $CONFIG/.env: se conserva."
    grep -q "^URL_PUBLICA=https://$DOMINIO\$" "$CONFIG/.env" || echo "AVISO: URL_PUBLICA y CORS_ORIGENES del .env no son https://$DOMINIO; corrígelos a mano."
    # Si una instalación anterior se cortó antes de mostrarla, sigue ahí.
    CLAVE_INICIAL=$(sed -n 's/^ADMIN_PASSWORD_INICIAL=//p' "$CONFIG/.env")
fi
if [ -z "$(sql -c "select 1 from pg_database where datname = '$BASE'")" ]; then
    como_postgres createdb -p "$PUERTO" -O allstore -E UTF8 -T template0 "$BASE"
fi

decir "Aplicación"
instalar_version "$AQUI"
[ -e "$APP/actual" ] || usar_version "$APP/versiones/$(cat "$AQUI/VERSION")"
[ "$(cat "$APP/actual/VERSION")" = "$(cat "$AQUI/VERSION")" ] || echo "AVISO: sigue en uso la versión $(cat "$APP/actual/VERSION"); para cambiarla usa actualizar.sh."
sed "s|__JAVA__|$JAVA|" "$AQUI/allstore.service" > /etc/systemd/system/allstore.service
install -m 644 "$AQUI/allstore-copias.service" "$AQUI/allstore-copias.timer" /etc/systemd/system/
systemctl daemon-reload
systemctl enable allstore
systemctl restart allstore
esperar_arranque || { mostrar_log; fallar "la aplicación no arrancó; el motivo está arriba"; }
systemctl enable --now allstore-copias.timer

decir "Cortafuegos: solo SSH y web"
# El puerto SSH real, no el 22 a ciegas: si fuera otro, el cortafuegos dejaría fuera al administrador.
PUERTOS_SSH=$(sshd -T 2>/dev/null | awk '$1 == "port" { print $2 }' || true)
for p in ${PUERTOS_SSH:-22} 80 443; do ufw allow "$p/tcp" >/dev/null; done
ufw --force enable

decir "Servidor web y https"
# Muchos proveedores entregan el servidor con Apache: sin esto, Nginx fallaría sin decir por qué.
OCUPADO=$(ss -ltnpH '( sport = :80 or sport = :443 )' | grep -v '"nginx"' | sed -n 's/.*users:(("\([^"]*\)".*/\1/p' | sort -u | paste -sd' ' || true)
[ -z "$OCUPADO" ] || fallar "otro programa ya usa el puerto web ($OCUPADO). Si no lo necesitas, apágalo con «sudo systemctl disable --now $OCUPADO» y vuelve a ejecutar este mismo comando"
install -d -m 755 /var/www/letsencrypt
install -m 644 "$AQUI/nginx-cabeceras.conf" /etc/nginx/snippets/allstore-cabeceras.conf
rm -f /etc/nginx/sites-enabled/default
publicar() {
    # Sin IPv6 en el servidor, Nginx no arrancaría con esas líneas.
    if [ -s /proc/net/if_inet6 ]; then cat; else grep -v 'listen \[::\]'; fi > /etc/nginx/sites-available/allstore
    ln -sfn /etc/nginx/sites-available/allstore /etc/nginx/sites-enabled/allstore
    nginx -t
    systemctl enable nginx
    systemctl restart nginx || { journalctl -u nginx -n 20 --no-pager >&2; fallar "Nginx no arrancó; el motivo está arriba"; }
}
if [ "$PRUEBA" = si ]; then
    CERT=/etc/nginx/allstore-prueba
    install -d -m 700 "$CERT"
    openssl req -x509 -newkey rsa:2048 -nodes -days 30 -subj "/CN=$DOMINIO" -addext "subjectAltName=DNS:$DOMINIO" \
        -keyout "$CERT/privkey.pem" -out "$CERT/fullchain.pem" 2>/dev/null
else
    CERT=/etc/letsencrypt/live/$DOMINIO
    if [ ! -f "$CERT/fullchain.pem" ]; then
        # Primero solo http, para que Let's Encrypt compruebe que el dominio es de este servidor.
        sed -e "s|__DOMINIO__|$DOMINIO|g" -e '/# HTTPS/,$d' "$AQUI/nginx.conf" | publicar
        certbot certonly --webroot -w /var/www/letsencrypt -d "$DOMINIO" -m "$CORREO" --agree-tos --no-eff-email -n \
            --deploy-hook 'systemctl reload nginx' \
            || fallar "Let's Encrypt no pudo comprobar $DOMINIO. Revisa que el dominio apunte a este servidor (registro A) y vuelve a ejecutar este mismo comando"
    fi
fi
sed -e "s|__DOMINIO__|$DOMINIO|g" -e "s|__CERT__|$CERT|g" "$AQUI/nginx.conf" | publicar

decir "Listo: https://$DOMINIO"
if [ -n "$CLAVE_INICIAL" ]; then
    printf '\n  Usuario:             admin\n  Contraseña inicial:  %s\n\nCámbiala al entrar y anótala: no se volverá a mostrar.\n' "$CLAVE_INICIAL"
    # Ya se usó para crear al administrador: no hace falta que quede escrita.
    sed -i '/^ADMIN_PASSWORD_INICIAL=/d' "$CONFIG/.env"
fi
[ -f "$RCLONE_CONF" ] || printf '\nFalta conectar la nube para que las copias salgan de este servidor:\n  sudo bash %s/bin/conectar-nube.sh drive\n' "$APP"
