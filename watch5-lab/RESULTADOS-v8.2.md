# Watch 5 · Resultados v8.2 en Pixel y bloqueo por inventario

## Confirmación importante para Liz

El usuario confirmó que en v8.1, tras activar explícitamente la opción de fotos, pudo ampliar una fotografía real recibida por WhatsApp desde el reloj. Esa confirmación es posterior al informe sintético de v8.1. No se solicitó ni se adjuntó el contenido. No acredita todavía el historial, grupos ni aperturas repetidas. La actualización v8.2 introduce otra clave de activación, watch5_expand_photos_82, desactivada por defecto. No se activó en este ensayo.

## Compilación y actualización

- Base cac5cbb, commit probado f351432b42784b81f32d9c386822685642d45ce4, sin parches locales.
- Gradle BUILD SUCCESSFUL en 15 min 28 s. Ensamblado completo mainline debug y 36 pruebas aprobadas sin errores ni omisiones. WatchExpandTest 7, WatchLandscapeTest 15, WatchPhotoHistoryTest 5, WatchVoiceTest 9. No se reprodujo el bloqueo de JitPack en el equipo local con caché.
- Firma comparada con el APK instalado y coincidente. Actualización en el sitio de 261 a 262. Pixel 9 Pro XL, paquete nodomain.freeyourgadget.gadgetbridge.watchlab, versión 2026.12.0-watch5-v8.2 confirmada por ADB. Reconexión BLE aceptada. Sin desinstalar ni cambiar permisos, firmware o emparejamiento.
- Registro técnico de la conexión inicial: expand sync slot=1, configured=0 limit=10 framed=true y canned frame crc=true length=1. El menú no se confirmó visualmente en esta versión.

## Bloqueo reproducible antes de transferir

Dos consultas al gestor devolvieron siete de veinte carátulas. Activa cw2.iwf. Presentes cw1, cw2, cw4, cw5, cw6, cw7 y cw9. Espacio libre 10 189 190 bytes, ocupado 5 180 221, total 15 369 411. El usuario confirmó que retiró carátulas voluntariamente. No se restauraron ni eliminaron recursos.

WatchTrial.handle rechaza n menor que 9. WatchTrialGuard.expected exige las nueve originales consecutivas y canRemove presupone diez entradas. WatchTrial.COPY presupone static_10.iwf mientras VeryFitWatchfaces.nextFile parte del recuento más uno. Con este inventario se rechazaría la operación incluso con espacio libre. Se detuvo la prueba antes del envío. No hubo transferencia fallida ni borrado.

## Corrección recomendada

Guardar por dispositivo el conjunto inicial exacto, la activa, el espacio y el nombre de una única copia nueva no ocupada, calculado con la misma lógica que el cargador. Validar que el inventario posterior contiene exactamente el conjunto previo más la copia. Conservar las comprobaciones de acuse, registro de propiedad, espacio y activa original antes de retirar nada. Ante cambios ajenos, detenerse sin borrar. Verificar al final conjunto, activa y espacio iniciales. No basta con rebajar el mínimo de nueve a siete. Añadir casos de siete originales con huecos, nueve originales, nombre ocupado, cambio externo y reconexión con operación pendiente.

Queda pendiente la prueba física 2 → 1 → 3 → 2, contador, duración, restauración, espacio tras retirada, selección repetida tras reconectar, caducidad y vaciado. No se usaron datos privados para la prueba.
