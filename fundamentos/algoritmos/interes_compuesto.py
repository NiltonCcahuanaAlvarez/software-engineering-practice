# ============================================================
# INTERÉS COMPUESTO CON RECURSIÓN
# ============================================================
# Qué hace: calcula cuánto dinero se tendrá después de varios
#       periodos con una tasa de interés fija.
# Cómo: en cada periodo, el dinero se multiplica por (1 + tasa).
# Compara dos formas de recursión:
#       - Hacia atrás: calcula el resultado al volver.
#       - Hacia adelante: lleva el resultado en cada llamada.
# ============================================================


# ------------------------------------------------------------
# SECCIÓN 1: RECURSIÓN HACIA ATRÁS
# ------------------------------------------------------------
def interes_atras(inversion, tasa, periodos):
    """
    Calcula el monto final con recursión hacia atrás.

    Parámetros:
        inversion: dinero inicial
        tasa: interés por periodo en decimal (0.05 es 5 %)
        periodos: cantidad de periodos, desde 0
    """
    if periodos < 0:
        raise ValueError("Los periodos no pueden ser negativos")

    # Caso base: sin periodos, el dinero no cambia
    if periodos == 0:
        return inversion

    # Primero calcula el periodo anterior y luego aplica el interés
    return interes_atras(inversion, tasa, periodos - 1) * (1 + tasa)


# ------------------------------------------------------------
# SECCIÓN 2: RECURSIÓN HACIA ADELANTE
# ------------------------------------------------------------
def interes_adelante(inversion, tasa, periodos):
    """
    Calcula el monto final con recursión hacia adelante.

    Usa los mismos parámetros que interes_atras.
    """
    if periodos < 0:
        raise ValueError("Los periodos no pueden ser negativos")

    # Caso base: "inversion" ya tiene acumulado todo el interés
    if periodos == 0:
        return inversion

    # Aplica el interés ahora y pasa el nuevo monto a la siguiente
    return interes_adelante(inversion * (1 + tasa), tasa, periodos - 1)


# ------------------------------------------------------------
# SECCIÓN 3: PRUEBAS
# ------------------------------------------------------------
if __name__ == "__main__":
    # :.2f muestra el número con dos decimales
    print(f"Hacia atrás: {interes_atras(10000, 0.05, 30):.2f}")
    print(f"Hacia adelante: {interes_adelante(10000, 0.05, 30):.2f}")
    print(f"Con 0 periodos: {interes_atras(10000, 0.05, 0):.2f}")
    print(f"Con tasa de 8 %: {interes_adelante(10000, 0.08, 10):.2f}")

    # Prueba con un valor no válido
    try:
        interes_atras(10000, 0.05, -1)
    except ValueError as error:
        print("Con -1 periodos:", error)