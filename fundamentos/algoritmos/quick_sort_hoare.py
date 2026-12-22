# ============================================================
# QUICKSORT CON PARTICIÓN DE HOARE
# ============================================================
# Qué hace: ordena una lista de menor a mayor.
# Cómo: elige un pivote, separa la lista en dos partes
#       y repite el proceso en cada parte (recursión).
# Importante: modifica la lista original, no crea una nueva.
# Limitación: con listas muy grandes ya ordenadas puede dar
#       RecursionError, porque el pivote siempre es el primero.
# ============================================================

# ------------------------------------------------------------
# SECCIÓN 1: PARTICIÓN
# ------------------------------------------------------------
def partition(arreglo, p, r):
    """
    Divide un tramo de la lista en dos partes usando un pivote.

    Parámetros:
        arreglo: lista que se va a ordenar
        p: índice donde empieza el tramo
        r: índice donde termina el tramo

    Retorna:
        El índice donde se divide el tramo. A la izquierda quedan
        los menores o iguales al pivote; a la derecha, los mayores
        o iguales.
    """
    x = arreglo[p]  # Pivote: el primer elemento del tramo
    i = p - 1       # Empieza un lugar antes del inicio
    j = r + 1       # Empieza un lugar después del final

    while True:
        # Avanza hasta encontrar un número mayor o igual al pivote
        i += 1
        while arreglo[i] < x:
            i += 1

        # Retrocede hasta encontrar un número menor o igual al pivote
        j -= 1
        while arreglo[j] > x:
            j -= 1

        # Si los índices se encontraron o cruzaron, terminó la división
        if i >= j:
            return j

        # Intercambia los dos números que estaban en el lado equivocado
        arreglo[i], arreglo[j] = arreglo[j], arreglo[i]

# ------------------------------------------------------------
# SECCIÓN 2: ORDENAMIENTO RECURSIVO
# ------------------------------------------------------------
def quickSort(arreglo, p, r):
    """
    Ordena la lista entre los índices p y r.

    Caso base: si el tramo tiene 0 o 1 elemento, ya está ordenado.
    """
    if p < r:
        q = partition(arreglo, p, r)   # Divide el tramo en dos
        quickSort(arreglo, p, q)       # Ordena la parte izquierda
        quickSort(arreglo, q + 1, r)   # Ordena la parte derecha

# ------------------------------------------------------------
# SECCIÓN 3: PRUEBAS
# ------------------------------------------------------------
# Este bloque solo corre al ejecutar este archivo directamente,
# no cuando otro archivo lo importa.
if __name__ == "__main__":
    pruebas = [
        [1, 30, 80, 5, 2, 4, 19, 9, 22, 15, 18],  # Sin repetidos
        [2, 2],                                   # Todos iguales
        [5, 2, 2, 8, 5, 1, 5],                    # Con repetidos
        [],                                       # Lista vacía
    ]

    for lista in pruebas:
        quickSort(lista, 0, len(lista) - 1)
        print(lista)