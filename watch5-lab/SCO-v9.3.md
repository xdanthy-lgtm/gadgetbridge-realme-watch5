# Audio v9.3 · 267 · Activación silenciosa

[Resultado físico de 266](https://github.com/xdanthy-lgtm/gadgetbridge-realme-watch5/issues/1#issuecomment-7956839699). El Pixel confirmó HFP conectado al reloj, un solo dispositivo HFP y cero salidas SCO seleccionables. No llegó a solicitar SCO. Este fallo precede a la negociación de audio y no demuestra el motivo de los cortes anteriores.

**Hipótesis**. La política de audio del Pixel podría requerir una pista de comunicación activa o que el usuario elija el dispositivo conectado. La v9.3 mantiene una pista auxiliar de ceros a volumen cero durante la espera de la prueba silenciosa si falta la salida. La pista auxiliar no recibe material de la cola. El botón Bluetooth abre los ajustes del sistema únicamente durante esa espera. Si Android no expone el puerto exacto, termina sin solicitar SCO. La aplicación no fuerza perfiles ni usa el nombre para identificar el reloj. El perfil y los UUID se leen de la caché sin descubrimiento activo.

**Ensayo único**. Solo con autorización y el usuario preparado, pulsa Comprobar ruta con silencio · 5 s en SCO pista primero. Si sigue indicando Esperando SCO tras unos segundos, abre Bluetooth durante la espera. Dentro de los 25 segundos, elige el reloj únicamente si Android permite seleccionarlo como salida ya vinculada. Si solo ofrece desvincular, desconectar, emparejar o cambiar interruptores, vuelve sin tocar nada. No pulses Play ni repitas el ensayo. Vuelve a la app y espera el resultado final.

**Lectura**. Auxiliar indica si fue necesaria la pista de ceros. Avance indica si su contador avanzó. Puerto_ms indica cuándo apareció una salida identificada. HFP12_ms indica la recepción del evento de audio conectado. Un valor de −1 indica que el evento no se observó. Ruta indica que la pista principal llegó a coincidir. Consumido_ms debe llegar a 5000 con Fin. Ningún resultado de silencio demuestra audibilidad. El audio privado sigue bloqueado.

Las pruebas aisladas simulan la aparición del puerto a los 6,2 s, la presencia de otro dispositivo durante la espera, el vencimiento sin salida y la pérdida de BLE. Faltan el ensamblado completo y el ensayo físico de 267.
