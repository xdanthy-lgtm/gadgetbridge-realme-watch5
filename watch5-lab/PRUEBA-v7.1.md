# Realme Watch 5 · Prueba local de ampliación v7.1

## Tarea para el equipo con ADB

Compila y valida esta rama en el equipo que generó la v7. Actualiza el Pixel solo si se conserva la firma original. Antes de cada transferencia, avisa al usuario y espera a que esté mirando el reloj. La prueba requiere su confirmación visual. Mantén bloqueada la ampliación de medios privados.

No uses conversaciones, fotos, stickers o notas de voz reales. No pulses respuestas rápidas, no cambies sus ranuras y no envíes comandos a WhatsApp. No cambies el firmware, las carátulas originales, las preferencias, los permisos ni el emparejamiento. No uses desinstalación, borrado de datos o restauración de fábrica.

## Diagnóstico de la v7

- La v7 (258) escribía una instrucción en el aviso sintético Paisaje. Creaba una acción de Android llamada «Prueba local». Al recibir cualquier selección para ese aviso, `VeryFitCannedReplies` intentaba mostrar la tarjeta horizontal 0. Ningún código creaba una ranura «Ampliar», la transfería o verificaba su aceptación. El texto no prueba que el firmware ofrezca el menú.
- `VeryFitCoordinator` anuncia diez posiciones si el protocolo de tramas está disponible. La pantalla genérica tiene 16 campos y oculta los sobrantes. El envío manual usa hasta diez textos no vacíos de los campos visibles. El protocolo implementado escribe una lista global de mensajes (`0x0fff`, tipo 0) y distingue las llamadas. El reloj devuelve un identificador y el número de ranura. No se encontró una lista específica por notificación ni reenvío automático de esa lista en la inicialización de VeryFit.
- `VeryFitProtocol.notification` usa la misma cabecera `01 01 00 01` en texto y multimedia. No calcula un indicador basado en `RemoteInput` o las acciones disponibles. La respuesta de Android permite contestar desde el teléfono. Que el reloj muestre el menú, cuál es el significado de cada indicador y si retiene las ranuras al reconectar requieren una observación real. Un CRC correcto no demuestra que una ranura esté disponible.
- No hay un evento identificado en este controlador para abrir la imagen o mantener pulsada una notificación. No se han asignado significados nuevos a tramas desconocidas ni a controles de música.

## Cambios de la v7.1

La acción **Ampliar** pertenece al aviso sintético de Android. Usa un receptor privado, un `PendingIntent` inmutable de un solo uso y un identificador aleatorio ligado a la conexión. No hay entrada de texto ni destino de conversación. El listener excluye la acción del registro de respuestas. El identificador transmitido a VeryFit se reserva para la prueba. Se rechazan selecciones de ese espacio, identificadores desconocidos y las etiquetas locales «Ampliar» y «Ver imagen». Las respuestas convencionales a chats reales siguen pudiendo enviar mensajes.

El acceso alternativo desde el reloj es experimental. Solo se ofrece si **Buscar teléfono** ya está habilitado. El usuario debe elegir **También desde el reloj** al preparar el aviso. Durante 60 segundos se consume una sola pulsación de inicio con el formato documentado `00 0f` y su parada asociada. La acción del Pixel, cerrar el aviso, el vencimiento y la desconexión desactivan la invitación. Si el firmware envía otro formato puede sonar el móvil como en una búsqueda normal. La app no cambia esa preferencia ni intercepta música para ampliar.

## Compilación e instalación segura

1. Comprueba que el árbol local no tenga cambios pendientes. Obtén la rama o aplica el parche sobre la base `6e17040`. Usa una sola de las dos vías. Para el parche, ejecuta primero `git apply --check watch5-v7.1.patch` y después `git apply watch5-v7.1.patch`. Para la rama nueva, desde el repositorio ejecuta

   ```sh
   git fetch origin codex/watch5-v7-ampliacion-local
   git switch --track origin/codex/watch5-v7-ampliacion-local
   git rev-parse --short HEAD
   ```

2. Usa JDK 21, SDK Android 37.2, las Build Tools que solicite Gradle y acceso a los repositorios declarados, incluido JitPack. Desde la raíz ejecuta las pruebas y después genera la variante con la firma de la v7. En Windows puedes sustituir `bash gradlew` por `gradlew.bat`.

   ```sh
   bash gradlew :app:testMainlineDebugUnitTest --tests '*WatchLandscapeTest'
   bash gradlew :app:assembleMainlineDebug
   ```

   Comprueba los resultados en `app/build/test-results/testMainlineDebugUnitTest/` y el APK en `app/build/outputs/apk/mainline/debug/`. Si la v7 se firmó de otra forma, usa el procedimiento original. Conserva el paquete `nodomain.freeyourgadget.gadgetbridge.watchlab`.

3. Verifica que ADB apunte únicamente al Pixel autorizado. Los ejemplos usan Bash. No compartas números de serie, rutas privadas ni claves.

   ```sh
   pkg=nodomain.freeyourgadget.gadgetbridge.watchlab
   adb shell getprop ro.product.model
   adb shell dumpsys package "$pkg" | grep -E 'version(Name|Code)=|lastUpdateTime='
   adb shell pm path "$pkg"
   ```

   Espera la v7 con código 258. Si hay otra versión, comprueba su procedencia antes de actualizar. Extrae solo el APK base indicado por `pm path` en una carpeta temporal local. Compara los certificados de ambos APK mediante `apksigner verify --print-certs`. Comprueba también el paquete y la versión de la nueva APK mediante `aapt dump badging`. Si la firma difiere, detente y conserva la app instalada. No compartas la clave ni uses una firma de sustitución.

4. Solo con la firma correcta y autorización para instalar, usa `adb install -r RUTA_DEL_APK`. Confirma con `dumpsys package` que se instaló `2026.12.0-watch5-v7.1`, código 259. Verifica que el reloj se reconecte y que en **Watch 5 · WhatsApp** aparezcan los cuatro botones.

## Prueba con el usuario presente

1. Pide al usuario que mire el reloj y espera su señal **antes de generar el aviso**. No envíes fotos desde WhatsApp. Si Android bloquea las notificaciones, informa de ello. No concedas permisos automáticamente.
2. En **Watch 5 · WhatsApp**, pulsa **Probar notificación multimedia con opción Ampliar**. Elige **También desde el reloj** si ya está disponible y el usuario quiere probar ese acceso. Pulsa **Buscar teléfono** una sola vez en el reloj dentro de los 60 segundos. En caso contrario elige **Aviso en el Pixel** y toca **Ampliar** en el aviso local del teléfono. No elijas una respuesta rápida. Registra por separado si el reloj recibió el aviso y si mostró la miniatura.
3. Confirma con el usuario si vio montaña, sol y camino, si la imagen ocupó toda la pantalla y cuánto duró. El temporizador de 20 s empieza cuando el inventario comunica que la copia está activa. El cambio de vuelta puede tardar algo más por Bluetooth. El botón **Probar imagen a pantalla completa** permite aislar el visor si falla el aviso. Avisa y espera antes de repetir.
4. La prueba solo acepta el inventario conocido de nueve originales `cw1.iwf` a `cw9.iwf`, con una posición adicional libre. Si la app rechaza el inventario, no fuerces la transferencia. Se escribe únicamente `static_10.iwf`. Para borrarla se exige acuse de subida, coincidencia de registro y espacio, y una lectura que confirme la carátula original activa. La comprobación final exige la ausencia de la copia y el mismo espacio libre que al inicio.
5. Ante desconexión o cierre, vuelve a conectar Gadgetbridge y deja que recupere la operación pendiente. Si queda pendiente, **Restaurar carátula original** solo selecciona la anterior y **Limpiar exclusivamente la carátula temporal de prueba** requiere que aquella esté activa. Si falta evidencia de propiedad, conserva la copia y comunica el fallo. Nunca borres por nombre desde fuera de la app.

Para observar el ensayo desde ADB, limita el registro a los eventos técnicos del ensayo. No borres el registro del teléfono ni envíes volcados completos.

```sh
adb logcat -T 1 -s W5Check:I | grep -E 'WA (trial |test post=9|connected canned|canned frame|notification frame|route test=9|decoded test=9)'
```

## Informe que debe volver al otro Codex

- Commit, modelo, paquete, versión y código después de la actualización. Indica si coincidió la firma sin enviar el certificado.
- Resultado de Gradle y número de pruebas ejecutadas. Si hubo un error, incluye solo el primer fallo pertinente.
- Origen de activación, presencia del aviso y de la miniatura, recepción del evento `local action find` o `local action phone`, confirmación de subida y estado `showing 20s`.
- Confirmación visual literal del usuario o «pendiente». Indica si se vio a pantalla completa, duración aproximada y si hubo interferencias con música o búsqueda.
- Carátula original activa, copia ausente y bytes libres antes y después. Anota cualquier recuperación pendiente o resultado desconocido.
- Si el menú global ya tenía respuestas visibles, compara su cantidad antes y después de una reconexión normal, usando solo avisos de prueba y sin pulsar respuestas. No copies sus textos.

Termina aquí. No actives la ampliación de fotografías o stickers reales hasta recibir la confirmación visual y nuevas instrucciones.
