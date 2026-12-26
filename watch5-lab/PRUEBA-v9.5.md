# Watch 5 · Miniaturas v9.5 (269)

Base v9.4 `8fa7951`. Rama `codex/watch5-v9.5-miniaturas`. Instalación prevista sobre la 267 o 268 del Pixel 9 Pro XL. La validación física está pendiente.

## Isabel · instalación y una comprobación visual

Solo cuando lo pida el usuario. Usa el entorno local habitual de compilación y firma. No repitas revisión, simulaciones ni pruebas unitarias. Con el árbol limpio y el Pixel como único dispositivo ADB autorizado, ejecuta cada línea solo si la anterior tuvo éxito.

```sh
git fetch origin codex/watch5-v9.5-miniaturas
git switch --detach FETCH_HEAD
python watch5-lab/install95.py --install
```

El [instalador](install95.py) prepara mainlineDebug con la clave existente. Comprueba el paquete, la versión, el modelo y la firma del APK instalado antes de usar `adb install -r`. Sin `--install` solo empaqueta. Si falla, comunica el primer impedimento. No desinstales, borres datos, reemplaces claves ni cambies permisos. Si solo se pidió instalar, termina ahí.

Con autorización para validar, avisa y espera a que el usuario esté mirando el reloj.

1. En **Watch 5 · WhatsApp** activa el diagnóstico temporal y pulsa una vez **Probar tres fotos agrupadas**. Solo se usan el paisaje, la estrella y el balón sintéticos. La prueba usa la lista local de Ampliar. No abras conversaciones ni cambies la recepción de fotos.
2. Espera los tres avisos. Comprueba que sus miniaturas sean distintas y que el primero conserve su imagen al llegar el tercero. Si aparecen solo logotipos, falta un aviso o se cruza una imagen, detente y comunícalo. Un logotipo con Ampliar funcional es una recuperación parcial.
3. Con el usuario preparado, elige la estrella y pulsa **Ampliar**. Comprueba que aparezca esa imagen durante 15 s y vuelva la carátula anterior. Si ya estaba activado **Volver a avisar después de ampliar**, comprueba la estrella una vez más desde **Volver a ver**. No cambies esa preferencia. Espera la restauración y recuperación de espacio. No hagas pruebas de sonido ni llamadas.

Devuelve en la incidencia #1 una única línea con versión, `photo pool owned`, número de entradas, `photo reuse` o `photo add`, `present/fresh`, miniaturas visibles de tres, ampliación, restauración y reapertura si procede. Si el registro sigue en 100, interesa también `registry fields`. Sin volcados, identificadores, nombres, imágenes ni contenido privado.

## Evidencia y decisión

En la 267, JPEG y WebP llegaron a decodificarse. El reloj aceptó el archivo de 60 × 60 en formato 133, pero la lista de 100 elementos nunca confirmó los identificadores 32642, 32643 y 32644. Antes se descartaban las fotos agrupadas sin confirmación y se consumían reservas por intento hasta agotar el espacio local de identificadores.

**No está demostrado un máximo físico de 100 iconos.** La [documentación de IDO](https://github.com/idoosmart/Native_GitBook/blob/bef2c8afc8423856c5567ace5b3323534144541c/en/doc/model/IDONoticeMessageStateParamModel.html) contempla envíos por lotes por encima de 100. No especifica la capacidad de este modelo ni confirma paginación en lectura. El [ejemplo Android](https://github.com/idoosmart/IDOAndroidBleSDK-_UPDATE/blob/070cd9e205cadd65e898a71729b6230d63fa7902/Demo/src/main/java/test/com/ido/file/transfer/NotificationIconTransferActivity.java#L622-L645) usa el intervalo 0 a 20000 y advierte a partir de 20000. También es posible un límite de identificador. La versión nueva evita ambas condiciones sin enviar comandos de borrado o cambiar interruptores.

- Al migrar, solo se consideran los IDs reservados por esta aplicación para ese reloj y presentes como listos en la primera lectura completa. Un hash coincidente por sí solo no da permiso. Se excluyen las posiciones antiguas 0 a 13, los logotipos, las aplicaciones configuradas y los registros pendientes o deshabilitados.
- Desde cero la caché crece hasta 64 posiciones propias. Las altas nuevas usan IDs inferiores a 20000. Con 100 entradas totales se actualiza directamente el icono propio más antiguo que sea seguro, sin otra alta. Se protegen los últimos 30 y los del historial activo, incluidas las reaperturas. El orden se guarda por reloj, sin fotos, remitentes ni URI. Una posición desaparecida pierde su autorización.
- Se invalida la asociación anterior antes de escribir. Se exige la respuesta del ID adecuado, el fin de la transferencia y una lectura completa con CRC válido posterior a la confirmación. Si falta la nueva entrada tras las lecturas de comprobación, se permite un único intento con una posición antigua segura. Si no la hay, el logotipo confirmado permite conservar la ampliación local cuando está autorizada. No se vincula el aviso a una miniatura sin confirmar.
- Las claves de los avisos separan adjuntos idénticos de conversaciones diferentes. La ampliación y la reapertura usan identificadores locales independientes del icono. Las imágenes permanecen en memoria con el límite y plazo elegidos. Las acciones locales no ejecutan respuestas de WhatsApp.
- La lista del reloj confirma un ID y su estado. No devuelve los píxeles ni el inventario de avisos que aún conserva el firmware. Falta observar la sustitución y comprobar si el reloj vuelve a consultar el icono de avisos más antiguos que la ventana protegida.

## Pruebas de Liz

Se ejecutaron 69 pruebas del repositorio con JUnit y Robolectric en un módulo aislado, con las clases de fotos y audio, los métodos de gestión de miniaturas de VeryFitSupport y dobles de los servicios externos. Se usaron JDK 21, Android 37.2 y Robolectric API 34. Cuatro comprobaciones adicionales con un reloj simulado cubrieron registro lleno, límite inferior, ausencia de propiedad y lectura obsoleta. Las 11 pruebas Python cubren el diagnóstico HFP y las condiciones de seguridad del instalador. No se conectó un teléfono real.

| Simulación secuencial | Imágenes | Altas nuevas | Registro final |
| --- | ---: | ---: | ---: |
| Registro con 100 entradas y 52 propias | 10000 | 0 | 100 |
| Registro con 12 entradas ajenas | 10000 | 64 | 76 |

La simulación usa 23 conversaciones ficticias y una reapertura por cada cinco imágenes. Verifica las referencias originales y las sustitutas, el desalojo, las reconexiones y la conservación de entradas ajenas. Simula la asociación de imágenes y posiciones. El empaquetado de 60 × 60, el formato 133 y el filtrado de confirmaciones tardías se prueban por separado. Para reproducir las pruebas del repositorio en un entorno configurado se pueden ejecutar los siguientes comandos.

```sh
bash gradlew :app:testMainlineDebugUnitTest --tests '*veryfit.Watch*Test'
python3 -B -m unittest discover -s watch5-lab/tests -p 'test_*.py'
```

La compilación completa en la nube requiere la licencia pendiente de Android SDK Platform 37.2. No se aceptó ninguna licencia, no se creó una clave de firma y no se generó una APK en la nube.

## Audio y llamadas

La [lectura física de Isabel](https://github.com/xdanthy-lgtm/gadgetbridge-realme-watch5/issues/1#issuecomment-8099378739) registró un dispositivo HFP conectado, ninguno activo, ninguno asociado a AudioService, gestión SCO del sistema habilitada, ruta permitida y estado 10. Esto explica por qué puede faltar el puerto en reposo. No permite deducir el destino de una llamada anterior. La política al contestar, el historial de SCO y la última solicitud de WhatsApp no estaban disponibles.

La consulta pasiva de perfiles ahora distingue conexión HFP, canal de audio y selección de la salida del reloj. No fuerza la ruta de otra aplicación, no inicia llamadas ni reproduce sonido. Siguen bloqueados los audios privados. Continúa pendiente demostrar escucha exclusiva en el reloj.
