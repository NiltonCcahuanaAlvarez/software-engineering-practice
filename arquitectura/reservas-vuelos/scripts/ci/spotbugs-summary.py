#!/usr/bin/env python3
"""Resumen legible del análisis estático (etapa 25, hallazgo H8 de docs/25).

Uso: spotbugs-summary.py [target/spotbugsXml.xml]

Cuando `./mvnw compile spotbugs:check` falla, el motivo sólo estaba en el log de Maven: el panel de la corrida no decía nada y un fallo
que obliga a abrir un log largo se responde con «rerun». Este script lee el informe XML de SpotBugs, escribe una tabla en
$GITHUB_STEP_SUMMARY y emite una anotación ::error por hallazgo (con archivo y línea, para que aparezca junto al código; GitHub muestra
hasta 10 por paso, el resto va en la tabla). Dónde se acepta un falso positivo: config/spotbugs-exclude.xml, con clase, método y motivo.

Código de salida: 0 si el informe no tiene hallazgos, 1 si los tiene, 2 si el informe no existe (el análisis no llegó a ejecutarse).
"""
import os
import sys
import xml.etree.ElementTree as ET

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")

PRIORITY = {"1": "Alta", "2": "Media", "3": "Baja"}
MAX_ANNOTATIONS = 10
MAX_ROWS = 60


def main(argv):
    path = argv[0] if argv else os.path.join("target", "spotbugsXml.xml")
    if not os.path.exists(path):
        print("::error title=SpotBugs sin informe::%s no existe: el análisis no llegó a ejecutarse (¿falló la compilación?)" % path)
        return 2
    bugs = []
    for bug in ET.parse(path).getroot().iter("BugInstance"):
        cls = bug.find("Class")
        line = bug.find("SourceLine")
        source = ""
        number = ""
        if line is not None:
            source = line.get("sourcepath") or ""
            number = line.get("start") or ""
        message = bug.find("LongMessage")
        bugs.append({
            "type": bug.get("type", "?"),
            "priority": PRIORITY.get(bug.get("priority", ""), "?"),
            "klass": cls.get("classname", "?") if cls is not None else "?",
            "file": ("src/main/java/" + source) if source else "",
            "line": number,
            "message": (message.text if message is not None and message.text else bug.get("type", "")).strip(),
        })
    lines = ["## Análisis estático (SpotBugs, umbral Medio)", ""]
    if not bugs:
        lines.append("Sin hallazgos fuera de `config/spotbugs-exclude.xml`.")
    else:
        lines += ["%d hallazgos. Corrección: arreglar el código o, si es un falso positivo, añadirlo a `config/spotbugs-exclude.xml` con clase, método y "
                  "motivo (nunca tocar el workflow). Reproducir: `./mvnw -Djacoco.skip=true compile spotbugs:check`." % len(bugs), "",
                  "| Prioridad | Patrón | Clase | Línea | Mensaje |", "| --- | --- | --- | --- | --- |"]
        for bug in bugs[:MAX_ROWS]:
            lines.append("| %s | `%s` | `%s` | %s | %s |" % (bug["priority"], bug["type"], bug["klass"].split(".")[-1], bug["line"] or "-",
                                                            bug["message"].replace("|", "\\|")[:220]))
        if len(bugs) > MAX_ROWS:
            lines.append("| | | | | … y %d más (ver el artefacto `spotbugs`) |" % (len(bugs) - MAX_ROWS))
        for bug in bugs[:MAX_ANNOTATIONS]:
            where = ("file=%s,line=%s," % (bug["file"], bug["line"])) if bug["file"] and bug["line"] else ""
            print("::error %stitle=SpotBugs %s (%s)::%s" % (where, bug["type"], bug["priority"], bug["message"][:300]))
    text = "\n".join(lines)
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as handle:
            handle.write(text + "\n")
    return 1 if bugs else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
