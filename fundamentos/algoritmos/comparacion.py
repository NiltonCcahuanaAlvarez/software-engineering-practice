# ============================================================
# COMPARACIÓN DE ALGORITMOS DE ORDENAMIENTO
# ============================================================
# Qué hace: mide cuánto tarda cada algoritmo en ordenar listas
#       de distintos tamaños y muestra los tiempos en un gráfico.
# Requiere: matplotlib
# Resultado: guarda el gráfico en comparacion.png
# ============================================================

import random
import time

import matplotlib.pyplot as plt

import insertion_sort
import merge_sort
import quick_sort_tres_partes
import selection_sort

# ------------------------------------------------------------
# SECCIÓN 1: CONFIGURACIÓN
# ------------------------------------------------------------
TAMANIOS = [10, 100, 500, 1000, 2000]

# Cada nombre apunta a la función que ordena la lista.
# Merge sort y quicksort también necesitan los índices
# de inicio y final.
ALGORITMOS = {
    "Insertion sort": lambda a: insertion_sort.insertion_sort(a),
    "Selection sort": lambda a: selection_sort.selection_sort(a),
    "Merge sort": lambda a: merge_sort.merge_sort(a, 0, len(a) - 1),
    "Quicksort": lambda a: quick_sort_tres_partes.quickSort(a, 0, len(a) - 1),
}


# ------------------------------------------------------------
# SECCIÓN 2: MEDICIÓN DE TIEMPOS
# ------------------------------------------------------------
def medir(ordenar, lista):
    """Devuelve los segundos que tarda una función en ordenar una lista."""
    copia = lista.copy()  # Se usa una copia para no alterar la original
    inicio = time.perf_counter()
    ordenar(copia)
    return time.perf_counter() - inicio


def comparar():
    """Mide todos los algoritmos con las mismas listas."""
    tiempos = {nombre: [] for nombre in ALGORITMOS}

    for tamanio in TAMANIOS:
        print(f"Midiendo listas de tamaño {tamanio}")
        lista = [random.randint(0, 10 * tamanio) for _ in range(tamanio)]

        for nombre, ordenar in ALGORITMOS.items():
            tiempos[nombre].append(medir(ordenar, lista))

    return tiempos


# ------------------------------------------------------------
# SECCIÓN 3: GRÁFICO
# ------------------------------------------------------------
def graficar(tiempos):
    """Dibuja los tiempos, guarda la imagen y luego la muestra."""
    plt.figure(dpi=150)

    for nombre, valores in tiempos.items():
        plt.plot(TAMANIOS, valores, marker="o", label=nombre)

    plt.title("Comparación de algoritmos de ordenamiento")
    plt.xlabel("Cantidad de elementos")
    plt.ylabel("Tiempo (segundos)")
    plt.grid()
    plt.legend()

    # Primero se guarda y después se muestra: al cerrar la ventana,
    # el gráfico se pierde y la imagen saldría en blanco.
    plt.savefig("comparacion.png")
    plt.show()


# ------------------------------------------------------------
# SECCIÓN 4: EJECUCIÓN
# ------------------------------------------------------------
if __name__ == "__main__":
    graficar(comparar())