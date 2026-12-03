#!/usr/bin/env bash
# Carga controlada del catálogo real de Barbaro (data/catalog) en la base configurada.
#
#   scripts/seed-catalog.sh simulate [first|all]          simulación: ejecuta todo y REVIERTE (predeterminado)
#   scripts/seed-catalog.sh load     [first|all] --images carga real (pide confirmación escrita)
#
# Usa las mismas variables de entorno que la API (DB_HOST, DB_PORT, DB_NAME, DB_USERNAME,
# DB_PASSWORD o DATABASE_URL, STORAGE_PROVIDER y CLOUDINARY_* si se suben imágenes).
# No contiene secretos. Nunca la ejecutes contra producción sin autorización de Barbaro.
# Antes de una carga real sobre datos reales: genera un respaldo de la base.
set -euo pipefail
cd "$(dirname "$0")/.."

MODE="${1:-simulate}"
BATCH="${2:-first}"
IMAGES=false
[[ "${3:-}" == "--images" ]] && IMAGES=true

python -I scripts/validate-catalog.py data/catalog

ARGS=(--server.port=0 --barbaro.catalog-seed.enabled=true --barbaro.catalog-seed.exit=true --barbaro.catalog-seed.dir=data/catalog
      --barbaro.catalog-seed.batch="$BATCH" --barbaro.catalog-seed.upload-images="$IMAGES")
if [[ "$MODE" == "load" ]]; then
  echo "Base de datos destino: ${DATABASE_URL:-${DB_HOST:-localhost}:${DB_PORT:-5432}/${DB_NAME:-barbaro}} (perfil ${SPRING_PROFILES_ACTIVE:-default})"
  echo "Imágenes: $IMAGES · Tanda: $BATCH"
  read -r -p "Escribe CARGAR-CATALOGO para confirmar la carga REAL: " CONFIRM
  ARGS+=(--barbaro.catalog-seed.dry-run=false --barbaro.catalog-seed.confirm="$CONFIRM")
else
  ARGS+=(--barbaro.catalog-seed.dry-run=true)
fi

[[ -f target/barbaroapi.jar ]] || ./mvnw -q -DskipTests package
java -jar target/barbaroapi.jar "${ARGS[@]}"
