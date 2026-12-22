# ============================================================
# QUICKSORT CON PIVOTE AL AZAR Y TRES PARTES
# ============================================================
# Qué hace: ordena una lista de menor a mayor.
# Cómo: elige un pivote al azar y separa la lista en tres partes:
#       menores, iguales y mayores. Luego repite el proceso
#       en los menores y en los mayores (recursión).
# Importante: modifica la lista original, no crea una nueva.
# ============================================================

import random

# ------------------------------------------------------------
# SECCIÓN 1: PARTICIÓN EN TRES PARTES
# ------------------------------------------------------------
def partition(arr, low, high):
    """
    Separa un tramo de la lista en menores, iguales y mayores
    que el pivote.

    Parámetros:
        arr: lista que se va a ordenar
        low: índice donde empieza el tramo
        high: índice donde termina el tramo

    Retorna:
        Dos índices: dónde empiezan y dónde terminan los números
        iguales al pivote.
    """
    pivot = arr[random.randint(low, high)]  # Pivote al azar
    menor = low    # Aquí se coloca el siguiente número menor
    i = low        # Número que se está revisando
    mayor = high   # Aquí se coloca el siguiente número mayor

    while i <= mayor:
        if arr[i] < pivot:
            # Es menor: se envía a la izquierda
            arr[i], arr[menor] = arr[menor], arr[i]
            menor += 1
            i += 1
        elif arr[i] > pivot:
            # Es mayor: se envía a la derecha.
            # i no avanza, porque falta revisar el número que llegó
            arr[i], arr[mayor] = arr[mayor], arr[i]
            mayor -= 1
        else:
            # Es igual al pivote: se queda en el centro
            i += 1

    return menor, mayor

# ------------------------------------------------------------
# SECCIÓN 2: ORDENAMIENTO RECURSIVO
# ------------------------------------------------------------
def quickSort(arr, low, high):
    """
    Ordena la lista entre los índices low y high.

    Caso base: si el tramo tiene 0 o 1 elemento, ya está ordenado.
    """
    if low < high:
        inicio, fin = partition(arr, low, high)
        quickSort(arr, low, inicio - 1)  # Ordena los menores
        quickSort(arr, fin + 1, high)    # Ordena los mayores

# ------------------------------------------------------------
# SECCIÓN 3: PRUEBAS
# ------------------------------------------------------------
# Este bloque solo corre al ejecutar este archivo directamente,
# no cuando otro archivo lo importa.
if __name__ == "__main__":
    pruebas = {
        "Normal": [10, 7, 8, 9, 1, 5],
        "Con repetidos": [5, 2, 2, 8, 5, 1, 5],
        "Vacía": [],
        "2000 ya ordenados": list(range(2000)),
        "2000 iguales": [7] * 2000,
    }

    for nombre, lista in pruebas.items():
        esperado = sorted(lista)
        quickSort(lista, 0, len(lista) - 1)
        print(nombre, "->", "Correcto" if lista == esperado else "Error")
