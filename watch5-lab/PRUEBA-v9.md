# Watch 5 · Audio v9 · Ensayo de Isabel

[Incidencia abierta #1](https://github.com/xdanthy-lgtm/gadgetbridge-realme-watch5/issues/1) · Base `a973dba` · Rama `codex/watch5-v9-audio` · Código 264.

**Solo material sintético. Avisa y espera la confirmación del usuario antes de cada ensayo, incluido el silencio.** Si se oye cualquier fragmento en el Pixel, detén la prueba y comunica la secuencia. No uses llamadas, micrófono, conversaciones, carpetas privadas ni respuestas rápidas. Mantén firma, permisos, emparejamiento, firmware, cuentas y datos. No instales otra app de enlace.

## Compilación local

Con el árbol limpio, JDK 21 y el mismo SDK y entorno de firma que en v8.3, ejecuta lo siguiente.

```sh
git fetch origin codex/watch5-v9-audio
git switch --track origin/codex/watch5-v9-audio
git rev-parse HEAD
bash gradlew :app:testMainlineDebugUnitTest --tests '*WatchVoiceTest' --tests '*WatchExpandTest' --tests '*WatchLandscapeTest' --tests '*WatchPhotoHistoryTest'
bash gradlew :app:assembleMainlineDebug
```

Si ya tienes la rama, usa `git switch codex/watch5-v9-audio` y `git merge --ff-only origin/codex/watch5-v9-audio`. En Windows usa gradlew.bat. Aplica el [control de firma de v8](PRUEBA-v8.md#compilar-y-actualizar) y solo si coincide y tienes autorización usa `adb install -r RUTA_DEL_APK`. Comprueba con `adb shell dumpsys package nodomain.freeyourgadget.gadgetbridge.watchlab` que figure `2026.12.0-watch5-v9` y 264. Detente ante una firma distinta. No desinstales ni borres datos.

## Primero, biblioteca y perfiles

1. En el reloj observa si Música ofrece cambiar entre teléfono y música local, biblioteca, almacenamiento o salida por altavoz o auriculares. Registra las opciones y cifras agregadas. No abras pistas existentes ni compartas sus nombres. Si Realme Link ya está disponible con el reloj configurado, comprueba si muestra administración de música sin cambiar la vinculación. No inicies sincronización ni subas archivos. No abras la gestión de esferas para deducir capacidad de audio.
2. En **Watch 5 · WhatsApp**, habilita el diagnóstico temporal. Pulsa **Consultar SDP y perfiles del reloj** y espera 15 s. Guarda solo el resumen de perfiles y rutas. El estado 2 significa conectado. Audio Source indica emisión del reloj, Audio Sink indica recepción. SPP no demuestra que la gestión de música esté habilitada. Un resultado vacío no descarta compatibilidad.
3. En Bash filtra únicamente las señales v9. No publiques volcados completos del Pixel.

```sh
adb logcat -v monotonic -T 1 W5Check:I '*:S' | grep --line-buffered 'WA v9 '
```

## Comparar las rutas sin llamadas

Cierra otras reproducciones de forma normal. Con la aplicación visible, volumen prudente y el usuario preparado, pulsa una ruta y **Comprobar ruta con silencio · 5 s**. Cada intento es independiente. No se encadenan automáticamente.

| Ruta | Condición | Qué medir |
| --- | --- | --- |
| SCO · pista primero | Salida SCO seleccionable para la dirección de llamadas | Se inicia AudioTrack con silencio antes de pedir setCommunicationDevice |
| SCO · solicitar ruta primero | La misma salida | Se solicita el dispositivo antes de construir la pista |
| A2DP · multimedia | Android 16 o posterior y salida A2DP coincidente activa | Se usa USAGE_MEDIA y se verifica una sola salida real sin solicitar SCO |

Anota cuándo aparece HFP 12, si hay 10, pérdida de pista o cambio de dispositivo, y qué sucede primero. Compara con 845 y 859 ms. Si hay cierre temprano, repite una vez con silencio y pasa a la otra ruta. La ausencia de HFP 10 en el registro puede deberse a que la app ya cerró la sesión al perder la pista. El código 0x13 por sí solo no explica la política del reloj. Si ninguna ruta termina la prueba silenciosa, devuelve los resultados antes de intentar tonos.

## Ensayo audible

1. Solo con una ruta que haya completado el silencio, pulsa **Cargar tono Opus · 5 s**. Espera el aviso y confirma que no se oye nada. Activa **Activar mando de audio v9**. El mando reserva los controles de música durante tres minutos desde la última tecla. Encontrar teléfono sigue disponible para buscarlo.
2. Avisa y espera. El usuario debe pulsar **Play desde Música en el reloj**. La carga y la selección nunca deben iniciar sonido. Espera la estabilización de 1,5 s seguida del tono. Confirma de viva voz que se oyó completo en el reloj y que no sonó el Pixel. Si faltan teclas BLE, anótalo por separado. El botón Play del Pixel solo sirve para aislar un fallo del mando.
3. Solo si funciona, repite con 15, 30 y 60 s. Prueba después una sesión separada de pausa, reanudación y volumen. Con límite de cinco notas, Anterior debe elegir la más antigua adyacente y Siguiente la más reciente adyacente. Se necesita Play tras cambiar de selección. No alteres el límite del usuario si ya es menor.
4. Con autorización y un tono sintético, comprueba la pérdida de alcance y el regreso. Debe detenerse sin desvío audible al Pixel ni reinicio espontáneo. Tras reconectar, vuelve a consultar el perfil, carga otra muestra y activa el mando manualmente. Prueba también el inicio desde el reloj con Pixel bloqueado. Para terminar pulsa **Detener audio v9 y vaciar memoria**. Solo borra la cola temporal de audio.

## Devolución por GitHub

Añade `watch5-lab/RESULTADOS-v9.md` en esta rama, cita el commit y responde en #1. Incluye versión, compilación, firma coincidente, resultados de pruebas, Android, firmware si es visible, biblioteca, resumen SDP y una fila por intento. Omite direcciones, nombres de dispositivos personales, chats, archivos, URI y registros sin filtrar.

| Ruta y orden | Pantalla Pixel | Silencio o tono | Inicio reloj o Pixel | HFP 12→10 ms | Ruta efectiva | ms consumidos | Duración oída en reloj | Pixel en silencio | Motivo de corte |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |

Documenta también selección, pausa, volumen y reconexión. Un `completado=true` acredita avance de la pista. Solo el usuario puede confirmar audibilidad y exclusividad. Mantén abierta #1 hasta comprobar todos los criterios.
