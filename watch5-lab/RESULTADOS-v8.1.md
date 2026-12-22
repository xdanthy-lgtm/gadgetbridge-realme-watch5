# Watch 5 · Resultados parciales v8.1

Base probada en el equipo Android, commit 97e66011bb2bfe4c96f817f635a31959d0eeb765 más la corrección incluida junto con este informe.

## Compilación e instalación

El árbol original falló en VeryFitSupport.java, línea 103, con «no suitable constructor found for WatchExpand(VeryFitSupport)». Se pasó la instancia de WatchTrial ya existente al constructor WatchExpand(this, trial). Sin otros cambios de implementación.

El ensamblado completo :app:assembleMainlineDebug y :app:testMainlineDebugUnitTest con los tres filtros terminó con BUILD SUCCESSFUL. WatchExpandTest 6/6, WatchLandscapeTest 15/15 y WatchVoiceTest 9/9. Cero errores, fallos u omisiones. Los ensayos de voz fueron unitarios.

Pixel 9 Pro XL. Firma del APK instalado verificada contra el nuevo con apksigner. Paquete nodomain.freeyourgadget.gadgetbridge.watchlab verificado con aapt. Actualización en el sitio de código 259 a 261. ADB confirmó 2026.12.0-watch5-v8.1. Sin desinstalar, borrar datos ni cambiar permisos, firmware o emparejamiento.

## Estado físico anterior al ensayo

- Reconexión BLE tras actualizar confirmada mediante Bind accepted.
- Inventario leído en el gestor de aplicaciones. 9 de 20 posiciones ocupadas, cw2.iwf activa, 9 767 302 bytes libres.
- Al conectar, configured=0 limit=10 framed=true. El cero corresponde al teléfono. No acredita que el reloj tenga la lista vacía.
- Pausa antes de reemplazar la lista global. Se requiere confirmar que no existen respuestas guardadas exclusivamente en el reloj y que el usuario está mirando.

Pendientes de verificación física con Paisaje 8.1 la aparición y posición de Ampliar, miniatura, selección vinculada, duración de 15 segundos, restauración, ausencia de la copia, recuperación de espacio, repetición tras reconectar y confirmación visual. No se ha generado el aviso ni habilitado la ampliación privada.
