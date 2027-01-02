# WatchLab v9.8 (272) · Inventario de Actions para Leopard Installer

Base `7b25d1e`. La consulta usa el inventario que Android ya tiene en la sesión activa del Realme Watch 5. La sincronización normal de Gadgetbridge se conserva. Esta consulta no solicita conexión, descubrimiento de servicios, lectura de valores BLE, suscripciones, escritura ni cambio de modo.

## Interfaz

El instalador usa una difusión ordenada explícita al componente existente `nodomain.freeyourgadget.gadgetbridge.watchlab/nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit.WatchDemo`, protegido por `android.permission.DUMP`. Acción `watchlab.leopard.V1`, extra de cadena `request` de 32 caracteres hexadecimales en minúscula. El identificador vincula la respuesta a la petición. Debe ser nuevo en cada consulta. Se descartan peticiones mal formadas o sin difusión ordenada.

`resultData` devuelve `L5_<request>_<estado>`. [WatchLeopard.java](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/service/devices/veryfit/WatchLeopard.java) acepta un solo reloj inicializado y un trabajo a la vez en la cola existente. Descarta las respuestas tardías o de otra sesión. El plazo local es de 3,5 segundos.

| Estado | Significado |
|---|---|
| `BUSY` | Trabajo en curso o reloj ocupado. |
| `UNAVAILABLE` | Faltan datos de sesión o inventario fiable, hubo un error, venció el plazo o cambió el enlace. |
| `OK_<producto>_<plataforma>_<x.y.z>_<longitud>_<perfil>` | Metadatos de la misma sesión. Los campos numéricos se expresan en decimal. |

El producto y la plataforma proceden de la respuesta VeryFit 02 01. La versión usa solo los tres primeros bytes de datos de 02 EB. La longitud cuenta los datos de esa respuesta, excluida la cabecera de dos bytes. No se devuelve el resto del mensaje ni se deduce de él un sufijo de compilación. Las respuestas se observan durante la inicialización habitual. El diagnóstico omite direcciones, nombres, conversaciones, claves y valores de características.

## Cómo interpretar el perfil

Se comparan los UUID completos con el [ejemplo del SDK de Actions](https://github.com/lvgl/lv_port_actions_technology/blob/26f51e584940d5b141cd1d09d2629d69b595f579/action_technology_sdk/application/bt_watch/src/ota/ota_app_background.c#L216-L253). Se exige una instancia del servicio VeryFit en el inventario.

- `MATCH` requiere el servicio primario OTA, RX con escritura con y sin respuesta, TX con notificaciones y un descriptor CCC 2902 asociado a TX. Se comparan las propiedades anunciadas sin ejercerlas.
- `PARTIAL` indica un servicio presente con una diferencia en los campos comprobados.
- `ABSENT` indica que el servicio OTA no aparece en este inventario. Podría aparecer en otro modo.
- `AMBIGUOUS` señala duplicados del servicio OTA, las características o el descriptor.

Una coincidencia describe la estructura publicada en el modo actual. Sigue pendiente probar la compatibilidad del firmware, el arranque temporal y la recuperación con el sistema averiado. No se ha habilitado ninguna transferencia OTA.

## Validación

`WatchLeopardTest` usa objetos GATT simulados para comprobar el contrato, el filtrado de datos, los perfiles y la desconexión. Las pruebas locales de Python se ejecutan con `python -B -m unittest discover -s watch5-lab/tests`. Para una futura validación autorizada en Windows, [install98.py](install98.py) reutiliza las comprobaciones de paquete, firma local y modelo de teléfono de la v9.7. Por defecto solo compila. Las pruebas de ordenador no confirman los servicios del reloj físico.
