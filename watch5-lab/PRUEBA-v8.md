# Watch 5 · Audio v8 · Prueba para Isabel

**Objetivo de la primera sesión** — Oír un tono de 5 segundos completo en el altavoz del Realme Watch 5, con el Pixel 9 Pro XL en silencio, y distinguir pérdida de SCO de un fallo de decodificación. Mantén desactivada la recepción de WhatsApp durante todas las pruebas. Detente si el Pixel emite cualquier fragmento, si se altera una comunicación normal o si el reloj muestra una llamada.

## Estado de la evidencia

- **Prueba física anterior.** [Resultados v7.1](RESULTADOS-v7.1.md) documenta el uso temporal de Buscar teléfono para una acción local. Se conserva el código base de `9851cd1` con el informe de `1ebaf74`. La prueba del paisaje no acredita una ruta de audio.
- **Antecedentes comunicados por el equipo.** HFP reconocido, sin salida A2DP activa observada. SCO duró unos 845 y 859 ms en dos intentos. Se informó de 0x13 y retorno al auricular del Pixel. En un evento HCI de desconexión, 0x13 significa *Remote User Terminated Connection*. Hay que identificar si el evento pertenece al enlace síncrono o al enlace ACL. El motivo por sí solo no identifica la política del firmware ni exige una llamada.
- **Comprobado en la nube.** Compilaron las clases nuevas en un módulo Android aislado con SDK 37.2 y dobles del servicio y del reloj. Pasaron 9 pruebas de audio y 11 de regresión de paisaje con Robolectric. FFmpeg decodificó los cuatro Ogg Opus a 48 kHz mono y comprobó la duración de cada uno sin emitir sonido. El ensamblado de la aplicación completa quedó bloqueado por diez dependencias ausentes de la caché y el acceso HTTP 403 a JitPack. Las conexiones con el servicio real y el listener requieren la compilación completa.
- **Pendiente en el Pixel y el reloj.** Compilación, firma, instalación, SDP, rutas, decodificador Android, funcionamiento del mando, tiempos y escucha. No se ha verificado ninguna nota privada ni la compatibilidad de todas las notificaciones de WhatsApp.

## Compilar y actualizar

Usa el equipo que compiló la v7.1. Revisa los cambios locales antes de cambiar de rama. Con JDK 21, Android SDK 37.2 y acceso a los repositorios del proyecto, ejecuta desde la raíz

```sh
git status --short
git fetch origin codex/watch5-v8-audio-whatsapp
git switch --track origin/codex/watch5-v8-audio-whatsapp
git rev-parse HEAD
bash gradlew :app:testMainlineDebugUnitTest --tests '*WatchVoiceTest' --tests '*WatchLandscapeTest'
bash gradlew :app:assembleMainlineDebug
```

En Windows usa `gradlew.bat`. Si ya tienes la rama, usa `git switch codex/watch5-v8-audio-whatsapp` y `git merge --ff-only origin/codex/watch5-v8-audio-whatsapp`. El parche es una alternativa sobre `1ebaf74`. No lo apliques encima de la rama. La comprobación opcional `python3 watch5-lab/tests/voice8.py` requiere FFmpeg y FFprobe.

Comprueba que ADB solo apunta al Pixel autorizado. Identifica el APK de la variante mainlineDebug en `app/build/outputs/apk/mainline/debug/`. Sustituye la ruta del ejemplo.

```sh
pkg=nodomain.freeyourgadget.gadgetbridge.watchlab
apk=/ruta/al/mainline-debug.apk
adb shell getprop ro.product.model
adb shell getprop ro.build.version.sdk
adb shell dumpsys package "$pkg" | grep -E 'version(Name|Code)='
adb shell pm path "$pkg"
aapt dump badging "$apk" | grep '^package:'
apksigner verify --print-certs "$apk"
```

Se espera la v7.1 (259) instalada y `2026.12.0-watch5-v8` (260) en el APK, con el mismo paquete. Copia con `adb pull` solo el APK base instalado que indicó `pm path` a una carpeta temporal local. Compara las huellas SHA-256 de los certificados con `apksigner verify --print-certs`. Si difieren, conserva la instalación. Solo si coinciden y tienes autorización de instalación, actualiza con `adb install -r "$apk"` y repite la consulta de versión. No desinstales, no borres datos ni cambies permisos, emparejamiento, firmware, carátulas o configuración de llamadas.

## Ensayo físico exclusivamente sintético

1. Avisa al usuario antes de emitir un tono. Usa un lugar tranquilo y separa físicamente los dos dispositivos para identificar el altavoz. Usa el volumen local inicial del 35 %. No inicies llamadas ni las simules. Evita otras reproducciones. Si hay una comunicación, aplaza el ensayo.
2. Abre **Watch 5 · WhatsApp**, comprueba que se ha reconectado y que no está reservado el mando antiguo de notas de carpeta. Si lo está, detente y consulta al usuario. No selecciones carpetas ni pulses los controles de audio antiguos. No actives **Recepción experimental de WhatsApp**. La sección de fotos de la v7.1 sigue disponible.
3. Pulsa **Diagnóstico técnico durante 20 minutos** y **Consultar SDP y perfiles del reloj**. Espera 15 segundos. Anota por separado caché, resultado tras SDP, perfiles y salidas. Si faltan permisos o la dirección clásica, registra el bloqueo. No fuerces una conexión. Para observar solo los eventos de audio v8 en Bash usa

   ```sh
   adb logcat -v monotonic -T 1 W5Check:I '*:S' | grep --line-buffered 'WA v8 '
   ```

   No publiques capturas completas, direcciones, identificadores, contenido de avisos, volcados de Bluetooth ni credenciales. El registro de la app no mide por sí solo el instante de cierre HCI.
4. Con la opción de búsqueda de v8 desmarcada, pulsa **Cargar tono Opus · 5 s**. Espera un aviso local con «Tono 5» y «0:05». Confirma que no se oye nada. Pulsa **Activar mando de audio v8** y luego **Play** en el reloj. Si no aparece el control, prueba por separado **Play o reanudar en el reloj** del Pixel. Distingue en el informe el origen de cada acción. Espera el silencio inicial de validación y pregunta al usuario dónde y cuánto se oyó.
5. Solo tras la prueba corta satisfactoria, carga 15, 30 y 60 s de uno en uno. Espera el aviso de cada uno. Si Buscar teléfono ya funciona normalmente y el usuario quiere probarlo, marca **Ofrecer Buscar teléfono una vez por nota** antes de cargar el de 15 s. Solo ante el aviso que indique esa acción, pulsa Buscar teléfono una vez antes de 60 s. No prepares el paisaje simultáneamente. Sin invitación puede sonar la búsqueda habitual. La confirmación de escritura en la cola BLE no garantiza que la pantalla muestre el aviso.
6. Con el mando activo, prueba **Pausa** a mitad del tono, espera 3 s, reanuda y verifica que queda aproximadamente la mitad. Reduce y sube el volumen desde el reloj. Debe variar solo la ganancia de la nota. **Anterior** elige una nota más antigua y **Siguiente** una más reciente. Comprueba título y duración en Música antes de pulsar Play. El cambio de selección y el final nunca deben encadenar reproducción. La lista guarda 5 notas por defecto. Con límite 3 y cuatro cargas separadas debe salir la más antigua, salvo selección protegida. Restituye las opciones de prueba al terminar.
7. Durante el tono de 30 o 60 s, interrumpe el enlace por pérdida de alcance en condiciones seguras. No desemparejes ni apagues el Bluetooth general. Debe cesar el sonido, sin pasar al Pixel ni reiniciarse al volver. Si solo cae HFP y sigue BLE, la reproducción debe detenerse. Si cae BLE, la caché y la autorización de recepción deben desaparecer. No pruebes con mensajes reales aunque parezca funcionar.
8. Pulsa **Detener audio v8 y vaciar memoria**, desmarca la invitación si la activaste y finaliza el diagnóstico. Verifica que el mando deja de reservarse, que la búsqueda normal vuelve a estar disponible y que no queda el modo de comunicación activo. No envíes respuestas rápidas. No hagas pruebas de imagen.

## Cómo interpretar un fallo

| Observación | Qué permite concluir y qué medir después |
| --- | --- |
| Adjunto rechazado o error de decodificación | El flujo se detuvo antes de solicitar SCO. Revisa duración, contenedor y salida del decodificador del Pixel. |
| Sin dirección o sin SCO coincidente | Android puede ocultar la dirección, usar otra o no exponer el reloj como salida de comunicación. Contrasta con HFP y SDP. No sustituyas la comprobación de dirección por el nombre. |
| Foco rechazado | Repite solo con la actividad visible. En Android 15 y superior, para apps que apuntan a API 35 o superior, el foco exige ser la app superior o disponer de un servicio en primer plano. |
| SCO solicitado, HFP 12 y después 10 | 12 indica audio conectado, 11 conectando y 10 desconectado. Calcula el intervalo entre 12 y 10 y compáralo con 845 y 859 ms. Anota si llegó a coincidir la pista. |
| Coinciden SCO y pista pero se pierde la ruta en menos de 1,5 s | El ensayo debería transmitir solo silencio. Repite dos veces el tono de 5 s si no hubo sonido en el Pixel. Una caída reproducible con pista activa merece investigar negociación y política del otro extremo. |
| Reproducción registrada sin sonido | Verifica el volumen local, el tiempo hasta Fin, el altavoz observado y la ruta. Una escritura PCM no prueba que el reloj haya emitido sonido. |
| Se oye cualquier fragmento en el Pixel | Detén el ensayo, cancela el mando, mantén desactivada la recepción y comunica el orden exacto de los eventos. |

## Implementación y límites

**Recepción y selección.** Los tonos usan un aviso local en memoria con remitente sintético y los mismos filtros de adjunto, cola, decodificador y salida. La URI sintética no se abre. El modo real, desactivado por defecto, requiere aceptación explícita por conexión. Solo intenta leer el último mensaje entrante con URI de contenido y MIME de audio de `com.whatsapp` tras coincidir identificador, clave, remitente y contenido visible según las reglas de privacidad. No busca la última grabación en disco. Puede fallar si la URI caduca, si cambia el nombre al transliterar o si el aviso carece de datos. No distingue semánticamente una nota de otro adjunto Ogg Opus compatible. La caché en RAM admite 3, 5 o 10 notas de hasta 2 MiB por adjunto y unos 120 s. Se recuerda la identidad de las últimas 64 entradas por clave, tiempo, remitente y URI. El audio v8 no crea ni elimina archivos. El reloj puede conservar los avisos en su historial.

**Controles.** El aviso auxiliar usa un identificador negativo excluido de las respuestas. Los controles v8 no ejecutan acciones de WhatsApp, no marcan como leído ni usan RemoteInput. Las respuestas normales de la v7.1 en avisos reales siguen siendo reales. Buscar teléfono admite un inicio `00 0f` y su parada `01 0f` durante la invitación opcional. El paisaje conserva prioridad. La primera activación o el botón del Pixel reservan el mando de Música hasta 3 minutos desde la última tecla. Fuera de esa ventana hace falta otra invitación o volver a activarlo desde el Pixel. Durante la ventana, una nueva nota no cambia la selección. Se conserva el modo anterior de carpeta, separado de v8.

**Canal de comunicación.** Se prueba la hipótesis de que una pista activa antes de solicitar SCO ayuda a mantener el enlace. La v8 pide foco transitorio, entra en MODE_IN_COMMUNICATION e inicia AudioTrack con silencio y atributos de comunicación y voz. Solicita la dirección clásica conocida mediante setCommunicationDevice. Exige que coincidan la salida de comunicación y la ruta efectiva durante 1500 ms antes del PCM. En API 36 o superior exige una única salida. Vigila el foco, la ruta, HFP, ACL, BLE y las llamadas comunicadas al servicio. Escribe fragmentos de hasta 20 ms y comprueba la ruta aproximadamente cada 10 ms. Al detenerse silencia, pausa, vacía y libera la pista, elige la posición de reanudación según los fotogramas consumidos y libera sus solicitudes. No captura micrófono. **Android no ofrece aquí una garantía absoluta de aislamiento**. Puede cambiar la ruta antes del callback y reproducir audio ya almacenado en los búferes. El silencio inicial busca evitar las caídas tempranas conocidas.

**A2DP y formatos.** Se consulta la dirección de llamadas con fetchUuidsWithSdp y se vuelve a leer la caché tras ACTION_UUID. Audio Sink 0x110B es recepción A2DP, Audio Source 0x110A es emisión, 0x111E indica Hands-Free y 0x1108 Headset. En perfiles, 2 significa conectado, 1 conectando, 0 desconectado y 3 desconectando. Una consulta vacía o rechazada es inconcluyente. Comprueba por separado si Android expone TYPE_BLUETOOTH_A2DP para esa dirección. Esta versión no cambia a A2DP. Android extrae Opus de Ogg mono con MediaExtractor y MediaCodec y entrega PCM16 mono a 48 kHz a AudioTrack. Eso no fija el códec negociado por HFP. El diagnóstico enumera los decodificadores de Opus, MP3 y AAC del Pixel. No habilita MP3, AAC ni PCM crudo como adjuntos ni prueba que el reloj los acepte.

**VeryFit y Realme Link.** En el código local, VeryFitCalls gestiona la relación con el perfil clásico. VeryFitProtocol.musicInfo transporta metadatos y estado, mientras que VeryFitFileUpload se usa para recursos como esferas e iconos. [RealmeFaces](https://github.com/zemtcovsk/RealmeFaces) documenta IWF en Watch 5, [VeryLoad](https://github.com/coolsteel712/VeryLoad) describe transferencias de esferas VeryFit y [Watch Link](https://github.com/giaesp/watch_link) describe una integración IDO de Realme Link para el Watch S2, otro modelo. No se encontró documentación pública verificada de Realme Link con comandos de almacenamiento, catálogo y reproducción de audio para Watch 5. Sigue siendo una hipótesis. No se enviaron archivos con extensiones inventadas, tramas desconocidas ni comandos de llamada.

Referencias para contrastar el diagnóstico — [AudioManager](https://developer.android.com/reference/android/media/AudioManager#setCommunicationDevice(android.media.AudioDeviceInfo)), [AudioTrack y ruta real](https://developer.android.com/reference/android/media/AudioTrack#getRoutedDevice()), [foco de audio](https://developer.android.com/media/optimize/audio-focus), [SDP](https://developer.android.com/reference/android/bluetooth/BluetoothDevice#fetchUuidsWithSdp()), [formatos de Android](https://developer.android.com/media/platform/supported-formats) y [códigos HCI del Bluetooth SIG](https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/Core-60/out/en/architecture,-mixing,-and-conventions/controller-error-codes.html).

## Devolución para Liz

Registra en `watch5-lab/RESULTADOS-v8.md` el commit probado, versión, código, Android, firmware leído si está disponible, resultado de compilación y pruebas, coincidencia de firma sin incluir huellas, SDP, estados de perfiles y salidas. Añade una fila por intento. Diferencia lo observado por el usuario de lo inferido del registro. Marca «sin comprobar» lo que no hayas podido medir.

| Tono | Inicio desde | HFP 12→10 en ms | Coincidencia de rutas | Duración oída en el reloj | Sonido en Pixel | Pausa, selección y volumen | Fin o motivo de corte |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 5 s | | | | | | | |
| 15 s | | | | | | | |
| 30 s | | | | | | | |
| 60 s | | | | | | | |

Incluye la recuperación tras pérdida de alcance, si volvió la búsqueda normal y la confirmación auditiva del usuario. Comparte solo el informe depurado y el commit con Liz para decidir el siguiente cambio.
