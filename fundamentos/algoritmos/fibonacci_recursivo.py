# ============================================================
# FIBONACCI CON RECURSIÓN HACIA ATRÁS
# ============================================================
# Qué hace: calcula un número de la serie de Fibonacci:
#       0, 1, 1, 2, 3, 5, 8, 13...
# Cómo: cada número es la suma de los dos anteriores, así que
#       la función se llama a sí misma con n-1 y n-2.
# Hacia atrás: primero baja hasta el caso base y suma al volver.
# Limitación: repite muchos cálculos, por eso es lenta con
#       números grandes (por ejemplo, más de 35).
# ============================================================


# ------------------------------------------------------------
# SECCIÓN 1: CÁLCULO
# ------------------------------------------------------------
def fibonacci(n):
    """
    Devuelve el número que está en la posición n de la serie.

    La posición empieza en 0 y no puede ser negativa.
    """
    if n < 0:
        raise ValueError("La posición no puede ser negativa")

    # Casos base: los dos primeros números de la serie
    if n == 0:
        return 0
    if n == 1:
        return 1

    # Caso recursivo: suma los dos números anteriores
    return fibonacci(n - 1) + fibonacci(n - 2)


# ------------------------------------------------------------
# SECCIÓN 2: PRUEBAS
# ------------------------------------------------------------
if __name__ == "__main__":
    print("Posición 5:", fibonacci(5))
    print("Primeros 10:", [fibonacci(i) for i in range(10)])

    # Prueba con un valor no válido
    try:
        fibonacci(-1)
    except ValueError as error:
        print("Posición -1:", error)