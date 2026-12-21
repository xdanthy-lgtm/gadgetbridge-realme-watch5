# Realme Watch 5 · Resultados de la v7.1

## Alcance y compilación

Se siguió [PRUEBA-v7.1.md](PRUEBA-v7.1.md) sobre el commit `9851cd12ef352c65d3f8b8ba0708c73b9b5f99ee` con un Pixel 9 Pro XL y un Realme Watch 5. Gradle completó `:app:assembleMainlineDebug` y `:app:testMainlineDebugUnitTest` con filtro `*WatchLandscapeTest`. Pasaron las 11 pruebas, sin errores ni omisiones. Hubo advertencias de APIs obsoletas.

La firma coincidió con la de la v7 instalada. ADB actualizó el paquete `nodomain.freeyourgadget.gadgetbridge.watchlab` de 258 a 259 mediante instalación en el sitio y confirmó la versión `2026.12.0-watch5-v7.1`. Se restableció el enlace BLE. Se verificó la presencia de los cuatro botones de prueba, restauración y limpieza. No hizo falta activar los controles de emergencia.

## Cómo funciona la ampliación

El aviso local «Paisaje · Watch 5» contiene una miniatura sintética. La ampliación usa una carátula IWF temporal de 390 × 450 y 11 623 bytes. El visor no agranda el icono de la notificación. Solo se transfirió el paisaje de prueba, sin mensajes, medios privados ni respuestas rápidas.

- **Reloj.** Al elegir «También desde el reloj», con la búsqueda ya habilitada, la aplicación reserva durante 60 segundos la primera pulsación de «Buscar teléfono». La pulsación produjo `local action find` y el móvil permaneció en silencio. La invitación se consume una sola vez.
- **Pixel.** Al desplegar el aviso de Android y pulsar «Ampliar», se recibió `local action phone`. La opción está en el teléfono. Esta vía deja disponible la búsqueda del reloj.

El controlador consultó el inventario y comprobó la selección de la original antes de enviar `static_10.iwf` a una posición adicional. El temporizador comenzó al confirmar que la copia estaba activa. Después volvió a seleccionar la original, comprobó que estaba activa y retiró solo la copia identificada como propia. La lectura final confirmó su ausencia.

## Resultados físicos

| Activación | Acuse de subida | Desde showing hasta RECOVER | Confirmación visual | Estado final |
| --- | --- | ---: | --- | --- |
| Buscar teléfono | Sí | 20,108 s | Pantalla completa, sin timbre | Original activa, copia ausente |
| Ampliar en el Pixel | Sí | 20,075 s | Pantalla completa unos 20 s, sin interferencias, retorno visible | Original activa, copia ausente |

Los intervalos son tiempos de protocolo. La lectura posterior confirmó la restauración y limpieza en unos segundos adicionales. El registro confirmó la miniatura en ambos ensayos. Su aspecto en el reloj no se verificó por separado.

| Estado en ambos ensayos | Carátulas | Bytes libres |
| --- | ---: | ---: |
| Inicial, cw2.iwf activa | 9 | 9 767 302 |
| Temporal activa | 10 | 9 755 679 |
| Final, cw2.iwf activa | 9 | 9 767 302 |

Se recuperaron los 11 623 bytes por ensayo. Es una comprobación del espacio lógico disponible. No demuestra borrado físico de la memoria flash. No quedó ninguna recuperación pendiente ni se modificó el firmware.

## Incidencias y modificaciones recomendadas

1. El primer aviso del Pixel caducó sin activación porque se buscó «Ampliar» entre las respuestas rápidas. El segundo funcionó. Indicar en el panel que se debe desplegar el aviso del Pixel y mostrar la cuenta atrás de 60 segundos.
2. Explicar cuándo «Buscar teléfono» se reserva para la prueba y cuándo vuelve a su uso normal. Falta comprobar físicamente el timbre de búsqueda fuera de la invitación. No se compararon listas de respuestas tras reconectar.
3. La restauración depende del teléfono y del enlace BLE. No se validó un retorno autónomo durante una desconexión prolongada. Mantener bloqueada la ampliación privada y conservar las miniaturas para la consulta rápida.
4. No hizo falta cambiar código para completar estos ensayos. Conservar el mecanismo como prueba sintética. La siguiente prioridad de desarrollo es el audio.
