#!/usr/bin/env bash
# Posición de un commit respecto de la rama principal (etapa 25, hallazgos H1 y H9 de docs/25). Imprime, en formato de
# $GITHUB_OUTPUT:
#
#     is_ancestor=true|false   el commit ya está en main (es main o está integrado en main)
#     is_tip=true|false        el commit ES la punta actual de main
#
# Para qué sirve:
#  · H1: un tag vX.Y.Z sólo publica una versión si su commit está en main. Sin esto un tag puesto sobre una rama de trabajo publicaba
#    `X.Y.Z` con código que nunca se integró ni se revisó.
#  · H9: la etiqueta móvil `main` de la imagen sólo se mueve si el commit es la punta. Sin esto, re-ejecutar una corrida vieja de main
#    la hacía apuntar hacia atrás (y el escaneo semanal, que baja `:main`, miraba una imagen que no es la última).
#
# Uso: scripts/ci/main-position.sh <sha> [rama=main] [remoto=origin]
# Necesita el historial (actions/checkout con fetch-depth: 0). Si no encuentra la rama FALLA: nunca supone «sí» por omisión.
set -euo pipefail

sha="${1:?uso: main-position.sh <sha> [rama] [remoto]}"
branch="${2:-main}"
remote="${3:-origin}"
ref="refs/remotes/${remote}/${branch}"

if ! git rev-parse --verify --quiet "$ref" >/dev/null; then
    echo "ERROR: no existe ${remote}/${branch} (¿el checkout se hizo con fetch-depth: 0?)" >&2
    exit 2
fi
commit="$(git rev-parse --verify "${sha}^{commit}")"
tip="$(git rev-parse "$ref")"

rc=0
git merge-base --is-ancestor "$commit" "$ref" || rc=$?
case "$rc" in
    0) ancestor=true ;;
    1) ancestor=false ;;
    *) echo "ERROR: git merge-base falló (código $rc)" >&2; exit 2 ;;
esac

if [ "$commit" = "$tip" ]; then tip_flag=true; else tip_flag=false; fi
echo "is_ancestor=${ancestor}"
echo "is_tip=${tip_flag}"
