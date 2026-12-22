# Watch 5 · v8.1 experimental

[Respuesta rápida → Ampliar · Guía de prueba para Isabel](PRUEBA-v8.1.md)

[Audio v8 · Compilación, diagnóstico y pruebas sintéticas para Isabel](PRUEBA-v8.md)

Base de Gadgetbridge 2026.12.0 con el identificador de aplicación de WatchLab. Se mantienen la licencia del proyecto y los avisos originales. Las herramientas IWF conservan su licencia MIT en iwf/LICENSE.

La carpeta tests contiene comprobaciones locales y generadores de tarjetas sintéticas. Los scripts de imágenes requieren Python y Pillow con soporte WebP. cards7.py y face_demo.py regeneran recursos en app/src/main/assets/watch5. Sim7.src es un fragmento de simulación que necesita dobles de Android, no una prueba Gradle autónoma.

[Guía de compilación, prueba y diagnóstico de la v7.1](PRUEBA-v7.1.md)

En la v8.1, la ampliación de fotos está desactivada hasta confirmar el ensayo sintético. Elige «Configurar Ampliar y probar con paisaje» en Watch 5 · WhatsApp. Encontrar teléfono conserva su función habitual. Las guías anteriores corresponden a sus respectivas versiones.

Esta instantánea no contiene el historial Git, claves, SDK ni configuración local. Gradle utiliza metadatos Git para la versión. Revisar .gitmodules antes de configurar las dependencias externas. Dos literales del controlador Withings Steel HR se dejaron vacíos por precaución. Verificar ese controlador por separado antes de usarlo.
