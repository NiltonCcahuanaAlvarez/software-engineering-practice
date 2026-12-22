# ============================================================
# COUNTING SORT (ORDENAMIENTO POR CONTEO)
# ============================================================
# Qué hace: ordena una lista de números enteros de menor a mayor.
# Cómo: cuenta cuántas veces aparece cada número y usa esos
#       conteos para saber en qué posición va cada uno.
# Importante: devuelve una lista nueva, no modifica la original.
# Limitación: solo sirve para enteros. Si hay mucha distancia
#       entre el menor y el mayor, usa mucha memoria.
# ============================================================

# ------------------------------------------------------------
# SECCIÓN 1: ORDENAMIENTO
# ------------------------------------------------------------
def countingSort(arreglo):
    """
    Ordena una lista de números enteros.

    Parámetros:
        arreglo: lista de enteros (acepta negativos y repetidos)

    Retorna:
        Una lista nueva con los números ordenados.
    """
    # Una lista vacía ya está ordenada
    if len(arreglo) == 0:
        return []

    minimo = min(arreglo)
    maximo = max(arreglo)

    b = [0] * len(arreglo)            # Lista donde irá el resultado
    c = [0] * (maximo - minimo + 1)   # Un contador por cada número posible

    # Paso 1: cuenta cuántas veces aparece cada número.
    # Se resta el mínimo para que los negativos también tengan
    # un índice válido (el menor siempre queda en el índice 0).
    for numero in arreglo:
        c[numero - minimo] += 1

    # Paso 2: acumula los conteos. Ahora cada contador indica
    # cuántos números son menores o iguales a ese valor.
    for i in range(1, len(c)):
        c[i] += c[i - 1]

    # Paso 3: coloca cada número en su posición final.
    # Se recorre al revés para que los repetidos mantengan
    # el orden que tenían en la lista original.
    for numero in reversed(arreglo):
        c[numero - minimo] -= 1
        b[c[numero - minimo]] = numero

    return b

# ------------------------------------------------------------
# SECCIÓN 2: PRUEBAS
# ------------------------------------------------------------
# Este bloque solo corre al ejecutar este archivo directamente,
# no cuando otro archivo lo importa.
if __name__ == "__main__":
    pruebas = {
        "Normal": [1, 3, 2, 4, 8, 8, 11, 7, 3],
        "Con negativos": [3, -1, 0, -5, 2],
        "Todos iguales": [4, 4, 4],
        "Vacía": [],
    }

    for nombre, lista in pruebas.items():
        print(nombre, "->", countingSort(lista))
