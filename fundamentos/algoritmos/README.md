# Algoritmos en Python

Implementación de algoritmos de ordenamiento, búsqueda y recursión, con una
comparación de sus tiempos de ejecución.

Esta práctica forma parte de mi formación autodidacta mediante cursos. Programé los ejercicios a mano y después corregí errores y documenté el código
con apoyo de IA.

## Ordenamiento

| Algoritmo | Archivo | Mejor caso | Promedio | Peor caso | Estable |
|---|---|---|---|---|---|
| Insertion sort | `insertion_sort.py` | O(n) | O(n²) | O(n²) | Sí |
| Selection sort | `selection_sort.py` | O(n²) | O(n²) | O(n²) | No |
| Merge sort | `merge_sort.py` | O(n log n) | O(n log n) | O(n log n) | Sí |
| Quicksort (Hoare) | `quick_sort_hoare.py` | O(n log n) | O(n log n) | O(n²) | No |
| Quicksort (tres partes) | `quick_sort_tres_partes.py` | O(n) | O(n log n) | O(n²) | No |
| Counting sort | `counting_sort.py` | O(n + k) | O(n + k) | O(n + k) | Sí |
| Bucket sort | `bucket_sort.py` | O(n) | O(n) | O(n²) | Sí |
| Bogo sort | `bogo_sort.py` | O(n) | Factorial | Sin límite | No |

- **n**: cantidad de elementos. **k**: distancia entre el menor y el mayor.
- **Estable**: los elementos iguales mantienen su orden original.
- El promedio de bucket sort supone números repartidos de manera uniforme.

## Búsqueda

| Algoritmo | Archivo | Peor caso |
|---|---|---|
| Binaria con ciclo | `busqueda_binaria.py` | O(log n) |
| Binaria recursiva | `busqueda_binaria_recursiva.py` | O(log n) |
| Máximo y mínimo | `maximo_minimo.py` | O(n) |

## Recursión

| Ejercicio | Archivo |
|---|---|
| Fibonacci | `fibonacci_recursivo.py` |
| Multiplicación con sumas | `multiplicacion_recursiva.py` |
| Potencia | `potencia_recursiva.py` |
| Interés compuesto | `interes_compuesto.py` |

## Comparación de tiempos

Insertion, selection, merge y quicksort (tres partes) ordenan la misma lista, con tamaños de 10 a 2000 elementos.

![Comparación de tiempos](comparacion.png)

## Errores corregidos

| Archivo | Problema | Solución |
|---|---|---|
| `quick_sort_hoare.py` | Recursión infinita con números repetidos | Partición de Hoare |
| `quick_sort_tres_partes.py` | Fallaba con 2000 números ordenados o iguales | Pivote al azar y tres partes |
| `counting_sort.py` | Dejaba un `nan` y fallaba con negativos | Índices calculados desde el mínimo |
| `bucket_sort.py` | Fallaba con números mayores que 1 | Cubetas según el mínimo y el máximo |
| `comparacion.py` | Cada algoritmo ordenaba una lista distinta | Todos usan la misma lista |
| Archivos de recursión | No terminaban con algunos valores | Casos base y validaciones |

## Limitaciones

- `quick_sort_hoare.py` usa el primer elemento como pivote y puede superar el
  límite de recursión con listas grandes ya ordenadas.
- `counting_sort.py` solo acepta enteros.
- `fibonacci_recursivo.py` repite cálculos y es lento con posiciones altas.

## Cómo ejecutar

```bash
python quick_sort_hoare.py
```

Para generar el gráfico:

```bash
python -m pip install -r requirements.txt
python comparacion.py
```
