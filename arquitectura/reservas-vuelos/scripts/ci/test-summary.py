#!/usr/bin/env python3
"""Resumen legible de los tests para el workflow (etapa 24).

Uso: test-summary.py [--levels unit|unit,it] [--limits ARCHIVO] [--min-unit N] [--min-it N] [--max-skipped N] [--root DIR]
                       [--log maven.log]          (variable JOB_STATUS opcional)

Los pisos viven en config/test-floors.properties (min.unit, min.it, max.skipped): un archivo del repositorio, no el YAML del
workflow, para que el comando local y el CI apliquen exactamente los mismos números. Las opciones de la línea de comandos sólo
los sobrescriben para una prueba.

Lee target/surefire-reports (unitarios) y target/failsafe-reports (integración) y:
  · escribe una tabla en $GITHUB_STEP_SUMMARY (la página de la corrida) con totales y cada fallo;
  · emite una anotación ::error por cada fallo, y una destacada con el MOTIVO LEGIBLE cuando se rompe una invariante
    custodiada (arquitectura hexagonal, contrato OpenAPI, escáner de secretos), sin abrir el log completo;
  · con --log lee la salida de Maven y nombra las causas de un build rojo que NO dejan un test fallido en los informes: el gate de
    cobertura, el escáner de secretos de la salida (rompe la sesión de JUnit, no un test) y los errores de compilación; con JOB_STATUS=failure
    y ninguna causa identificada avisa de que el build falló por algo que no es un test;
  · falla (código 1) si no hay informes, si EJECUTARON menos tests que el piso declarado (los OMITIDOS no cuentan como ejecutados: un
    test que se salta solo, por ejemplo con `assumeTrue(Docker disponible)`, no ha probado nada) o si hay más omitidos que max.skipped.
    Una suite que de pronto ejecuta 0 tests NO puede dar un pipeline verde. Los pisos se suben al crecer la suite y nunca se bajan.

No decide si el build pasa o falla por los tests: eso lo hace Maven. Este script sólo explica, y vigila el piso.
"""
import glob
import os
import sys
import xml.etree.ElementTree as ET

# Las anotaciones y el resumen llevan acentos: forzar UTF-8 (la consola de Windows usa otra codificación por omisión).
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")

# Invariantes cuya rotura merece un mensaje propio. Clave: nombre simple de la clase (o Clase#método) -> qué significa y qué hacer.
INVARIANTS = {
    "ArchitectureTest": (
        "Arquitectura hexagonal rota",
        "Una clase de domain/application importa Spring, JPA, SLF4J-MDC o infraestructura (o al revés). Mover la dependencia detrás de un "
        "puerto de application/port/out. Ver docs/ y las reglas de ArchitectureTest."),
    "PostgresPersistenceIT#runtimeOpenApiMatchesVersionedContractAndSwaggerIsAvailable": (
        "docs/api/openapi.yaml está atrasado respecto del código (o el código respecto del contrato)",
        "El documento que genera springdoc ya no es igual al de docs/api/openapi.yaml. Si el cambio de API es intencional, copiar el "
        "artefacto `generated-openapi.yaml` de esta corrida (o target/generated-openapi.yaml en local) sobre docs/api/openapi.yaml, "
        "revisar el diff y subir la versión del contrato."),
    "NoSecretsInTestOutputListenerTest": (
        "Las pruebas del propio escáner de secretos fallaron",
        "El escáner dejó de detectar una forma de secreto. (Cuando el escáner ENCUENTRA un secreto en la salida de la suite no falla un "
        "test: rompe la sesión de JUnit y se reconoce en el log de Maven, ver --log.)"),
}


# Causas que NO dejan ningún test fallido en los informes XML (el build queda rojo pero la tabla de tests saldría verde):
# el gate de cobertura, el escáner de secretos de la salida (rompe la SESIÓN de JUnit con un AssertionError) y la compilación.
# Se reconocen en el log de Maven. Clave: fragmento del log -> (título, qué hacer).
LOG_CAUSES = [
    ("Rule violated for bundle",
     "Gate de cobertura",
     "Código nuevo sin probar: la cobertura de unitarios + integración cayó bajo el umbral del pom.xml (perfil integration, "
     "ejecución coverage-gate). Reproducir con `./mvnw -Pintegration verify` y abrir target/site/jacoco/index.html (artefacto "
     "`cobertura-jacoco`). Escribir las pruebas que faltan; NO bajar el umbral."),
    ("La salida de la suite contiene datos que nunca deben escribirse",
     "El escáner de secretos de la salida de la suite encontró datos",
     "Algún test o librería imprimió un JWT, un Bearer, un email o un valor de secreto (el mensaje da la categoría y el "
     "desplazamiento, nunca el valor). Quitar el dato de la salida; apagar el escáner sólo sirve para depurar en local."),
    ("COMPILATION ERROR",
     "Error de compilación",
     "El código o las pruebas no compilan: ver las líneas [ERROR] del paso de Maven."),
]


def explain_log(path):
    """Devuelve [(título, consejo, línea del log)] por cada causa reconocida en el log de Maven."""
    found = []
    try:
        lines = open(path, encoding="utf-8", errors="replace").read().splitlines()
    except OSError:
        return found
    for marker, title, advice in LOG_CAUSES:
        matches = [line.strip()[:300] for line in lines if marker in line][:4]   # p. ej. líneas Y ramas del gate de cobertura
        if matches:
            found.append((title, advice, "\n".join(matches)))
    return found


def reports(root, kind):
    return sorted(glob.glob(os.path.join(root, "target", kind, "TEST-*.xml")))


def parse(files):
    total = failed = skipped = 0
    problems = []
    for path in files:
        suite = ET.parse(path).getroot()
        for case in suite.iter("testcase"):
            total += 1
            cls = case.get("classname", "").split(".")[-1]
            name = case.get("name", "")
            for tag in ("failure", "error"):
                node = case.find(tag)
                if node is not None:
                    failed += 1
                    message = (node.get("message") or node.text or "").strip().splitlines()
                    problems.append((cls, name, tag, [line.strip() for line in message[:3]]))
            if case.find("skipped") is not None:
                skipped += 1
    return total, failed, skipped, problems


DEFAULT_LIMITS = os.path.join("config", "test-floors.properties")


def read_limits(path):
    """Lee `clave=entero` (comentarios con #). Un archivo ausente da un diccionario vacío: los pisos no se inventan."""
    limits = {}
    try:
        with open(path, encoding="utf-8") as handle:
            for line in handle:
                line = line.strip()
                if line and not line.startswith("#") and "=" in line:
                    key, value = line.split("=", 1)
                    limits[key.strip()] = int(value.strip())
    except OSError:
        pass
    return limits


def main(argv):
    root = "."
    log = None
    limits_path = None
    levels = ("unit", "it")
    overrides = {}
    i = 0
    while i < len(argv):
        arg = argv[i]
        if arg == "--min-unit":
            overrides["min.unit"] = int(argv[i + 1]); i += 2
        elif arg == "--min-it":
            overrides["min.it"] = int(argv[i + 1]); i += 2
        elif arg == "--max-skipped":
            overrides["max.skipped"] = int(argv[i + 1]); i += 2
        elif arg == "--root":
            root = argv[i + 1]; i += 2
        elif arg == "--log":
            log = argv[i + 1]; i += 2
        elif arg == "--limits":
            limits_path = argv[i + 1]; i += 2
        elif arg == "--levels":
            levels = tuple(part.strip() for part in argv[i + 1].split(",")); i += 2
        else:
            i += 1
    limits = read_limits(limits_path or os.path.join(root, DEFAULT_LIMITS))
    limits.update(overrides)
    max_skipped = limits.get("max.skipped")
    job_status = os.environ.get("JOB_STATUS", "")
    lines = ["## Resultado de los tests", "",
             "| Nivel | En los informes | Ejecutados | Fallidos | Omitidos | Piso de ejecutados | Máx. omitidos |",
             "| --- | --- | --- | --- | --- | --- | --- |"]
    exit_code = 0
    all_problems = []
    plan = (("unit", "Unitarios (surefire)", "surefire-reports", limits.get("min.unit", 0)),
            ("it", "Integración (failsafe)", "failsafe-reports", limits.get("min.it", 0)))
    for key, label, kind, floor in plan:
        if key not in levels:
            continue
        files = reports(root, kind)
        shown_max = "-" if max_skipped is None else str(max_skipped)
        if not files:
            lines.append("| %s | **sin informes** | - | - | - | %d | %s |" % (label, floor, shown_max))
            if floor:
                exit_code = 1
                print("::error title=Tests no ejecutados::%s no produjo informes (¿el build se detuvo antes?)" % label)
            continue
        total, failed, skipped, problems = parse(files)
        executed = total - skipped
        all_problems += problems
        lines.append("| %s | %d | %d | %d | %d | %d | %s |" % (label, total, executed, failed, skipped, floor, shown_max))
        if executed < floor:
            exit_code = 1
            print("::error title=La suite se encogió::%s ejecutó %d tests (%d en los informes, %d omitidos) y el piso es %d. Si se borraron "
                  "tests a propósito, bajar el piso en config/test-floors.properties en el mismo cambio y justificarlo." % (
                      label, executed, total, skipped, floor))
        if max_skipped is not None and skipped > max_skipped:
            exit_code = 1
            print("::error title=Tests omitidos::%s tiene %d tests omitidos y el máximo es %d. Un test que se salta solo (assumeTrue, "
                  "@Disabled, Docker ausente) no prueba nada: ver config/test-floors.properties." % (label, skipped, max_skipped))
    if all_problems:
        lines += ["", "### Fallos", ""]
        for cls, name, tag, message in all_problems:
            key = "%s#%s" % (cls, name)
            known = INVARIANTS.get(key) or INVARIANTS.get(cls)
            first = message[0] if message else ""
            lines.append("- `%s.%s` (%s): %s" % (cls, name, tag, first[:300]))
            if known:
                title, advice = known
                lines.append("  - **INVARIANTE ROTA: %s.** %s" % (title, advice))
                print("::error title=%s::%s %s" % (title, advice, first[:200]))
            else:
                print("::error title=Test fallido::%s.%s: %s" % (cls, name, first[:300]))
    # Causas de un build rojo que no aparecen como test fallido (cobertura, escáner de secretos, compilación).
    causes = explain_log(log) if log else []
    for title, advice, line in causes:
        lines += ["", "### %s" % title, "", advice, "", "```", line, "```"]
        print("::error title=%s::%s" % (title, advice))
    if job_status == "failure" and not all_problems and not causes:
        message = ("El build falló y no hay ningún test fallido ni una causa reconocida en el log: abrir el log del paso de Maven "
                   "(puede ser un error de configuración, un plugin o el entorno).")
        lines += ["", "### Build rojo sin causa identificada", "", message]
        print("::error title=Build rojo sin causa identificada::%s" % message)
    text = "\n".join(lines)
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as handle:
            handle.write(text + "\n")
    return exit_code


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
