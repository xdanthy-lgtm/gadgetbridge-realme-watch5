# Watch 5 · v9.2 · Diagnóstico de salida SCO

La [prueba física 265](https://github.com/xdanthy-lgtm/gadgetbridge-realme-watch5/issues/1#issuecomment-7956223025) terminó antes de solicitar SCO o crear la pista. El error no distingue una salida ausente de una dirección oculta o distinta. No demuestra un nuevo cierre remoto 0x13.

En 266 se consulta el estado de perfiles existente sin solicitar emparejamiento ni SDP. Una comprobación manual toma el foco transitorio y activa el modo de comunicación antes de consultar las salidas. Durante un máximo aproximado de cuatro segundos se relee el inventario cada 200 ms. Solo se pide SCO una vez si hay una salida identificada. Una dirección oculta exige corroborar el puerto por ID y tipo en la tabla de salidas actual con la dirección clásica exacta. La app rechaza nombres, candidatos ambiguos y direcciones diferentes. El tiempo de espera no cuenta para la estabilización de 1,5 s ni los cinco segundos de silencio. La reproducción de tonos requiere silencio completo para esa ruta, dirección y sesión. El audio privado sigue bloqueado.

En la nube pasaron 19 pruebas aisladas con Robolectric, incluida la salida que aparece a los 3,2 s, la ausencia de salida, las direcciones ocultas, los conflictos de puerto y el cambio al auricular. El ensamblado completo y el comportamiento físico de 266 están pendientes.

## Isabel · solo cuando lo pida el usuario

Usa la rama `codex/watch5-v9.2-sco` y código 266. Compila solo si falta APK con `gradlew :app:assembleMainlineDebug`. Comprueba paquete y firma, actualiza en el sitio con `adb install -r` y confirma la versión. Ante error, detente. No cambies permisos, datos ni emparejamiento. Sin revisión, pruebas de código ni informe.

Avisa y espera autorización. En Watch 5 · WhatsApp deja SCO pista primero. Pulsa una vez **Comprobar ruta con silencio · 5 s**. Espera el estado final. Sin Play, tonos, mando ni reintentos. Responde en #1 en una línea con 266, Vinculado, HFP (total), SCO seleccionable y estado final completo. Omite datos privados. HFP 2 indica conexión del perfil para la dirección guardada. El total cuenta todos los dispositivos HFP conectados.
