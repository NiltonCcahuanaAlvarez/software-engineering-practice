# ============================================================
# MERGE SORT (ORDENAMIENTO POR MEZCLA)
# ============================================================
# Qué hace: ordena una lista de números de menor a mayor.
# Cómo: divide la lista en mitades hasta tener partes de un
#       elemento y luego las une en orden (recursión).
# Importante: modifica la lista original, no crea una nueva.
# ============================================================


# ------------------------------------------------------------
# SECCIÓN 1: MEZCLA DE DOS PARTES ORDENADAS
# ------------------------------------------------------------
def merge(arreglo, p, q, r):
    """
    Une dos partes ya ordenadas de la lista.

    Parámetros:
        arreglo: lista que se va a ordenar
        p: índice donde empieza la primera parte
        q: índice donde termina la primera parte
        r: índice donde termina la segunda parte
    """
    left = arreglo[p:q + 1]
    right = arreglo[q + 1:r + 1]

    # El infinito marca el final de cada parte: como ningún número
    # es mayor, cuando una parte se acaba se sigue con la otra
    left.append(float("inf"))
    right.append(float("inf"))

    i = 0  # Posición en la parte izquierda
    j = 0  # Posición en la parte derecha

    for k in range(p, r + 1):
        # Toma el menor de los dos. Si son iguales, toma el de la
        # izquierda para mantener el orden original de los repetidos
        if left[i] <= right[j]:
            arreglo[k] = left[i]
            i += 1
        else:
            arreglo[k] = right[j]
            j += 1


# ------------------------------------------------------------
# SECCIÓN 2: ORDENAMIENTO RECURSIVO
# ------------------------------------------------------------
def merge_sort(arreglo, p, r):
    """
    Ordena la lista entre los índices p y r.

    Caso base: si el tramo tiene 0 o 1 elemento, ya está ordenado.
    """
    if p < r:
        q = (p + r) // 2               # Punto medio
        merge_sort(arreglo, p, q)      # Ordena la mitad izquierda
        merge_sort(arreglo, q + 1, r)  # Ordena la mitad derecha
        merge(arreglo, p, q, r)        # Une las dos mitades


# ------------------------------------------------------------
# SECCIÓN 3: PRUEBAS
# ------------------------------------------------------------
if __name__ == "__main__":
    pruebas = [
        [1, 5, 2, 4, 19, 9, 22, 15, 18],
        [5, 2, 2, 5],  # Con repetidos
        [],            # Lista vacía
    ]

    for lista in pruebas:
        merge_sort(lista, 0, len(lista) - 1)
        print(lista)