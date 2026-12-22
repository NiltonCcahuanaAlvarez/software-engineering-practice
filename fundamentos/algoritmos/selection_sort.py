# ============================================================
# SELECTION SORT (ORDENAMIENTO POR SELECCIÓN)
# ============================================================
# Qué hace: ordena una lista de menor a mayor.
# Cómo: busca el número más pequeño de la parte sin ordenar
#       y lo coloca al inicio de esa parte.
# Importante: devuelve una lista nueva, no modifica la original.
# ============================================================


# ------------------------------------------------------------
# SECCIÓN 1: ORDENAMIENTO
# ------------------------------------------------------------
def selection_sort(arreglo):
    """Devuelve una lista nueva con los elementos ordenados."""
    arreglo_ord = arreglo.copy()

    for i in range(0, len(arreglo_ord) - 1):
        pos_min = i  # Posición del menor encontrado hasta ahora

        # Busca si hay un número menor en el resto de la lista
        for j in range(i + 1, len(arreglo_ord)):
            if arreglo_ord[j] < arreglo_ord[pos_min]:
                pos_min = j

        # Coloca el menor en su lugar, solo si no estaba ahí
        if pos_min != i:
            arreglo_ord[i], arreglo_ord[pos_min] = arreglo_ord[pos_min], arreglo_ord[i]

    return arreglo_ord


# ------------------------------------------------------------
# SECCIÓN 2: PRUEBAS
# ------------------------------------------------------------
if __name__ == "__main__":
    print(selection_sort([10, 1, 2, 3, -4, 12, 15, 22, 8, 9, 0]))
    print(selection_sort([5, 2, 2, 5]))  # Con repetidos
    print(selection_sort([]))            # Lista vacía