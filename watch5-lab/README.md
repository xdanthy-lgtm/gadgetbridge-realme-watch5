# Watch 5 · v7 experimental

Base de Gadgetbridge 2026.12.0 con el identificador de aplicación de WatchLab. Se mantienen la licencia del proyecto y los avisos originales. Las herramientas IWF conservan su licencia MIT en iwf/LICENSE.

La carpeta tests contiene comprobaciones locales y generadores de tarjetas sintéticas. Los scripts de imágenes requieren Python y Pillow con soporte WebP. cards7.py y face_demo.py regeneran recursos en app/src/main/assets/watch5. Sim7.src es un fragmento de simulación que necesita dobles de Android, no una prueba Gradle autónoma.

La ampliación privada permanece bloqueada. La restauración depende de la reconexión. La acción local se ensaya únicamente en el aviso sintético Paisaje. Responder sobre una conversación real puede enviar un mensaje.

Esta instantánea no contiene el historial Git, claves, SDK ni configuración local. Gradle utiliza metadatos Git para la versión. Revisar .gitmodules antes de configurar las dependencias externas. Dos literales del controlador Withings Steel HR se dejaron vacíos por precaución. Verificar ese controlador por separado antes de usarlo.
