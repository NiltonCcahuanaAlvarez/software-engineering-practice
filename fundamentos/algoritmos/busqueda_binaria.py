# ============================================================
# BÚSQUEDA BINARIA (VERSIÓN CON CICLO)
# ============================================================
# Qué hace: busca un número en una lista ordenada.
# Cómo: revisa el número del medio y descarta la mitad donde
#       no puede estar. Repite hasta encontrarlo o quedarse
#       sin elementos.
# Requisito: la lista debe estar ordenada de menor a mayor.
# ============================================================


# ------------------------------------------------------------
# SECCIÓN 1: BÚSQUEDA
# ------------------------------------------------------------
def busqueda_binaria(arreglo, x):
    """
    Busca un número en una lista ordenada.

    Parámetros:
        arreglo: lista ordenada de menor a mayor
        x: número que se busca

    Retorna:
        La posición del número, o -1 si no está en la lista.
    """
    inicio = 0
    fin = len(arreglo) - 1

    while inicio <= fin:
        mitad = (inicio + fin) // 2

        if arreglo[mitad] == x:
            return mitad          # Encontrado
        elif x < arreglo[mitad]:
            fin = mitad - 1       # Descarta la mitad derecha
        else:
            inicio = mitad + 1    # Descarta la mitad izquierda

    return -1  # No está en la lista


# ------------------------------------------------------------
# SECCIÓN 2: PRUEBAS
# ------------------------------------------------------------
if __name__ == "__main__":
    numeros = [1, 2, 3, 4, 5, 7, 8, 9, 11, 13, 15, 18, 19, 21, 23]

    print("Buscar 21:", busqueda_binaria(numeros, 21))  # Sí está
    print("Buscar 1:", busqueda_binaria(numeros, 1))    # El primero
    print("Buscar 6:", busqueda_binaria(numeros, 6))    # No está
    print("Lista vacía:", busqueda_binaria([], 5))