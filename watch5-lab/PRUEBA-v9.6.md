# Realme Watch 5 · Diagnóstico de hardware v9.6 (270)

Base v9.5 (269) en `1d31e69`. Paquete `nodomain.freeyourgadget.gadgetbridge.watchlab`. Isabel confirmó en esa versión firmware 1.3.0, HW N/A y conexión BLE y clásica. La lectura física de la v9.6 está pendiente. Un campo N/A puede significar que el controlador anterior nunca rellenó la revisión. Los errores de `run-as` y la ausencia de `sqlite3` impiden usar esas vías de inspección y no explican por sí solos qué expone el reloj.

## Isabel · instalar y hacer una lectura

Con autorización para actualizar el Pixel 9 Pro XL, usa el entorno habitual de la 269 y el mismo almacén de firma. Con el árbol limpio y un único Pixel ya autorizado por ADB, ejecuta cada línea solo si la anterior funcionó.

```sh
git fetch origin codex/watch5-v9.6-diagnostico
git switch --detach FETCH_HEAD
python -B watch5-lab/install96.py --install
```

El [instalador](install96.py) compila localmente, comprueba paquete, versión, modelo y firma coincidente, actualiza con `adb install -r` y verifica la 270. Sin `--install` solo compila. Si falla, conserva la instalación y comunica el primer error. Sin desinstalar, cambiar permisos, crear claves ni borrar datos. Si solo se autorizó instalar, termina aquí.

1. Espera a que Gadgetbridge indique que el Watch 5 está inicializado y en reposo. Usa la conexión habitual. No fuerces desconexiones ni emparejamientos.
2. En el menú lateral abre **Watch 5 · WhatsApp → Consultar hardware · solo lectura** una vez. Espera hasta 9 segundos con el diálogo abierto. Deja apagado el diagnóstico de 20 minutos. No hace falta abrir WhatsApp ni usar el gestor de carátulas.
3. Devuelve a la persona usuaria esta línea con lo que aparezca, incluidos los valores ausentes. El texto del diálogo se puede seleccionar manualmente. Si aparece una solicitud de vinculación, un error, una desconexión o un tiempo agotado, detente y comunica el estado. Sin reintentos, pruebas de sonido, llamadas, fotos, volcados de ADB o registros completos.

```text
270 | producto IDO … | plataforma … | versión adicional … | FW 02 EB … | modelo … | fabricante … | HW … | FW BLE … | SW … | PnP … | esferas (sesión/histórico/ausente) … | incidencia …
```

## Qué consulta el botón

- VeryFit ya pide información durante la conexión normal. El diagnóstico interpreta en memoria las respuestas recibidas en esa sesión. Enviar otro comando VeryFit, incluso de consulta, exigiría escribir en una característica. El botón no envía comandos VeryFit, no inicia conexión, no activa notificaciones BLE ni solicita inventarios. La sincronización y la recuperación normales de v9.5 siguen funcionando de forma independiente.
- En el servicio estándar [Device Information](https://www.bluetooth.com/specifications/specs/device-information-service-1-2/) `180A` del enlace activo solo admite seis campos con propiedad READ y referencia inequívoca. Lee en serie el modelo `2A24`, fabricante del producto `2A29`, revisión de hardware `2A27`, firmware `2A26`, software `2A28` y PnP `2A50`. El VID de PnP identifica la entidad que asigna el producto. Puede diferir del fabricante del chip.
- Se omiten el número de serie, identificadores de sistema, direcciones y textos fuera de los formatos admitidos. El informe no se guarda, exporta ni copia automáticamente. El cierre del diálogo interrumpe las lecturas siguientes. Cada solicitud tiene un máximo de 2 s dentro de un presupuesto total de 8 s. Una respuesta tardía tras un tiempo agotado no se reutiliza en otra consulta de esa conexión.
- Si el servicio está ausente o el reloj ocupado, se muestra la información disponible. Una pérdida de sesión invalida la lectura en curso. No se añaden permisos ni se habilita la depuración de la aplicación.

## Cómo interpretar los datos

| Evidencia | Alcance |
| --- | --- |
| VeryFit `02 01` | Identificador interno IDO de 16 bits en orden de menor a mayor peso y código de plataforma en el byte 10, contando desde cero tras la cabecera. Se exige una estructura reconocida. El ID puede diferir del modelo comercial. |
| Plataforma `90` decimal / `0x5A` | IDO la asocia a Actions Technology. El ejemplo de IDO con producto 7698 es de un simulador. Se necesita el valor real de este reloj para atribuirle esa familia. Un cero también puede ser relleno. |
| Versión adicional | Señala si el firmware declara otra consulta de versión. IDO documenta un campo `pcb_version` en esa otra operación. El botón no la envía. Un indicador positivo por sí solo no determina la revisión. |
| `02 EB`, `02 02`, `02 07` y `02 F9` | Firmware de tres componentes, funciones, alarmas y límite de contactos. El signo `?` indica que falta el byte de una función. |
| Inventario de esferas | Se usa la cuota lógica en bytes de una trama completa de la sesión con CRC válido. En su defecto puede aparecer el último recuento global guardado por la app, rotulado como histórico y sin atribuirlo a la conexión actual. Ninguno mide la RAM o la flash total. |

**Hipótesis aportadas por el usuario.** ATS3085S o ATS3085S4, un núcleo a unos 128 MHz, 8 MB de RAM y 128 MB de almacenamiento. Quedan sin confirmar. Las fichas comerciales compartidas no se pudieron consultar desde esta nube. La plataforma por sí sola no determina la variante, la arquitectura, la frecuencia ni las memorias. Para cerrar esos puntos haría falta una referencia explícita del hardware o documentación del fabricante vinculada al modelo y revisión leídos. La operación IDO llamada `getFlashBinInfo` describe la versión de la fuente tipográfica y su compatibilidad, sin capacidad de almacenamiento.

Fuentes primarias de IDO · [estructura y ejemplo del simulador](https://github.com/idoosmart/Flutter_GitBook/blob/7ffcc9520d72bbb3f4c8ed64799c2e42c5da8ebf/zh/doc/IDOProtocolSimulatorExec/IDOV2GetEvt/IDOGetDeviceInfoOnly.md#L58-L135) · [plataformas adicionales](https://github.com/idoosmart/Flutter_GitBook/blob/7ffcc9520d72bbb3f4c8ed64799c2e42c5da8ebf/zh/doc/BaseProtocolEvtExecDoc/IDOV2GetEvt/IDOGetDeviceInfoOnly.html#L5109-L5112) · [versión de PCB](https://github.com/idoosmart/Flutter_GitBook/blob/7ffcc9520d72bbb3f4c8ed64799c2e42c5da8ebf/zh/doc/IDOProtocolSimulatorExec/IDOV2GetEvt/IDOGetVersionInfo.md) · [getFlashBinInfo](https://github.com/idoosmart/Flutter_GitBook/blob/7ffcc9520d72bbb3f4c8ed64799c2e42c5da8ebf/zh/doc/IDOProtocolSimulatorExec/IDOV2GetEvt/IDOGetFlashBinInfo.md).

## Verificación en la nube

El acceso a los artefactos de JitPack devolvió HTTP 403. Se usó una copia aislada de la base con los mismos archivos de aplicación y de pruebas de esta rama, JDK 21 y Android SDK 37.2. Solo en esa copia se desactivó la firma y se compilaron las bibliotecas de JitPack desde sus etiquetas originales de GitHub. Se usaron MPAndroidChart v4.0.1 (`5e97310`), SearchPreference 2.7.3 (`f6ae7c1`), android-emojify 1.9.7 (`88b707a`) y mapsforge 0.30.0 (`54e8654`). La rama mantiene las dependencias y la firma locales de la v9.5. El APK de comprobación sin firma no se debe instalar en el Pixel.

La prueba del diagnóstico usa respuestas sintéticas y objetos GATT simulados. Se comprueban los campos leídos, el rechazo de referencias ambiguas y respuestas ajenas, los plazos, la desconexión y la ausencia de otras operaciones GATT. Se incluyen 5.000 entradas aleatorias de longitud variable y casos deterministas. Las comprobaciones del instalador también simulan ADB. El teléfono y el reloj no se han conectado a esta nube.

Para reproducir las pruebas durante el desarrollo, en un entorno con las dependencias disponibles, se usan estos comandos. Isabel puede omitirlos.

```sh
bash gradlew :app:testMainlineDebugUnitTest --tests '*veryfit.Watch*Test'
python3 -B -m unittest discover -s watch5-lab/tests -p 'test_*.py'
```

**Resultado en la nube** · 82/82 pruebas de Watch 5 superadas, incluidas 13 del diagnóstico, 44 de fotos y 25 de audio. También pasaron 12/12 pruebas Python. El primer arranque de Robolectric encontró el directorio Maven de usuario en modo de solo lectura. La repetición utilizó una caché temporal en el área de trabajo y terminó sin omisiones. La prueba sintética no acredita qué características implementa el reloj físico.
