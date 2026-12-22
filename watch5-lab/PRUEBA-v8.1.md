# Watch 5 · v8.1 · Respuesta rápida → Ampliar

**Para Isabel.** Comprueba primero el ciclo completo con el aviso sintético **Paisaje 8.1**. Espera la confirmación visual del usuario antes de habilitar imágenes personales. No pruebes con conversaciones reales. **Encontrar teléfono** se dedica a la búsqueda normal. La v8.1 conserva el mando de audio manual y la prueba antigua de 20 s del Pixel, que son independientes de esta prueba de 15 s.

## Compilación e instalación

Base `d6f8e22`, rama `codex/watch5-v8.1-ampliar`. Con el equipo que firmó la v7.1, JDK 21, Android SDK 37.2, Build Tools y los repositorios originales, incluido JitPack, comprueba que no haya cambios locales y ejecuta

```sh
git status --short
git fetch origin codex/watch5-v8.1-ampliar
git switch --track origin/codex/watch5-v8.1-ampliar
git rev-parse HEAD
bash gradlew :app:testMainlineDebugUnitTest --tests '*WatchExpandTest' --tests '*WatchLandscapeTest' --tests '*WatchVoiceTest'
bash gradlew :app:assembleMainlineDebug
```

Si la rama ya existe localmente usa `git switch codex/watch5-v8.1-ampliar` y `git merge --ff-only origin/codex/watch5-v8.1-ampliar`. En Windows puedes usar `gradlew.bat`. El parche es una alternativa para la base `d6f8e22`. No lo apliques sobre la rama actualizada.

Comprueba el Pixel autorizado y la versión instalada, que podría ser todavía la 259. Sigue las [comprobaciones de firma de v8](PRUEBA-v8.md#compilar-y-actualizar) para comparar el APK base instalado y el nuevo en `app/build/outputs/apk/mainline/debug/`. Espera el paquete `nodomain.freeyourgadget.gadgetbridge.watchlab`, la versión `2026.12.0-watch5-v8.1` y el código 261. Si cambia la firma, detente. Con autorización y la misma firma, actualiza con `adb install -r RUTA_DEL_APK` y confirma con `adb shell dumpsys package nodomain.freeyourgadget.gadgetbridge.watchlab`. No desinstales, no borres datos, no concedas permisos, no cambies el firmware ni el emparejamiento.

## Prueba física sin WhatsApp

1. Espera a que se conecte el reloj. Comprueba la carátula activa y el espacio. Avisa antes de transferir y espera a que el usuario esté mirando. Evita otras transferencias y llamadas. En **Watch 5 · WhatsApp**, activa el diagnóstico temporal si quieres medir los tiempos. Para ver solo señales de la prueba en Bash usa

   ```sh
   adb logcat -v monotonic -T 1 W5Check:I '*:S' | grep --line-buffered -E 'WA (expand |trial |canned )'
   ```

2. Pide al usuario que compruebe que sus respuestas habituales coinciden con las configuradas en Gadgetbridge. El reloj recibe una lista global completa. No hay lectura fiable del contenido previo de cada posición. Si hay textos en el reloj que solo existen allí, conserva la lista y detente. Con diez posiciones ya ocupadas sin «Ampliar», la app rechaza la instalación. No elimines textos para forzarla.
3. En **Watch 5 · WhatsApp → Versión 8.1** pulsa **Configurar Ampliar y probar con paisaje → Preparar prueba**. La app solicita sincronizar la lista con «Ampliar» al final o en la posición ya configurada. Espera el aviso **Paisaje 8.1** y la miniatura de montaña. No pulses el botón antiguo «Probar notificación multimedia con opción Ampliar».
4. Abre **ese aviso** en el reloj. Toca **Respuesta rápida** y busca **Ampliar**. Si no aparece, registra por separado si faltó el aviso, la miniatura, el menú o el texto. No elijas otra respuesta ni pruebes en un chat. Una escritura BLE o un CRC correcto no demuestran que el firmware aceptara la lista.
5. Con el usuario preparado, toca **Ampliar** una sola vez antes de dos minutos. Se espera `expand pick slot=… bound=true`, seguido del inventario, la transferencia y `showing 15s`. Si aparece `bound=false` o `ignored length`, no fuerces la selección. Anota posición y longitud sin datos del remitente. La confirmación del protocolo indica recepción de la selección, no garantiza visualización.
6. Pregunta si vio la montaña a pantalla completa y volvió la esfera anterior. El temporizador de 15 s empieza cuando el inventario indica que la copia está activa. La transferencia, la lectura y la restauración añaden latencia. Verifica `verified original restored and copy absent`, el mismo espacio libre y la ausencia de `static_10.iwf`. La app solo acepta las nueve originales conocidas, una posición adicional libre y una copia que pueda identificar. No borres nada manualmente.
7. Repite con el aviso sintético tras reconectar. Una selección anterior, repetida o caducada no debe iniciar otra transferencia. Si se interrumpe la operación, deja que Gadgetbridge se reconecte y consulte el registro de recuperación. **Restaurar carátula original** y **Limpiar exclusivamente la carátula temporal de prueba** son controles de emergencia separados. Si no hay prueba suficiente de propiedad, la app conserva la copia. Una imagen puede seguir visible mientras no haya conexión.
8. Termina las pruebas sintéticas. No actives fotos privadas en nombre del usuario. Solo tras confirmar visualmente la prueba y verificar restauración, limpieza y espacio, el usuario puede elegir **Confirmar paisaje y activar fotos de WhatsApp** con las miniaturas ya habilitadas. La confirmación requiere una prueba válida en la misma conexión.

## Uso y seguridad

- Con la opción activada, abre una **foto nueva** con miniatura confirmada y elige **Respuesta rápida → Ampliar**. Se usa la imagen que Android adjuntó al aviso, limitada a 450 píxeles por lado largo. Se ajusta sin recorte a 390 × 450. Puede tener márgenes si la proporción difiere. La calidad depende del adjunto, que puede ser una vista previa.
- La lista es global. «Ampliar» puede aparecer en textos y avisos antiguos. La posición reservada se intercepta antes de crear una respuesta. No se invoca el PendingIntent, RemoteInput, SMS ni la acción de lectura para ampliar. Un aviso ampliable viaja con un identificador local negativo y queda fuera del registro de respuestas convencionales, incluso si se elige otra posición. En los demás avisos, las respuestas convencionales siguen pudiendo enviar mensajes.
- La app vincula hasta seis imágenes en RAM a sus avisos, durante dos minutos cada una y para una sola selección. La conexión, el índice y el identificador deben coincidir. No busca la foto más reciente, no guarda una copia privada en disco ni usa el vídeo del usuario. Al desmontar la conexión descarta los vínculos. El reloj puede conservar la miniatura en el historial.
- La posición permanece protegida por dispositivo después de desactivar la ampliación. Si cambias la cantidad de respuestas, conserva «Ampliar» en esa misma posición dentro de la lista sin huecos. Una lista desplazada o ambigua bloquea la sincronización y las respuestas mientras no coincida. Para revalidar, vuelve a la lista correcta y repite la prueba. La opción **Desactivar ampliación de fotos** invalida las selecciones pendientes. Mantén Bluetooth conectado hasta completar cualquier transferencia en curso.
- No se altera la ruta de llamadas ni se usan los controles musicales para ampliar. La conexión BLE, el funcionamiento del servicio Android y la disponibilidad de espacio siguen siendo necesarios.

## Evidencia y devolución

En la nube se probaron las clases de la funcionalidad en un módulo Android aislado con dobles de servicio y Bluetooth. Se comprobó también el archivo generado con los lectores Python del proyecto, incluida la correspondencia píxel a píxel de los dos planos RGB565 sintéticos. El acceso HTTP 403 a JitPack impidió validar el ensamblado completo. No hay resultados físicos de v8.1 todavía. Los [resultados de v7.1](RESULTADOS-v7.1.md) solo demuestran la prueba anterior.

Deja el resultado en `watch5-lab/RESULTADOS-v8.1.md`. Incluye commit, versión, código, resultado de los tests, aparición de «Ampliar», posición numérica, selección reconocida, duración observada, vuelta a la esfera original, recuperación de espacio, comportamiento al reconectar y confirmación del usuario. Indica qué quedó sin probar. No publiques conversaciones, fotos, direcciones, números de serie, certificados ni trazas completas.
