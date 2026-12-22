# ============================================================
# BOGO SORT (ORDENAMIENTO AL AZAR)
# ============================================================
# Qué hace: ordena una lista de menor a mayor probando al azar.
# Cómo: intercambia dos números elegidos al azar y revisa si la
#       lista quedó ordenada. Si no, lo intenta otra vez.
# Variante: el bogo sort clásico mezcla toda la lista en cada
#       intento; esta versión solo intercambia dos números.
# Importante: modifica la lista original.
# Limitación: es solo educativo. Con pocos números más, el
#       tiempo crece demasiado, así que no se usa en la práctica.
# ============================================================

import random


# ------------------------------------------------------------
# SECCIÓN 1: VERIFICACIÓN
# ------------------------------------------------------------
def verificar(arreglo):
    """Devuelve True si la lista está ordenada de menor a mayor."""
    for i in range(0, len(arreglo) - 1):
        if arreglo[i] > arreglo[i + 1]:
            return False
    return True


# ------------------------------------------------------------
# SECCIÓN 2: ORDENAMIENTO
# ------------------------------------------------------------
def ordenar(arreglo):
    """
    Ordena la lista con intercambios al azar.

    Retorna:
        La lista ordenada y la cantidad de intentos que necesitó.
    """
    intentos = 0

    while not verificar(arreglo):
        # Elige dos posiciones al azar e intercambia sus números
        pos_a = random.randint(0, len(arreglo) - 1)
        pos_b = random.randint(0, len(arreglo) - 1)
        arreglo[pos_a], arreglo[pos_b] = arreglo[pos_b], arreglo[pos_a]
        intentos += 1

    return arreglo, intentos


# ------------------------------------------------------------
# SECCIÓN 3: PRUEBAS
# ------------------------------------------------------------
# Se usan listas cortas porque cada número extra
# aumenta mucho la cantidad de intentos.
if __name__ == "__main__":
    pruebas = [
        [4, 5, 1, 2, 3, -1],
        [2, 1, 2],  # Con repetidos
        [],         # Lista vacía
    ]

    for lista in pruebas:
        ordenada, intentos = ordenar(lista)
        print(ordenada, "-> intentos:", intentos)