# Watch 5 · v8.3 · Volver a ver

Isabel, parte de la corrección de inventario de siete carátulas de [v8.2](RESULTADOS-v8.2.md), commit `5684f2b`. Allí se registraron tres selecciones aceptadas. Falta determinar si al intentar la cuarta desaparece el aviso, falta el menú, se filtra una repetición o se pierde el vínculo. No se ha confirmado una limitación del firmware.

## Actualización

Con árbol limpio y el equipo que firmó la v8.2 ejecuta lo siguiente.

```sh
git fetch origin codex/watch5-v8.3-reabrir
git switch --track origin/codex/watch5-v8.3-reabrir
git rev-parse HEAD
bash gradlew :app:testMainlineDebugUnitTest --tests '*WatchExpandTest' --tests '*WatchLandscapeTest' --tests '*WatchVoiceTest' --tests '*WatchPhotoHistoryTest'
bash gradlew :app:assembleMainlineDebug
```

Si ya existe la rama, cambia a ella y actualízala mediante avance rápido. Sigue las [comprobaciones de firma](PRUEBA-v8.md#compilar-y-actualizar). Solo con la misma firma y autorización, usa `adb install -r RUTA_DEL_APK`. Confirma mediante `adb shell dumpsys package nodomain.freeyourgadget.gadgetbridge.watchlab` la versión `2026.12.0-watch5-v8.3`, código 263. Conserva datos, permisos, firmware y emparejamiento. Se conserva la elección del usuario sobre fotos privadas de v8.2. No pulses «Sí, activar» ni uses chats reales.

## Dos ensayos exclusivamente sintéticos

1. Verifica el inventario, la activa y el espacio inicial. Avisa antes de transferir y espera a que el usuario esté mirando. Comprueba la lista global de respuestas antes de sincronizar como en [v8.2](PRUEBA-v8.2.md). Si hay respuestas que solo existen en el reloj, detente. Activa el diagnóstico temporal en **Watch 5 · WhatsApp**.

   ```sh
   adb logcat -v monotonic -T 1 W5Check:I '*:S' | grep --line-buffered -E 'WA (expand |trial |confirmed slot=)'
   ```

2. **Control**. Deja desmarcado **Volver a avisar después de ampliar**. Pulsa **Probar tres fotos agrupadas**. Consulta el contador. Abre 2/3 → Respuesta rápida → Ampliar. Después de la restauración intenta abrir el mismo aviso 2/3. Anota si permanece, si tiene menú, si hay trama BLE y si cambia el contador.
3. **Prueba de reapertura**. Marca **Volver a avisar después de ampliar** y prepara un grupo sintético nuevo. Identifica los tres avisos nuevos. Amplía 2, 1 y 3 en ese orden. Para la cuarta selección busca **Volver a ver → Fotografía 2/3** y pulsa **Respuesta rápida → Ampliar**. Se espera estrella, paisaje, balón y estrella. Si el reloj retira avisos antiguos, prueba también a abrir el aviso nuevo de la estrella inmediatamente después de restaurar. Distingue ambos resultados.
4. En cada ciclo espera los 15 segundos de visualización, la vuelta de la original, la ausencia de la copia y la recuperación exacta del espacio. Espera otros dos segundos para el nuevo aviso. Si falla la recuperación, detente y permite la reconexión. No borres nada manualmente. Pide confirmación visual de cada imagen. Comprueba que las reaperturas no aumentan el contador y no hay ampliaciones espontáneas. Deja desmarcada la opción al terminar la prueba.
5. Registra en `watch5-lab/RESULTADOS-v8.3.md` versión, commit, pruebas, observación del usuario, secuencia, contador, tiempos y espacio. Omite datos personales y registros completos.

## Interpretación

- `expand BLE pick` indica que llegó una selección antes del filtro. `expand echo ignored` identifica repeticiones suprimidas. `bound=true` indica aceptación local. `fixture=1/2/3` identifica únicamente el grupo sintético. `expand removed` muestra el contador antes y después de retirar un aviso.
- `expand repost queued=true` indica un envío solicitado, pendiente de verificación visual. Se reutiliza la miniatura confirmada en esa conexión. Sin ella, con el canal ocupado o si se pierde la conexión, puede faltar el nuevo aviso.
- La opción es voluntaria y puede volver a mostrar una miniatura privada o producir una vibración. El aviso se genera dentro del protocolo del reloj con identificador local, sin acciones de WhatsApp. Solo el original y el último aviso de reapertura de cada imagen son válidos. Comparten caducidad, retirada y límite de memoria. No se repite la transferencia de miniatura ni se modifica el inventario de carátulas al reenviar el aviso.
