# Realme Watch 5 · Resultados físicos v8.3

Rama codex/watch5-v8.3-reabrir, commit 87d6373877bbac2484ff1899ad0575fc1923d47d. Compilación completa mainline debug en 15 min 31 s. Pasaron 41 pruebas sin errores ni omisiones. WatchExpandTest 8, WatchLandscapeTest 19, WatchPhotoHistoryTest 5 y WatchVoiceTest 9.

Actualización en el sitio de 262 a 263, firma coincidente, versión 2026.12.0-watch5-v8.3 confirmada en el Pixel 9 Pro XL. Se conservó la preferencia de fotos privadas. Solo se usaron imágenes sintéticas.

## Control sin nuevo aviso

El usuario vio la estrella. Al volver al mismo aviso, seguía visible pero ya no ofrecía Ampliar. No se observó otra selección BLE de ese aviso ni una repetición filtrada. El historial mantuvo 3 de 30 entradas. Esto describe lo observado en este reloj, sin establecer una limitación universal del firmware.

## Volver a ver activado

El segundo grupo elevó el contador a 6. Las cinco selecciones de la posición 1 fueron aceptadas, con una nueva notificación local encolada después de cada limpieza. El usuario confirmó que pudo ver todas las imágenes, incluida la estrella repetida. Funcionó la reapertura inmediata y también tras pasar por las otras dos imágenes.

| Ensayo | Imagen | Segundos de showing a RECOVER | Bytes temporales |
| --- | --- | ---: | ---: |
| Control | Estrella | 15,067 | 22 770 |
| 1 | Estrella | 15,069 | 22 770 |
| 2 | Estrella repetida | 15,068 | 22 770 |
| 3 | Paisaje | 15,086 | 14 171 |
| 4 | Balón | 15,084 | 35 147 |
| 5 | Estrella repetida | 15,102 | 22 770 |

En los seis ciclos se verificaron la restauración de cw2.iwf, siete carátulas finales, copia ausente y 10 189 190 bytes libres, iguales al inicio. Sin ampliaciones espontáneas observadas. El contador final fue 6 de 30, sin duplicar entradas por reapertura. Volver a avisar quedó desmarcado al terminar.

La ampliación real ya fue confirmada por el usuario en v8.1. No se probaron adjuntos privados en v8.3. La prioridad siguiente es la reproducción de notas de voz en el altavoz del reloj. Las pruebas unitarias de voz no demuestran reproducción física.
