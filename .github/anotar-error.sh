#!/usr/bin/env bash
# Muestra el final de un registro como anotación del CI, visible sin abrir el registro completo.
#   anotar-error.sh ARCHIVO [FILTRO]
set -euo pipefail
texto=$(grep -E "${2:-.}" "$1" | tail -n 40 | tail -c 3500 || true)
texto=${texto//'%'/%25}
texto=${texto//$'\r'/}
texto=${texto//$'\n'/%0A}
echo "::error title=Por qué falló::$texto"
