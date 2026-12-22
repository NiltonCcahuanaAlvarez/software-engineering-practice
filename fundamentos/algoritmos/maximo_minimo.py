# ============================================================
# BÚSQUEDA SECUENCIAL DEL MÁXIMO Y EL MÍNIMO
# ============================================================
# Qué hace: encuentra el número mayor y el menor de una lista.
# Cómo: revisa los números uno por uno y guarda el mayor y el
#       menor que ha visto hasta ese momento.
# Ventaja: la lista no necesita estar ordenada.
# ============================================================


# ------------------------------------------------------------
# SECCIÓN 1: BÚSQUEDA
# ------------------------------------------------------------
def busqueda_max_min(arreglo):
    """
    Busca el número mayor y el menor de una lista.

    Retorna:
        Dos valores: el máximo y el mínimo.
        Si la lista está vacía, devuelve None y None.
    """
    if len(arreglo) == 0:
        return None, None

    # Empieza suponiendo que el primero es el mayor y el menor
    maximo = arreglo[0]
    minimo = arreglo[0]

    for numero in arreglo:
        if numero > maximo:
            maximo = numero
        elif numero < minimo:
            minimo = numero

    return maximo, minimo


# ------------------------------------------------------------
# SECCIÓN 2: PRUEBAS
# ------------------------------------------------------------
if __name__ == "__main__":
    pruebas = [
        [3, 4, 5, 2, 1, 2, 40, 2, 3, 4, 9, 3, 6],
        [-8, -3, -15],  # Solo negativos
        [7],            # Un solo número
        [],             # Lista vacía
    ]

    for lista in pruebas:
        maximo, minimo = busqueda_max_min(lista)
        print("Máximo:", maximo, "| Mínimo:", minimo)