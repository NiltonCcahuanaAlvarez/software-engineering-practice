#!/usr/bin/env bash
# Gate de vulnerabilidades en dependencias (etapa 24, docs/24-pipeline-ci.md §7; endurecido en la etapa 25, docs/25 H4). El MISMO
# comando corre en el CI y en la máquina de quien tiene que arreglarlo:
#
#     bash scripts/ci/dependency-scan.sh
#
# Cómo funciona, y por qué así:
#  1. `cyclonedx:makeAggregateBom` escribe target/bom.json con las dependencias RESUELTAS por Maven, transitivas incluidas y con las
#     versiones que fijan las propiedades del pom (las mismas que terminan dentro de la imagen). Un escáner de directorios no vería
#     nada: un checkout limpio no tiene un solo .jar. En el mismo comando se escribe `dependency:list -DincludeScope=runtime`.
#  2. check-sbom.py exige que el SBOM contenga EXACTAMENTE esas dependencias: un SBOM truncado (medido: 1 componente de 132) daba un
#     verde con apariencia de informe completo; uno con dependencias de test daría un informe sobre el conjunto equivocado.
#  3. OSV-Scanner identifica cada paquete por sus coordenadas (groupId:artifactId:versión) y consulta la API pública de OSV: sin base
#     local que descargar, sin falsos positivos por nombre de archivo, segundos de ejecución, sin credenciales. Se exige además que
#     declare haber escaneado TANTOS paquetes como componentes tiene el SBOM. Punto ciego: no ve un .jar embebido dentro de otro ni
#     los paquetes del sistema operativo de la imagen; lo cubre el escaneo programado de la IMAGEN con Trivy (scheduled-scans.yml).
#  4. evaluate-osv.py aplica el umbral. Las excepciones viven en osv-scanner.toml (con motivo y caducidad).
#
# Variables: OSV_FAIL_CVSS (umbral, 7.0 por omisión: HIGH y CRITICAL rompen; las medias se informan).
set -euo pipefail
cd "$(dirname "$0")/../.."

# Versión exacta y digest: el escáner no cambia de comportamiento sin un cambio visible en este archivo.
OSV_IMAGE="ghcr.io/google/osv-scanner:v2.7.1@sha256:a70ffffc2bfd33482953e5d6b64c6fcdb30239717a07b0f0d3ab2859ce3e4cde"
THRESHOLD="${OSV_FAIL_CVSS:-7.0}"
# OSV-Scanner sólo reconoce un CycloneDX por su NOMBRE de archivo (bom.json o *.cdx.json): con otro nombre dice «could not determine
# extractor». El pom fija outputName=bom; este script no admite otro.
BOM="target/bom.json"

if python3 --version >/dev/null 2>&1; then PY=python3; else PY=python; fi

echo ">> 1/4 SBOM de dependencias resueltas (CycloneDX) y lista de dependencias de ejecución de Maven"
rm -f "$BOM" target/dependency-list.txt target/osv.json target/osv.log
./mvnw -B -ntp -q cyclonedx:makeAggregateBom dependency:list -DincludeScope=runtime -DoutputFile=target/dependency-list.txt -Dsort=true
test -s "$BOM" || { echo "ERROR: no se generó $BOM" >&2; exit 2; }
test -s target/dependency-list.txt || { echo "ERROR: dependency:list no escribió target/dependency-list.txt" >&2; exit 2; }

echo ">> 2/4 El SBOM debe contener exactamente lo que Maven resuelve para ejecutar"
"$PY" scripts/ci/check-sbom.py "$BOM" target/dependency-list.txt
COMPONENTS="$("$PY" -c 'import json,sys; print(len(json.load(open(sys.argv[1],encoding="utf-8"))["components"]))' "$BOM")"

echo ">> 3/4 OSV-Scanner sobre $BOM (${COMPONENTS} componentes)"
# OSV-Scanner devuelve 1 si encuentra algo; la decisión de romper o no la toma el paso 4, no este código de salida. Se distinguen las
# causas de que NO haya informe: 128 = no halló paquetes, 127 = no reconoce el archivo, otro = Docker o la red.
# MSYS_NO_PATHCONV sólo para Docker: en Git Bash (Windows) evita que /work y /out se conviertan en rutas de Windows. Exportado para
# todo el script rompería el wrapper de Maven.
status=0
MSYS_NO_PATHCONV=1 docker run --rm -v "$PWD:/work:ro" -v "$PWD/target:/out" -w /work "$OSV_IMAGE" \
    scan source -L "$BOM" --config osv-scanner.toml --format json --output-file /out/osv.json >target/osv.log 2>&1 || status=$?
if [ ! -s target/osv.json ]; then
    case "$status" in
        128) echo "ERROR: OSV-Scanner no encontró NINGÚN paquete en $BOM (SBOM vacío o sin purls)." >&2 ;;
        127) echo "ERROR: OSV-Scanner no reconoce $BOM como SBOM (el archivo debe llamarse bom.json o *.cdx.json)." >&2 ;;
        *)   echo "ERROR: OSV-Scanner no produjo informe (código $status): ¿Docker o la red no están disponibles?" >&2 ;;
    esac
    tail -n 5 target/osv.log >&2 || true
    exit 2
fi
if grep -qi "deprecated" target/osv.log; then
    echo "AVISO: OSV-Scanner informa de opciones deprecadas en osv-scanner.toml (docs/25 H11):" >&2
    grep -i "deprecated" target/osv.log >&2 || true
fi
SCANNED="$(grep -Eo 'found [0-9]+ packages' target/osv.log | head -n 1 | grep -Eo '[0-9]+' || true)"
if [ "${SCANNED:-}" != "$COMPONENTS" ]; then
    echo "ERROR: el SBOM tiene ${COMPONENTS} componentes y OSV-Scanner declara haber escaneado '${SCANNED:-ninguno}': se escaneó otra cosa." >&2
    exit 2
fi

echo ">> 4/4 Evaluación contra el umbral CVSS >= ${THRESHOLD}"
"$PY" scripts/ci/evaluate-osv.py target/osv.json "$THRESHOLD"
