# Watch 5 · v8.2 · Historial de imágenes

Isabel, comprueba con imágenes sintéticas si el reloj conserva cada aviso y deja volver a elegir **Respuesta rápida → Ampliar**. Mantén desactivada la ampliación de fotos de WhatsApp. No uses conversaciones privadas, llamadas ni la función Encontrar teléfono para esta prueba.

## Qué sabemos

- **Medido en v8.1**. En [el informe de Isabel](RESULTADOS-v8.1.md), el usuario confirmó el paisaje. El registro midió 15,080 s hasta iniciar la recuperación. Volvió `cw2.iwf` y se recuperaron los 9 767 302 bytes libres. La v8.2 parte de esa corrección, commit `cac5cbb`.
- **Implementado en v8.2**. Se guardan en RAM hasta 30 imágenes con miniatura confirmada. La 31.ª desplaza la más antigua. Se puede elegir 1, 6 o 24 horas para las nuevas, con 24 por defecto. Reabrir una imagen no renueva el plazo. Cada ampliación mantiene los 15 s desde la confirmación de la carátula activa.
- **Por comprobar en el reloj**. El firmware podría retirar el aviso después de usar la respuesta, conservar menos de 30 o dejar de mostrar el menú. El contador del Pixel mide las imágenes en memoria. No mide cuántas siguen accesibles en el reloj.
- **Pruebas en la nube**. Pasaron 36 pruebas aisladas con JUnit y Robolectric con dobles de las dependencias externas al módulo, sin Bluetooth físico. Se comprueban el límite, el vencimiento, la selección repetida, el descarte de adjuntos ambiguos, la cancelación y el bloqueo de respuestas locales. La compilación completa y la verificación física de v8.2 quedan pendientes. JitPack devolvió HTTP 403 en la nube.

## Compilar y actualizar

Usa el equipo que firmó la v8.1, JDK 21, Android SDK 37.2, Build Tools y acceso a las dependencias originales. Con el árbol limpio, ejecuta lo siguiente.

```sh
git status --short
git fetch origin codex/watch5-v8.2-historial-fotos
git switch --track origin/codex/watch5-v8.2-historial-fotos
git rev-parse HEAD
bash gradlew :app:testMainlineDebugUnitTest --tests '*WatchExpandTest' --tests '*WatchLandscapeTest' --tests '*WatchVoiceTest' --tests '*WatchPhotoHistoryTest'
bash gradlew :app:assembleMainlineDebug
```

Si la rama ya existe, usa `git switch codex/watch5-v8.2-historial-fotos` y `git merge --ff-only origin/codex/watch5-v8.2-historial-fotos`. En Windows usa `gradlew.bat`. El parche se aplica solo sobre `cac5cbb`, una vez, como alternativa a descargar la rama.

En el Pixel autorizado, verifica el APK instalado y el nuevo de `app/build/outputs/apk/mainline/debug/` con [el procedimiento de firma](PRUEBA-v8.md#compilar-y-actualizar). El paquete es `nodomain.freeyourgadget.gadgetbridge.watchlab`. Si la firma difiere, detente. Con autorización y la misma firma actualiza con `adb install -r RUTA_DEL_APK`. Verifica `2026.12.0-watch5-v8.2`, código 262, con `adb shell dumpsys package nodomain.freeyourgadget.gadgetbridge.watchlab`. No desinstales, borres datos, concedas permisos ni cambies firmware o emparejamiento.

## Prueba sintética para observar juntos

1. Comprueba la reconexión, la carátula original, el inventario y el espacio libre actuales. **Avisa al usuario antes de transferir** y espera a que esté mirando. Verifica que las respuestas habituales coincidan con Gadgetbridge. La sincronización envía la lista global completa. Si hay respuestas guardadas solo en el reloj o se desplazó la posición reservada, detente. No borres respuestas para hacer sitio.
2. En **Watch 5 · WhatsApp → Versión 8.2**, comprueba que la ampliación privada sigue desactivada. Pulsa **Probar tres fotos agrupadas → Preparar grupo**. Esta prueba crea un grupo sintético en memoria, pasa por el analizador de adjuntos y envía tres avisos locales. No publica en WhatsApp ni comprueba los permisos de lectura de sus adjuntos.
3. Espera las tres miniaturas. Pulsa **Consultar historial** y registra el contador. Abre en el reloj los avisos numerados en el orden siguiente. Usa solo **Respuesta rápida → Ampliar** y espera la restauración completa entre selecciones.

| Selección | Aviso | Imagen esperada |
| --- | --- | --- |
| Primera | 2/3 | Estrella |
| Segunda | 1/3 | Paisaje con montaña y sol |
| Tercera | 3/3 | Balón |
| Cuarta | 2/3, el mismo aviso inicial | Estrella de nuevo |

4. Comprueba en cada ciclo la correspondencia exacta, la duración, la carátula original activa antes de retirar la copia, la ausencia final de `static_10.iwf` y la recuperación del espacio. Pide confirmación visual al usuario. Si el aviso desaparece, anótalo y consulta el contador. No generes otro aviso para dar por verificada la repetición. Si falla la restauración, deja que se reconecte y complete la recuperación. No borres archivos manualmente.
5. Con la esfera original activa y sin transferencias, comprueba la reapertura después de más de dos minutos y, si es posible, después de una reconexión normal con el mismo proceso. Para comprobar caducidad elige **1 hora** antes de generar un grupo nuevo, registra la hora y repite al vencer el plazo. Vuelve al ajuste previo. No cambies el reloj del sistema.
6. Con solo avisos de prueba en memoria usa **Vaciar historial de ampliación → Vaciar**. Deben quedar cero entradas. Si el reloj conserva un aviso anterior, elegir Ampliar debe fallar sin transferir nada, abrir el chat, marcarlo como leído ni enviar una respuesta. No pulses otras respuestas. No actives las fotos privadas.

Para medir tiempos con el diagnóstico temporal activado, filtra únicamente las señales técnicas.

```sh
adb logcat -v monotonic -T 1 W5Check:I '*:S' | grep --line-buffered -E 'WA (expand |trial |canned |confirmed slot=)'
```

Registra en `watch5-lab/RESULTADOS-v8.2.md` el commit, versión, pruebas, posición, avisos visibles, orden observado, tiempos, espacio antes y después, reconexión, caducidad y confirmación visual. Distingue lo observado de lo pendiente. Omite imágenes personales, identificadores de dispositivo, nombres, URI y registros completos.

## Alcance y privacidad

La activación para fotos reales requiere nueva confirmación del usuario tras comprobar el paisaje y la restauración en la misma conexión. Las miniaturas conservan su ajuste independiente. Solo se separan adjuntos entrantes identificables de MessagingStyle en Android 13 o posterior, con origen, fecha y URI de imagen legible. Se omiten asociaciones ambiguas. Si Android entrega una sola foto o únicamente texto, no se pueden reconstruir las demás. Un fallo de lectura o de confirmación de miniatura puede dejar ese elemento sin aviso ampliable.

Cada foto ampliable recibe un identificador local propio y queda fuera de las respuestas convencionales. La posición Ampliar se intercepta incluso si caducó el aviso. No se usa el PendingIntent ni RemoteInput para ampliar. Las respuestas convencionales de otros avisos siguen pudiendo enviar mensajes.

El historial no escribe fotos en disco. La retirada del aviso de origen, el vaciado, el cambio de reloj o posición, la desactivación o el fin del proceso pueden acortar el plazo. Una desconexión durante la visualización puede dejar la copia visible hasta que se recupere la conexión. Vaciar el historial no elimina avisos del reloj, fotografías de WhatsApp ni carátulas.
