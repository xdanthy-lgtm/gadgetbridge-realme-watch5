# Investigación de audio · Iteración 1

Estado experimental. La [v8.3](RESULTADOS-v8.3.md) validó imágenes. El último dato físico de audio comunicado es HFP activo con caídas SCO a los 845 y 859 ms, seguidas de salida por el auricular del Pixel. No hay todavía mediciones físicas de v9.

## Biblioteca interna

La [guía de transferencia de IDO](https://github.com/idoosmart/Native_GitBook/blob/bef2c8afc8423856c5567ace5b3323534144541c/en/doc/transfer/IDOTransMusicModel.html) exige MP3 a 44,1 kHz. Primero se registra una canción con identificador, tamaño y nombre. La transferencia debe coincidir con ese registro. La guía indica borrar para sustituir nombres. Aquí se prohíbe sustituirlos y se debe abortar ante colisión.

La [consulta de biblioteca](https://github.com/idoosmart/Native_GitBook/blob/bef2c8afc8423856c5567ace5b3323534144541c/en/doc/get/IDOGetBleMusicInfo.html) depende de getSupportV3BleMusic y getSupportGetBleMusicInfoVerV3. El [modelo de inventario](https://github.com/idoosmart/Native_GitBook/blob/bef2c8afc8423856c5567ace5b3323534144541c/en/doc/model/IDOMusicInfoModel.html) contiene capacidad total, usada y libre, canciones y carpetas. El [ejemplo Android](https://github.com/idoosmart/IDOAndroidBleSDK-_UPDATE/blob/070cd9e205cadd65e898a71729b6230d63fa7902/Demo/src/main/java/test/com/ido/music/MusicManagerActivity.java) usa queryMusicAndFolderInfo, una configuración específica de música y transporte SPP o transferencia común según la conexión.

Estas fuentes son del SDK de la familia IDO. Falta verificar las capacidades, comandos en el cable y salida local del Realme Watch 5. La biblioteca podría reproducir únicamente en auriculares Bluetooth. No se ha comprobado que Realme Link ofrezca esta función para este modelo. El código de Gadgetbridge FRAMED_MUSIC lleva título, estado, duración, posición y volumen. VeryFitFileUpload por sí solo no registra pistas. No se enviaron comandos inventados ni se usaron recursos de esferas. La siguiente evidencia necesaria es la del [ensayo de Isabel](PRUEBA-v9.md). Sin catálogo verificable, asignación de ID y comprobación de propiedad, la escritura queda bloqueada.

## Resultados reproducibles en la nube

- `python3 watch5-lab/tests/voice8.py` verificó Ogg Opus mono a PCM16, 48 kHz, exactamente 240000, 720000, 1440000 y 2880000 muestras. Solo tonos sintéticos.
- `python3 watch5-lab/tests/voice9.py` preparó MP3 mono a 44,1 kHz y 96 kb/s. Se decodificaron completos y se comprobaron frecuencia, amplitud y duración. En esta ejecución ocuparon 60857, 180915, 360847 y 720710 bytes. Con `--zip ARCHIVO_NUEVO.zip` se exportan a un ZIP exclusivo con manifiesto de tamaños. No conecta al reloj. No hay evidencia de que el reproductor admita Ogg, Opus, AAC o PCM crudo.
- 13 pruebas de WatchVoiceTest aprobadas con JUnit y Robolectric API 34 en un módulo aislado con dobles del soporte BLE y funciones externas al audio. Se compiló el código Java de audio contra Android 37.2. La compilación completa con Gradle 9.9.3, JDK 21 y Build Tools 36 se detuvo al solicitar aceptación de la licencia de la plataforma Android 37.2. No se aceptó en nombre del usuario. No se generó ni instaló APK en la nube.

## Protección y límites

La v9 compara dos órdenes de inicio SCO y una ruta multimedia A2DP con la dirección de llamadas conocida. Se comprueban foco, conexión, modo y [ruta efectiva](https://developer.android.com/reference/android/media/AudioTrack#getRoutedDevices()). Se usa [setCommunicationDevice](https://developer.android.com/reference/android/media/AudioManager#setCommunicationDevice(android.media.AudioDeviceInfo)) solo para SCO. El ensayo silencioso usa cinco segundos de ceros a volumen cero tras la estabilización. El controlador registra los milisegundos consumidos y actualiza el progreso del reloj. No se solicita micrófono ni se emulan llamadas.

Android puede redirigir audio ya almacenado antes de emitir una devolución de ruta. Por eso la v9 bloquea la recepción privada, el modo antiguo de carpetas y sus activaciones persistentes sin borrar la preferencia. Solo usa los cuatro recursos Opus empaquetados. La asociación de remitente y adjunto se ensayó con avisos sintéticos en memoria. No se verificaron permisos de lectura de URI de WhatsApp reales. No hay evidencia de escucha física en esta iteración.
