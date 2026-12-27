#!/usr/bin/env bash
# Compila AllStore y arma el paquete que se lleva al servidor. Corre en Linux o en Git Bash (Windows).
set -euo pipefail
cd "$(dirname "$0")/.."

VERSION=${1:-$(date +%Y%m%d-%H%M)-$(git rev-parse --short HEAD)}
[ -z "$(git status --porcelain)" ] || { echo "AVISO: hay cambios sin guardar en git; van incluidos en el paquete."; VERSION+=-local; }
DESTINO=target/paquete/allstore-$VERSION

./mvnw -B -q -DskipTests package
(cd frontend && { [ -d node_modules ] || npm ci; } && npm run build)

rm -rf target/paquete
mkdir -p "$DESTINO"
# Solo lo que se nombra aquí: ni el .env ni certificados pueden colarse.
cp target/all-store-*.jar "$DESTINO/allstore.jar"
cp -r frontend/dist/frontend/browser "$DESTINO/web"
for archivo in comun instalar actualizar restaurar subir-copias conectar-nube; do cp "despliegue/$archivo.sh" "$DESTINO/"; done
cp despliegue/*.service despliegue/*.timer despliegue/*.conf despliegue/env.plantilla despliegue/GUIA.md "$DESTINO/"
echo "$VERSION" > "$DESTINO/VERSION"
tar -czf "target/allstore-$VERSION.tar.gz" -C target/paquete "allstore-$VERSION"
echo "Paquete listo: target/allstore-$VERSION.tar.gz"
