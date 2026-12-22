#!/usr/bin/env python3
"""Comprueba que el SBOM contiene EXACTAMENTE las dependencias de ejecución que Maven resuelve (etapa 25, hallazgo H4 de docs/25).

Uso: check-sbom.py <bom.json> <dependency-list.txt> [--min N]

Un escáner de vulnerabilidades alimentado con un SBOM incompleto da un verde con la apariencia de un informe completo (medido: un
SBOM de 1 componente, frente a los 132 reales, pasaba el gate). Por eso el SBOM se contrasta con `dependency:list
-DincludeScope=runtime`, que es lo que entra a la imagen:
  · faltan dependencias en el SBOM  → se está escaneando un SUBCONJUNTO;
  · sobran dependencias en el SBOM  → entraron dependencias de test u otro scope equivocado.
Cualquiera de las dos rompe (código 1), igual que tener menos de --min componentes (20 por omisión: el piso absoluto por si ambas
listas salieran vacías).
"""
import json
import os
import sys

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")


def read_sbom(path):
    bom = json.load(open(path, encoding="utf-8"))
    return {((c.get("group") or ""), c["name"], c["version"]) for c in bom.get("components", [])}


def read_maven_list(path):
    """Líneas `grupo:artefacto:tipo[:clasificador]:versión:scope` de dependency:list."""
    found = set()
    for line in open(path, encoding="utf-8"):
        parts = line.strip().split(":")
        if len(parts) == 5:
            found.add((parts[0], parts[1], parts[3]))
        elif len(parts) == 6:
            found.add((parts[0], parts[1], parts[4]))
    return found


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    minimum = 20
    if "--min" in argv:
        minimum = int(argv[argv.index("--min") + 1])
    sbom = read_sbom(argv[0])
    maven = read_maven_list(argv[1])
    missing = sorted(maven - sbom)
    extra = sorted(sbom - maven)
    lines = ["## SBOM frente a las dependencias de ejecución resueltas por Maven", "",
             "| | Componentes |", "| --- | --- |",
             "| SBOM (CycloneDX) | %d |" % len(sbom),
             "| `dependency:list -DincludeScope=runtime` | %d |" % len(maven)]
    ok = True
    if len(sbom) < minimum or len(maven) < minimum:
        ok = False
        message = "Menos de %d componentes (SBOM %d, Maven %d): el escaneo no tendría casi nada que mirar." % (minimum, len(sbom), len(maven))
        lines += ["", "**" + message + "**"]
        print("::error title=SBOM casi vacío::%s" % message)
    if missing:
        ok = False
        lines += ["", "### Faltan en el SBOM (se estaría escaneando un subconjunto)", ""] + ["- `%s:%s:%s`" % m for m in missing[:30]]
        print("::error title=SBOM incompleto::faltan %d dependencias de ejecución en el SBOM (p. ej. %s:%s:%s)" % ((len(missing),) + missing[0]))
    if extra:
        ok = False
        lines += ["", "### Sobran en el SBOM (scope equivocado: ¿dependencias de test?)", ""] + ["- `%s:%s:%s`" % m for m in extra[:30]]
        print("::error title=SBOM con de más::sobran %d componentes que no están en el scope de ejecución (p. ej. %s:%s:%s)" % ((len(extra),) + extra[0]))
    if ok:
        lines += ["", "Coinciden exactamente: se escanea lo mismo que entra a la imagen."]
    text = "\n".join(lines)
    print(text)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as handle:
            handle.write(text + "\n")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
