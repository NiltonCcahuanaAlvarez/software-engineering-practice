# ============================================================
# BUCKET SORT (ORDENAMIENTO POR CUBETAS)
# ============================================================
# Qué hace: ordena una lista de números de menor a mayor.
# Cómo: reparte los números en grupos llamados cubetas, ordena
#       cada cubeta y luego las une en orden.
# Importante: devuelve una lista nueva, no modifica la original.
# Usa: insertion_sort.py para ordenar cada cubeta.
# ============================================================

from insertion_sort import insertion_sort


# ------------------------------------------------------------
# SECCIÓN 1: ORDENAMIENTO
# ------------------------------------------------------------
def bucketSort(arreglo):
    """
    Ordena una lista de números.

    Parámetros:
        arreglo: lista de números (acepta decimales y negativos)

    Retorna:
        Una lista nueva con los números ordenados.
    """
    # Una lista vacía ya está ordenada
    if len(arreglo) == 0:
        return []

    n = len(arreglo)
    minimo = min(arreglo)
    maximo = max(arreglo)

    # Si todos son iguales, ya está ordenada. Además, evita
    # dividir entre cero en el paso 2.
    if minimo == maximo:
        return arreglo.copy()

    # Paso 1: crea una cubeta vacía por cada número de la lista
    cubetas = [[] for _ in range(n)]

    # Paso 2: reparte los números. La proporción va de 0 (el menor)
    # a 1 (el mayor), así la posición siempre existe.
    for numero in arreglo:
        proporcion = (numero - minimo) / (maximo - minimo)
        posicion = int(proporcion * (n - 1))
        cubetas[posicion].append(numero)

    # Paso 3: ordena cada cubeta y las une
    resultado = []
    for cubeta in cubetas:
        resultado += insertion_sort(cubeta)

    return resultado


# ------------------------------------------------------------
# SECCIÓN 2: PRUEBAS
# ------------------------------------------------------------
if __name__ == "__main__":
    print(bucketSort([0.1, 0.3, 0.4, 0.23, 0.39, 0.28, 0.75, 0.92, 0.89]))
    print(bucketSort([25, 3, -7, 40, 3]))  # Mayores que 1 y negativos
    print(bucketSort([5, 5, 5]))           # Todos iguales
    print(bucketSort([]))                  # Lista vacía