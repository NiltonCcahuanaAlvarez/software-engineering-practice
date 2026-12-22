# ============================================================
# INSERTION SORT (ORDENAMIENTO POR INSERCIÓN)
# ============================================================
# Qué hace: ordena una lista de menor a mayor.
# Cómo: toma cada número y lo mueve hacia la izquierda
#       hasta que queda en su lugar.
# Importante: devuelve una lista nueva, no modifica la original.
# ============================================================


# ------------------------------------------------------------
# SECCIÓN 1: ORDENAMIENTO
# ------------------------------------------------------------
def insertion_sort(arreglo):
    """Devuelve una lista nueva con los elementos ordenados."""
    arreglo_ord = arreglo.copy()

    for i in range(1, len(arreglo_ord)):
        j = i

        # Mueve el número a la izquierda mientras sea menor
        # que el que tiene al lado
        while j >= 1 and arreglo_ord[j] < arreglo_ord[j - 1]:
            arreglo_ord[j], arreglo_ord[j - 1] = arreglo_ord[j - 1], arreglo_ord[j]
            j -= 1

    return arreglo_ord


# ------------------------------------------------------------
# SECCIÓN 2: PRUEBAS
# ------------------------------------------------------------
if __name__ == "__main__":
    print(insertion_sort([10, 20, 40, -4, 12, 1, 2, 3, 4, 8, -9]))
    print(insertion_sort([5, 2, 2, 5]))  # Con repetidos
    print(insertion_sort([]))            # Lista vacía