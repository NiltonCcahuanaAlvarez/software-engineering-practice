#!/usr/bin/env python3
"""Evalúa el informe JSON de OSV-Scanner contra un umbral de CVSS (etapa 24).

Uso: evaluate-osv.py <osv.json> [umbral=7.0]

OSV-Scanner devuelve código 1 ante CUALQUIER vulnerabilidad, sin distinguir gravedad; un gate que rompe el build por una
vulnerabilidad media de una librería de pruebas acaba apagado por el equipo. Este script pone la política en un archivo del
repositorio: rompe (código 1) si algún paquete tiene una vulnerabilidad con CVSS >= umbral, o SIN severidad conocida (una
vulnerabilidad que nadie sabe graduar no se da por buena). El resto se imprime como informe y no rompe nada.

Los falsos positivos y las deudas aceptadas NO se ignoran aquí: van en osv-scanner.toml (con motivo y fecha de caducidad).
"""
import json
import os
import sys

# Las anotaciones y el resumen llevan acentos: forzar UTF-8 (la consola de Windows usa otra codificación por omisión).
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")


def load(path):
    text = open(path, encoding="utf-8").read()
    start = text.find("{")  # OSV-Scanner puede anteponer líneas de texto al JSON
    if start < 0:
        raise SystemExit("ERROR: %s no contiene JSON" % path)
    return json.loads(text[start:])


def main():
    path = sys.argv[1]
    threshold = float(sys.argv[2]) if len(sys.argv) > 2 else 7.0
    report = load(path)
    rows = []
    for result in report.get("results", []):
        for pkg in result.get("packages", []):
            info = pkg["package"]
            for group in pkg.get("groups", []):
                raw = group.get("max_severity")
                try:
                    score = float(raw)
                except (TypeError, ValueError):
                    score = None
                rows.append((score, info["name"], info["version"], group.get("ids", [])))
    rows.sort(key=lambda r: (-(r[0] if r[0] is not None else 99.0), r[1]))
    blocking = [r for r in rows if r[0] is None or r[0] >= threshold]
    informative = [r for r in rows if r not in blocking]

    def table(title, items):
        lines = ["### %s" % title, "", "| CVSS | Paquete | Versión | Identificador |", "| --- | --- | --- | --- |"]
        for score, name, version, ids in items:
            shown = "sin dato" if score is None else "%.1f" % score
            links = ", ".join("[%s](https://osv.dev/%s)" % (i, i) for i in ids)
            lines.append("| %s | `%s` | %s | %s |" % (shown, name, version, links))
        return "\n".join(lines) + "\n"

    out = ["## Vulnerabilidades en dependencias (umbral: CVSS >= %.1f o sin dato)" % threshold, ""]
    if blocking:
        out.append(table("ROMPEN el build (%d)" % len(blocking), blocking))
    if informative:
        out.append(table("Informe, no rompen (%d)" % len(informative), informative))
    if not rows:
        out.append("Sin vulnerabilidades conocidas en las dependencias resueltas.")
    if blocking:
        out.append(
            "**Qué hacer:** subir la dependencia a una versión corregida (propiedad en el `pom.xml`) y volver a ejecutar "
            "`scripts/ci/dependency-scan.sh`. Si no existe versión corregida o es un falso positivo, registrar el identificador en "
            "`osv-scanner.toml` con `reason` y `ignoreUntil`: una excepción sin caducidad es una vulnerabilidad olvidada.")
    text = "\n".join(out)
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as handle:
            handle.write(text + "\n")
    for score, name, version, ids in blocking:
        # Anotación visible en la pestaña de la corrida sin abrir el log completo.
        print("::error title=Dependencia vulnerable::%s %s (%s) CVSS %s" % (
            name, version, ", ".join(ids), "sin dato" if score is None else "%.1f" % score))
    return 1 if blocking else 0


if __name__ == "__main__":
    sys.exit(main())
