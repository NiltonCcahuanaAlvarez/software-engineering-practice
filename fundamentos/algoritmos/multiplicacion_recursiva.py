# ============================================================
# MULTIPLICACIÓN RECURSIVA
# ============================================================
# Qué hace: multiplica dos números usando solo sumas.
# Cómo: a x b es sumar "a" una cantidad de "b" veces.
#       Ejemplo: 5 x 3 = 5 + (5 x 2) = 5 + 5 + (5 x 1)...
# Requisito: b debe ser un número entero.
# Limitación: con b muy grande (cerca de 1000) da
#       RecursionError, porque hace una llamada por cada suma.
# ============================================================


# ------------------------------------------------------------
# SECCIÓN 1: CÁLCULO
# ------------------------------------------------------------
def multiplicacion(a, b):
    """Devuelve a x b usando sumas sucesivas."""
    # Caso base: todo número multiplicado por 0 es 0
    if b == 0:
        return 0

    # Si b es negativo, cambia el signo de los dos números.
    # El resultado es el mismo: 5 x (-3) = (-5) x 3
    if b < 0:
        return multiplicacion(-a, -b)

    # Caso recursivo: suma "a" una vez y resta 1 a "b"
    return a + multiplicacion(a, b - 1)


# ------------------------------------------------------------
# SECCIÓN 2: PRUEBAS
# ------------------------------------------------------------
if __name__ == "__main__":
    print("5 x 6 =", multiplicacion(5, 6))
    print("5 x -3 =", multiplicacion(5, -3))
    print("-4 x -2 =", multiplicacion(-4, -2))
    print("7 x 0 =", multiplicacion(7, 0))