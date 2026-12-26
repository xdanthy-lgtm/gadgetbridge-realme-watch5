# Watch 5 · Llamadas de WhatsApp y notas de voz

Rama `codex/watch5-v9.4-ruta-llamadas` · v9.4 (268) · Base v9.3 (267) `41316d9` · [Incidencia abierta #1](https://github.com/xdanthy-lgtm/gadgetbridge-realme-watch5/issues/1).

## Isabel · solo una lectura con la 267 instalada

Solo cuando el usuario lo indique. Con el Pixel en reposo, el Watch 5 conectado y ADB ya autorizado, ejecuta desde el repositorio las dos líneas siguientes. Si hay una llamada, suena el teléfono, hay otra reproducción o el reloj no es el único manos libres, no hagas la lectura ni cambies conexiones. No compiles, instales, revises código ni repitas ensayos.

```sh
git fetch origin codex/watch5-v9.4-ruta-llamadas
git show FETCH_HEAD:watch5-lab/hfp_idle.py | python -
```

Usa el Python 3 disponible. Si falla la descarga de la rama, detente antes del segundo comando. Copia solo la línea HFP en la incidencia. Si no se puede ejecutar, basta con indicar el primer impedimento. No hace falta cambiar de rama. No abras WhatsApp, no hagas ni simules llamadas y no pulses silencio o Play.

[El lector](hfp_idle.py) consulta Bluetooth, el identificador local de WhatsApp del usuario actual y AudioService. Filtra en el propio Pixel antes de transmitir los indicadores. No guarda volcados, direcciones, conversaciones, identificadores, números ni horas. No usa el micrófono, no abre una ruta, no escribe en el reloj ni cambia permisos. Si detecta una llamada o timbre devuelve `ocupado`. Si Android omite un campo, `?` significa desconocido. Las lecturas no son simultáneas.

## Qué está comprobado

- [Isabel, 267](https://github.com/xdanthy-lgtm/gadgetbridge-realme-watch5/issues/1#issuecomment-8098790787) observó un único HFP conectado en el Pixel 9 Pro XL. La pista auxiliar de ceros avanzó. Durante la espera de 25 s Android ofreció cero candidatas SCO, ninguna oculta y ninguna selección manual. Puerto y evento HFP 12 quedaron en −1 y la pista principal consumió 0 ms. El código de 267 solo solicita `setCommunicationDevice` una vez identificado el puerto. En este intento nunca llegó a solicitarlo.
- A2DP estaba desconectado y la caché no mostró Audio Sink. Las llamadas pueden usar HFP sin A2DP. La caché no descarta todas las capacidades del reloj.
- El usuario informa que puede contestar WhatsApp desde el reloj y oye la llamada en el Pixel. No se ha medido esa llamada. Los cierres SCO a los 845 y 859 ms con 0x13 pertenecen a otras pruebas que sí alcanzaron el enlace. Ese código no identifica por sí solo la causa interna.

## Hipótesis y evidencia del código

Contestar, seleccionar el manos libres, establecer SCO y mantener la pista en esa salida son operaciones distintas. Estas referencias explican rutas posibles en AOSP. Desconocemos qué versión y opciones concretas usan el Pixel, su módulo Bluetooth y WhatsApp.

1. El [evento HFP de contestar][evento] llega a [HeadsetSystemInterface][respuesta]. Si la política permite activar el dispositivo, Android intenta hacerlo. A continuación llama a `answerCall()` incluso cuando la política omite ese intento o la activación falla. Un botón que contesta no demuestra dónde se escucha.
2. [Bluetooth][conexion] puede dejar un reloj sin activar tras conectar HFP. [La clasificación][clase] puede venir de la clase Bluetooth o de metadatos. [Telecom][telecom] tiene una opción que evita elegir automáticamente un reloj inactivo. Según las rutas disponibles, [puede preferir el teléfono][defecto]. Falta saber si la llamada observada siguió este camino.
3. El [servicio HFP][aceptacion] comprueba, entre otras condiciones, que el equipo sea el activo. [AudioService][publicacion] registra el cambio y [la lista de comunicación][lista] parte de las salidas publicadas. Si falta el reloj, esperar más o cambiar el orden de arranque de AudioTrack no crea el puerto. Si sí se activó y luego se perdió SCO, hay que investigar esa transición por separado.
4. En Gadgetbridge, `VeryFitSupport.onSetCallState` cede el reproductor experimental y notifica al manejador de respuestas. No elige la salida de WhatsApp. El [selector de comunicación][selector] del reproductor solo se usa durante una prueba o reproducción explícita. No intentamos forzar la ruta de otra aplicación, invocar APIs privadas, simular telefonía ni abrir el reconocimiento de voz.

## Cómo interpretar la línea

| Dato | Interpretación y decisión |
| --- | --- |
| HFP y reposo | Solo se atribuyen los valores individuales si hay un único HFP conectado y los demás están desconectados. Si falta certeza, no identificar el equipo por nombre. |
| activo, audioSO | Indican si Bluetooth y AudioService, respectivamente, registran un manos libres activo. Dos ceros con HFP=1 serían compatibles con la falta de puerto en 267. Una discrepancia merece investigar el traspaso entre servicios. El estado en reposo no demuestra el de la llamada anterior. |
| gestorSO, claseReloj | El primero identifica qué componente gestiona SCO. El segundo solo se afirma si AudioService publica la clase de reloj de pulsera. Ninguno prueba audibilidad. |
| permite, estado | El permiso global de ruta es independiente de la política individual. El [estado HFP][estado] 10 significa audio desconectado, 11 en conexión y 12 conectado. El 10 es normal en reposo. |
| contestar,conectar | Son las [políticas HFP][politica] al contestar y al conectar, respectivamente. 0 equivale a sin configurar, 1 a permitir y 2 a no permitir. Un primer 2 sería evidencia de que la ruta HFP de AOSP omite activar el reloj al contestar. |
| historial | Si queda una orden HFP de contestar en el registro circular, A y hasta ocho [transiciones de audio][hal] posteriores. 1 indica conectando, 2 conectado, 3 desconectando y 0 desconectado. A sola no acredita conexión. A120 admite que hubo conexión y cierre, incluso el cierre normal al finalizar. No determina la duración, aplicación, audibilidad, causa ni destino final. Los eventos pueden haberse perdido o pertenecer a otra sesión. |
| solicitudWA | Última [petición explícita][peticion] de salida que queda en el [registro de AudioService][registro] atribuible al identificador local de WhatsApp. `earpiece` indica auricular del teléfono, `speaker` altavoz, `bt_sco*` manos libres, `ble_headset` auricular BLE y `other` otra salida. Una petición puede fallar o haberse liberado. Puede corresponder a otra sesión y no necesariamente al reloj. Si la selección la hizo Telecom o el registro rotó puede faltar. No correlacionar con A sin evidencia adicional. |

## Cambios de 268

- La aplicación cede su audio al reconocer la categoría de llamada o la plantilla CallStyle de WhatsApp, antes de los filtros de reenvío. Solo usa esos metadatos. Cancela la prueba o decodificación activa, invalida la comprobación de silencio, devuelve el mando si lo tenía y conserva la cola sin reanudar. Bloquea un nuevo inicio con modo de audio ocupado. Esto reduce un posible conflicto durante una prueba. No explica por sí solo una llamada con el reproductor inactivo. Depende de que Android entregue el aviso o el estado de llamada.
- El botón **Ver perfiles en reposo** permite consultar caché, clase Bluetooth, conexión y salidas sin iniciar SDP ni reproducir sonido. El lector ADB funciona con la 267 instalada y permite evitar otra instalación ahora.
- Siguen bloqueados los audios privados. Sin nuevas acciones de WhatsApp, pruebas de llamada, cambios de firmware ni escrituras en la biblioteca. El criterio pendiente sigue siendo oír los cuatro tonos exclusivamente en el reloj con confirmación del usuario.

## Validación en la nube

```sh
python3 -B watch5-lab/tests/test_hfp_idle.py
bash watch5-lab/tests/simulate-voice9.sh
python3 -B watch5-lab/tests/voice8.py
python3 -B watch5-lab/tests/voice9.py
```

Ocho pruebas del filtro con texto ficticio y shell local. Los cuatro tonos Opus y MP3 de 5, 15, 30 y 60 s se decodificaron sin salida de sonido. La simulación de flujo completó 400 recorridos continuos, 200 pausas y 200 desconexiones con reanudación explícita. Las 6000 pérdidas tempranas detuvieron el envío antes del tono.

Se compilaron las clases Java de audio contra Android 37.2 con JDK 21 y se aprobaron las 25 pruebas de `WatchVoiceTest` en un módulo aislado con Robolectric 4.14.1 (API 34), Mockito 5.14.2 y dobles del soporte BLE y servicios ajenos al audio. Se comprobaron la liberación de la pista auxiliar sin reintentar, la invalidación del silencio y la consulta pasiva. La clasificación se probó con metadatos en memoria sin publicar avisos. No se ejecutaron llamadas ni audio en un dispositivo.

Gradle terminó la configuración del proyecto, pero detuvo la compilación completa porque falta aceptar la licencia de Android SDK Platform 37.2 en esta nube. No se aceptó ninguna licencia. No hay APK nueva ni verificación por ADB desde aquí. La lectura solicitada usa la instalación existente.

[peticion]: https://github.com/aosp-mirror/platform_frameworks_base/blob/1cdfff555f4a21f71ccc978290e2e212e2f8b168/services/core/java/com/android/server/audio/AudioService.java#L7004-L7031
[registro]: https://github.com/aosp-mirror/platform_frameworks_base/blob/1cdfff555f4a21f71ccc978290e2e212e2f8b168/services/core/java/com/android/server/audio/AudioDeviceBroker.java#L407-L420
[respuesta]: https://github.com/aosp-mirror-neo/platform_packages_modules_Bluetooth/blob/745ee92b87ed62b5a8a1bac47d5df8cad623bf59/android/app/src/com/android/bluetooth/hfp/HeadsetSystemInterface.java#L113-L131
[evento]: https://github.com/aosp-mirror-neo/platform_packages_modules_Bluetooth/blob/745ee92b87ed62b5a8a1bac47d5df8cad623bf59/android/app/src/com/android/bluetooth/hfp/HeadsetStateMachine.java#L1166-L1176
[conexion]: https://github.com/aosp-mirror-neo/platform_packages_modules_Bluetooth/blob/745ee92b87ed62b5a8a1bac47d5df8cad623bf59/android/app/src/com/android/bluetooth/btservice/ActiveDeviceManager.java#L351-L378
[clase]: https://github.com/aosp-mirror-neo/platform_packages_modules_Bluetooth/blob/745ee92b87ed62b5a8a1bac47d5df8cad623bf59/android/app/src/com/android/bluetooth/Utils.java#L183-L201
[telecom]: https://github.com/aosp-mirror-neo/platform_packages_services_Telecomm/blob/766788dd0c6f91cfb50a0647ebf8a61f5f604504/src/com/android/server/telecom/CallAudioRouteController.java#L1438-L1478
[defecto]: https://github.com/aosp-mirror-neo/platform_packages_services_Telecomm/blob/766788dd0c6f91cfb50a0647ebf8a61f5f604504/src/com/android/server/telecom/CallAudioRouteController.java#L1268-L1305
[aceptacion]: https://github.com/aosp-mirror-neo/platform_packages_modules_Bluetooth/blob/745ee92b87ed62b5a8a1bac47d5df8cad623bf59/android/app/src/com/android/bluetooth/hfp/HeadsetService.java#L2596-L2638
[publicacion]: https://github.com/aosp-mirror/platform_frameworks_base/blob/1cdfff555f4a21f71ccc978290e2e212e2f8b168/services/core/java/com/android/server/audio/BtHelper.java#L965-L986
[lista]: https://github.com/aosp-mirror/platform_frameworks_base/blob/1cdfff555f4a21f71ccc978290e2e212e2f8b168/services/core/java/com/android/server/audio/AudioDeviceBroker.java#L661-L671
[selector]: https://developer.android.com/reference/android/media/AudioManager#setCommunicationDevice(android.media.AudioDeviceInfo)
[estado]: https://developer.android.com/reference/android/bluetooth/BluetoothHeadset#STATE_AUDIO_CONNECTED
[politica]: https://github.com/aosp-mirror-neo/platform_packages_modules_Bluetooth/blob/745ee92b87ed62b5a8a1bac47d5df8cad623bf59/framework/java/android/bluetooth/BluetoothSinkAudioPolicy.java#L245-L291
[hal]: https://github.com/aosp-mirror-neo/platform_packages_modules_Bluetooth/blob/745ee92b87ed62b5a8a1bac47d5df8cad623bf59/android/app/src/com/android/bluetooth/hfp/HeadsetHalConstants.java#L30-L33
