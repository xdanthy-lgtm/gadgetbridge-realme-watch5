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

## Corrección local y ensayo físico posterior

El bloqueo anterior quedó resuelto. WatchTrial guarda el conjunto inicial exacto de nombres, la carátula activa, los bytes libres y el nombre de la copia por dispositivo. WatchTrialGuard valida la lista inicial y la igualdad de conjuntos, admitiendo únicamente la adición de la copia calculada. La comprobación del nombre del cargador, acuse, registro, espacio y original activa sigue siendo obligatoria. Para operaciones antiguas sin ambos campos nuevos se conserva el inventario anterior de nueve originales. Se rechazan inventarios desconocidos o cambios ajenos.

Gradle completó el ensamblado en 10 min 18 s. Pasaron 39 pruebas de las cuatro suites, sin errores ni omisiones. Las tres nuevas cubren siete carátulas no consecutivas con reconexión simulada y limpieza, cambio de inventario antes de transmitir y protección de nombres ocupados o ajenos. Se verificó firma y se actualizó sobre la v8.2 con el mismo código 262. BLE reconectado.

El grupo sintético produjo tres confirmaciones de miniatura y tres acuses de aviso. El panel indicó 3 de 30 en RAM, plazo de 24 h. El usuario confirmó haber visto las tres imágenes una vez. Las tres selecciones fueron aceptadas en la posición 1 con bound=true. El registro no etiqueta el ordinal de la foto, por lo que no se certifica el orden solicitado.

| Selección cronológica | Bytes de la copia | Segundos hasta RECOVER | Bytes libres al terminar |
| --- | ---: | ---: | ---: |
| Primera | 22 770 | 15,068 | 10 189 190 |
| Segunda | 35 147 | 15,069 | 10 189 190 |
| Tercera | 14 171 | 15,071 | 10 189 190 |

Las tres veces el inventario pasó de siete a ocho y volvió a siete con la original activa, copia ausente y espacio idéntico al inicial. El panel habilitó la confirmación tras el paisaje. La activación privada queda a decisión del usuario.

### Pendiente para Liz

El usuario solo pudo ver cada imagen una vez. Hasta el cierre del registro se recibieron tres selecciones, sin cuarta selección confirmada. Distinguir entre memoria del proceso y accesibilidad del aviso en el firmware. Instrumentar sin contenido la entrada BLE antes de la deduplicación, la retirada del aviso y el tamaño del historial. Si el reloj consume el aviso, estudiar una acción local para volver a publicar una miniatura ya vinculada sin enviar mensajes. Siguen pendientes las pruebas físicas de reconexión con historial, vencimiento y vaciado. No se vació la memoria ni se cambió el plazo.
