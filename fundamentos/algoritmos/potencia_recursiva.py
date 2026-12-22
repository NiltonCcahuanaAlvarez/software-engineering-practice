# ============================================================
# POTENCIA RECURSIVA
# ============================================================
# Qué hace: calcula a elevado a la b.
# Cómo: multiplica "a" por sí mismo una cantidad de "b" veces.
#       Ejemplo: 2^4 = 2 x 2^3 = 2 x 2 x 2^2...
# Requisito: b debe ser un número entero.
# Limitación: con b muy grande (cerca de 1000) da
#       RecursionError, porque hace una llamada por cada
#       multiplicación.
# ============================================================


# ------------------------------------------------------------
# SECCIÓN 1: CÁLCULO
# ------------------------------------------------------------
def potencia(a, b):
    """Devuelve a elevado a la b."""
    # Caso base: todo número elevado a 0 es 1
    if b == 0:
        return 1

    # Exponente negativo: 2^(-3) es lo mismo que 1 / 2^3
    if b < 0:
        if a == 0:
            raise ValueError("0 no se puede elevar a un número negativo")
        return 1 / potencia(a, -b)

    # Caso recursivo: multiplica por "a" y resta 1 a "b"
    return a * potencia(a, b - 1)


# ------------------------------------------------------------
# SECCIÓN 2: PRUEBAS
# ------------------------------------------------------------
if __name__ == "__main__":
    print("2^4 =", potencia(2, 4))
    print("5^0 =", potencia(5, 0))
    print("2^-3 =", potencia(2, -3))
    print("(-3)^3 =", potencia(-3, 3))

    # Prueba con un valor no válido
    try:
        potencia(0, -1)
    except ValueError as error:
        print("0^-1:", error)