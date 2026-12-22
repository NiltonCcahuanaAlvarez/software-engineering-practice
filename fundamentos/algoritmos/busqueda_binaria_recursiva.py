# ============================================================
# BÚSQUEDA BINARIA (VERSIÓN RECURSIVA)
# ============================================================
# Qué hace: busca un número en una lista ordenada.
# Cómo: revisa el número del medio y se llama a sí misma con
#       la mitad donde sí puede estar (recursión).
# Requisito: la lista debe estar ordenada de menor a mayor.
# ============================================================


# ------------------------------------------------------------
# SECCIÓN 1: BÚSQUEDA
# ------------------------------------------------------------
def busqueda_binaria(arreglo, inicio, fin, x):
    """
    Busca un número entre dos posiciones de una lista ordenada.

    Parámetros:
        arreglo: lista ordenada de menor a mayor
        inicio: posición donde empieza la búsqueda
        fin: posición donde termina la búsqueda
        x: número que se busca

    Retorna:
        La posición del número, o -1 si no está en la lista.
    """
    # Caso base: ya no quedan elementos por revisar
    if inicio > fin:
        return -1

    mitad = (inicio + fin) // 2

    if arreglo[mitad] == x:
        return mitad  # Encontrado
    elif x < arreglo[mitad]:
        return busqueda_binaria(arreglo, inicio, mitad - 1, x)  # Izquierda
    else:
        return busqueda_binaria(arreglo, mitad + 1, fin, x)     # Derecha


# ------------------------------------------------------------
# SECCIÓN 2: PRUEBAS
# ------------------------------------------------------------
if __name__ == "__main__":
    numeros = [1, 2, 3, 4, 5, 6, 7, 9, 10]
    ultimo = len(numeros) - 1

    print("Buscar 2:", busqueda_binaria(numeros, 0, ultimo, 2))    # Sí está
    print("Buscar 10:", busqueda_binaria(numeros, 0, ultimo, 10))  # El último
    print("Buscar 8:", busqueda_binaria(numeros, 0, ultimo, 8))    # No está
    print("Lista vacía:", busqueda_binaria([], 0, -1, 5))