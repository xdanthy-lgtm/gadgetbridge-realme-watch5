# Watch 5 · v9.1 experimental

[Simulación de audio y límites antes de la prueba física](SIMULACION-v9.1.md)

[Audio · Prueba para Isabel](PRUEBA-v9.md) · [Investigación y resultados de la nube](AUDIO-v9.md) · [Resultados físicos de fotos v8.3](RESULTADOS-v8.3.md)

[Volver a ver · Diagnóstico y prueba v8.3 para Isabel](PRUEBA-v8.3.md)

[Resultados físicos e inventario de siete carátulas en v8.2](RESULTADOS-v8.2.md)

[Historial de fotos y selección repetida · Prueba v8.2 para Isabel](PRUEBA-v8.2.md)

[Resultados físicos del paisaje en v8.1](RESULTADOS-v8.1.md)

[Respuesta rápida → Ampliar · Guía de prueba para Isabel](PRUEBA-v8.1.md)

[Audio v8 · Compilación, diagnóstico y pruebas sintéticas para Isabel](PRUEBA-v8.md)

Base de Gadgetbridge 2026.12.0 con el identificador de aplicación de WatchLab. Se mantienen la licencia del proyecto y los avisos originales. Las herramientas IWF conservan su licencia MIT en iwf/LICENSE.

La carpeta tests contiene comprobaciones locales y generadores de tarjetas sintéticas. Los scripts de imágenes requieren Python y Pillow con soporte WebP. cards7.py y face_demo.py regeneran recursos en app/src/main/assets/watch5. Sim7.src es un fragmento de simulación que necesita dobles de Android, no una prueba Gradle autónoma.

[Guía de compilación, prueba y diagnóstico de la v7.1](PRUEBA-v7.1.md)

En la v8.2, la ampliación de fotos reales requiere una nueva confirmación. Para el ensayo sintético elige «Probar tres fotos agrupadas» en Watch 5 · WhatsApp. Encontrar teléfono conserva su función habitual. Las guías anteriores corresponden a sus respectivas versiones.

Esta instantánea no contiene el historial Git, claves, SDK ni configuración local. Gradle utiliza metadatos Git para la versión. Revisar .gitmodules antes de configurar las dependencias externas. Dos literales del controlador Withings Steel HR se dejaron vacíos por precaución. Verificar ese controlador por separado antes de usarlo.
