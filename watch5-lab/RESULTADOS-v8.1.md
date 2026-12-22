# Watch 5 · Resultados de integración v8.1

Base probada en el equipo Android, commit 97e66011bb2bfe4c96f817f635a31959d0eeb765 más la corrección incluida junto con este informe.

## Compilación e instalación

El árbol original falló en VeryFitSupport.java, línea 103, con «no suitable constructor found for WatchExpand(VeryFitSupport)». Se pasó la instancia de WatchTrial ya existente al constructor WatchExpand(this, trial). Sin otros cambios de implementación.

El ensamblado completo :app:assembleMainlineDebug y :app:testMainlineDebugUnitTest con los tres filtros terminó con BUILD SUCCESSFUL. WatchExpandTest 6/6, WatchLandscapeTest 15/15 y WatchVoiceTest 9/9. Cero errores, fallos u omisiones. Los ensayos de voz fueron unitarios.

Pixel 9 Pro XL. Firma del APK instalado verificada contra el nuevo con apksigner. Paquete nodomain.freeyourgadget.gadgetbridge.watchlab verificado con aapt. Actualización en el sitio de código 259 a 261. ADB confirmó 2026.12.0-watch5-v8.1. Sin desinstalar, borrar datos ni cambiar permisos, firmware o emparejamiento.

## Estado físico anterior al ensayo

- Reconexión BLE tras actualizar confirmada mediante Bind accepted.
- Inventario leído en el gestor de aplicaciones. 9 de 20 posiciones ocupadas, cw2.iwf activa, 9 767 302 bytes libres.
- Al conectar, configured=0 limit=10 framed=true. El cero corresponde al teléfono. No acredita que el reloj tenga la lista vacía.

## Prueba física con Paisaje 8.1

El usuario autorizó configurar la lista global. «Ampliar» apareció en la posición 1 y el reloj devolvió expand pick slot=1 bound=true. La primera selección se consumió sin ampliar. Se observó invalid card or no space antes de terminar la actualización del inventario, aun con espacio suficiente. VeryFitSupport notificaba a WatchTrial antes de reconstruir la tabla de esferas. Se invirtió el orden para publicar después de handleWatchfaces. Se conservaron todas las validaciones de propiedad y espacio.

Tras la corrección se repitió el ensamblado completo en 8 min 57 s con las 30 pruebas aprobadas. Firma verificada y actualización en el sitio con el mismo código 261. Tras reconectar se observó sincronización de la posición 1 y se preparó un aviso sintético nuevo. No se probó una selección caducada ni se forzó una desconexión en plena escritura.

- Miniatura confirmada por protocolo. Selección física en la posición 1, bound=true. Acuse de subida de 14 171 bytes.
- Original cw2.iwf activa, 9 esferas, 9 767 302 bytes libres. Durante la prueba static_10.iwf activa, 10 esferas, 9 753 131 bytes libres.
- Desde showing 15s hasta la lectura RECOVER transcurrieron 15,080 s. La duración visual exacta no se cronometró. El usuario confirmó «Sí, sí funciona, ya vi la imagen».
- El reloj confirmó cw2.iwf activa antes de retirar la copia. Resultado final verified original restored and copy absent, 9 esferas, 9 767 302 bytes libres. Sin recuperación pendiente.

## Límites para la siguiente iteración

Solo se ensayó el paisaje sintético. La ampliación de fotografías privadas sigue deshabilitada. ExpandSlots retiene hasta seis avisos durante 120 segundos por entrada en memoria. La selección consume la entrada incluso si posteriormente falla la carga. WatchMedia ignora resúmenes y toma únicamente el último mensaje de MessagingStyle. Tres fotos agrupadas no garantizan tres selecciones. Probar con datos sintéticos agrupados, selección fuera de orden y caducidad configurable. No vincular nunca una imagen distinta al aviso elegido.

El espacio de esferas fue suficiente. No se usó la biblioteca de música ni se ha comprobado si permite cargar y reproducir notas de voz locales.
