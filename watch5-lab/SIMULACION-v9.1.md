# Audio v9.1 · Evidencia de simulación

Rama `codex/watch5-v9.1-simulacion`, base `d53c537`, versión `2026.12.0-watch5-v9.1`, código 265. Candidata para diagnóstico. **La reproducción de WhatsApp permanece bloqueada**. Esta revisión no autoriza instalar ni reproducir nada.

## Qué cambió

Antes bastaba que Android indicara la ruta correcta durante 1,5 s para empezar a enviar PCM aunque el contador de reproducción siguiera en cero. Se notificaba reproducción aunque la primera escritura aceptara cero bytes. La posición al pausar podía volver al inicio si el contador se reiniciaba al perder el dispositivo.

Ahora VoiceOutput y el simulador usan la misma clase VoiceStream. Exige también avance reciente de la pista durante el silencio y una escritura positiva antes de anunciar el inicio. Solo progresa según las muestras consumidas por la pista. Conserva la última posición válida si el contador retrocede. Comprueba otra vez la ruta antes de escribir y limita a 40 ms el PCM pendiente contabilizado por la aplicación. Este límite no incluye los búferes del sistema ni del reloj.

## Pruebas reproducibles sin dispositivo

Desde la raíz, con JDK 17 o posterior, FFmpeg, FFprobe y Python 3, ejecuta lo siguiente.

```sh
python3 watch5-lab/tests/voice8.py
python3 watch5-lab/tests/voice9.py
bash watch5-lab/tests/simulate-voice9.sh
```

El simulador decodifica los cuatro Opus empaquetados con FFmpeg hacia una tubería, sin salida sonora. Simula un consumidor PCM mono a 48 kHz, variando el momento de adquisición de ruta, la capacidad de cola, los intervalos entre escrituras, las escrituras parciales y los intentos sin espacio. Las semillas se mantienen al repetir la prueba. No se suman dos rondas idénticas como evidencia independiente.

| Tono | Completas sin interrupción | Pausa y continuación | Corte y continuación explícita | Cortes de arranque |
| --- | --- | --- | --- | --- |
| 5 s | 100 | 50 | 50 | 1500 |
| 15 s | 100 | 50 | 50 | 1500 |
| 30 s | 100 | 50 | 50 | 1500 |
| 60 s | 100 | 50 | 50 | 1500 |

Las 400 reproducciones continuas y las 400 interrumpidas alcanzaron el final con las posiciones esperadas. Cada corte de arranque entre 1 y 1500 ms, incluidos 845 y 859 ms, quedó bloqueado antes de enviar el tono. Volver a indicar una ruta válida no reactivó la sesión. La continuación tras un corte crea un flujo nuevo al que el simulador proporciona la posición guardada. Una desconexión BLE completa en la app descarta la cola por privacidad y exige recargar.

Pasaron 16 pruebas de WatchVoiceTest con Robolectric API 34 y dobles del dispositivo y del entorno externo al audio. Se probaron ambos órdenes SCO con AudioManager y AudioTrack simulados, cambio a auricular, cese de escrituras, silencio, pausa, vaciado y liberación de pista, foco y ruta. Se comprobó el filtro de salida A2DP por tipo, dirección y API. El simulador no reproduce la negociación HFP, los códecs Bluetooth ni la latencia real. Una posición final correcta tampoco descarta huecos audibles.

## Qué falta antes de uso real

Sigue pendiente el ensamblado completo. La nube no tiene aceptada la licencia de la plataforma 37.2. La validación local debe cubrir MediaCodec en el Pixel, estabilidad de SCO o A2DP, el tiempo de aviso del desvío y confirmación auditiva del usuario. Si la caída remota continúa antes de 1,5 s, el resultado esperado es silencio. No se ha resuelto la causa de 0x13. Sigue pendiente consultar las opciones del reproductor interno descritas en [la investigación de IDO](AUDIO-v9.md).

Para Isabel, cuando el usuario autorice el ensayo, aplica [la guía v9](PRUEBA-v9.md) sustituyendo la rama por `codex/watch5-v9.1-simulacion`, el código por 265 y la versión por v9.1. Los controles y el filtro de diagnóstico mantienen la etiqueta v9. Añade `watch5-lab/RESULTADOS-v9.1.md` y comunica el commit en #1. Avisa y espera antes de cada prueba. Detente al primer sonido en el Pixel.
