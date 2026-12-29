# Watch 5 · Vista privada de modelo y fabricante

**v9.7 (271)** · Base v9.6 (270), `07c3d2d` · Paquete `nodomain.freeyourgadget.gadgetbridge.watchlab`

Si el propio reloj muestra el modelo y la revisión en **Ajustes → Acerca de** o un menú similar, anótalos primero. La v9.6 puede seguir instalada mientras tanto. Esta actualización es opcional.

## Isabel · una instalación y una consulta

Solo al recibir la indicación del propietario. Usa el equipo y el almacén de firma de la 270, con el Pixel 9 Pro XL como único dispositivo ADB autorizado. Con el árbol limpio, ejecuta cada línea solo si terminó bien la anterior.

```sh
git fetch origin codex/watch5-v9.7-vista-local
git switch --detach FETCH_HEAD
python -B watch5-lab/install97.py --install
```

El [instalador](install97.py) compila localmente, comprueba modelo de teléfono, paquete, versión de la nueva APK y firma coincidente con la instalada, actualiza con `adb install -r` y verifica la versión final. Sin `--install` solo compila. Ante un error, informa del primer impedimento y detente. Conserva los datos, la clave y los permisos. Evita repetir pruebas de laboratorio o activar registros. Si solo se autorizó instalar, termina aquí.

1. Espera a que el Watch 5 esté conectado y en reposo. Abre **Watch 5 · WhatsApp → Consultar hardware · solo lectura** una vez. No actives el diagnóstico de 20 minutos.
2. Si se habilita **Ver datos locales**, avisa al propietario. Tiene un minuto para pulsarlo desde que se completa la lectura. Los campos aparecen en una ventana privada durante 20 segundos o hasta pulsar **Ocultar**. El propietario debe observarla directamente en el teléfono. No intentes extraer el texto por ADB.
3. Comunica únicamente el modelo técnico y el fabricante si son inequívocos y el propietario lo autoriza. Si el campo es un nombre personal, una serie, una dirección, un texto genérico o un valor que no reconoces, indica «sin referencia identificable». Si el botón está desactivado, informa del estado de los dos campos del informe normal. No envíes capturas, registros ni volcados.

## Alcance técnico

La v9.6 omitía formatos desconocidos en el informe seleccionable. La v9.7 conserva ese filtro y añade una vista separada para los campos de modelo (2A24) y fabricante del producto (2A29). Reutiliza las respuestas correctas del mismo servicio de información BLE 180A y la misma sesión. Pulsar el botón de vista local no inicia otra lectura.

Solo se admiten etiquetas de texto acotadas. Los formatos incompatibles y posibles identificadores se ocultan. La detección automática tiene límites. Revisa el contenido antes de comunicarlo. La ventana privada bloquea capturas normales y deshabilita la selección de texto. Se descarta al cerrar el informe, salir de la pantalla o detectar un cambio de sesión. Las dos respuestas se ocultan también en el registro de lecturas de la cola BLE de Watch 5.

Esta función no envía comandos VeryFit, escribe características ni inicia emparejamientos. Se conserva la sincronización normal de la aplicación. El fabricante del producto puede diferir del fabricante del procesador. Una etiqueta genérica no permite deducir el SoC, la PSRAM, la flash o la revisión de placa. No se ha instalado ni probado la 271 en el reloj o el Pixel desde la nube.

## Verificación automatizada en la nube

Pasaron las 90 pruebas de Watch 5, con 16 de diagnóstico, 5 de interfaz, 44 de fotos y 25 de audio. Pasaron también las 13 pruebas Python. La simulación de Android verificó, entre otras cosas, la separación del informe y la ventana, el bloqueo de selección, el cierre tras 20 segundos, la caducidad si no se abre en un minuto y la desconexión.

Se utilizó la misma [copia aislada de comprobación de la 270](PRUEBA-v9.6.md#verificación-en-la-nube), con las fuentes de aplicación y pruebas de la 271, dependencias de JitPack compiladas desde sus etiquetas originales y firma desactivada solo en la copia de comprobación. El instalador local utiliza la configuración habitual del repositorio y requiere la clave ya existente. No instales la APK sin firmar.
