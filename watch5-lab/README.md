# Watch 5 · v8 experimental

[Audio v8 · Compilación, diagnóstico y pruebas sintéticas para Isabel](PRUEBA-v8.md)

Base de Gadgetbridge 2026.12.0 con el identificador de aplicación de WatchLab. Se mantienen la licencia del proyecto y los avisos originales. Las herramientas IWF conservan su licencia MIT en iwf/LICENSE.

La carpeta tests contiene comprobaciones locales y generadores de tarjetas sintéticas. Los scripts de imágenes requieren Python y Pillow con soporte WebP. cards7.py y face_demo.py regeneran recursos en app/src/main/assets/watch5. Sim7.src es un fragmento de simulación que necesita dobles de Android, no una prueba Gradle autónoma.

[Guía de compilación, prueba y diagnóstico de la v7.1](PRUEBA-v7.1.md)

La ampliación privada permanece bloqueada. En «Watch 5 · WhatsApp», el aviso Paisaje tiene una acción local en el teléfono y permite probar una activación opcional desde el reloj. No uses las respuestas rápidas para ampliar. Una respuesta a una conversación real puede enviar un mensaje. La recuperación de una prueba interrumpida requiere que Gadgetbridge vuelva a conectarse al reloj.

Esta instantánea no contiene el historial Git, claves, SDK ni configuración local. Gradle utiliza metadatos Git para la versión. Revisar .gitmodules antes de configurar las dependencias externas. Dos literales del controlador Withings Steel HR se dejaron vacíos por precaución. Verificar ese controlador por separado antes de usarlo.
