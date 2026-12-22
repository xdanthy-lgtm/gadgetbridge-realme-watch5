// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.function.BooleanSupplier;

/** One finite communication session. All callbacks and writes run on the main looper. */
final class VoiceOutput {
    enum Stage { CONNECTING, PLAYING, ENDED }
    interface Listener { void changed(String event, Stage stage, int position); }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Context context;
    private final AudioManager manager;
    private final BooleanSupplier connected;
    private final Listener listener;
    private VoiceRoute route = VoiceRoute.TRACK_FIRST;
    private final VoiceStream stream;
    private final long started = SystemClock.elapsedRealtime();
    private final int duration;
    private int gain, progress;
    private long hfpUp = -1;
    private boolean completed;
    boolean completed() { return completed; }
    private boolean closed, mode, selected, focused, matched, routed;
    private AudioDeviceInfo target;
    private String watchAddress;
    private long trackStart;
    private static final long DISCOVERY_MS = 4000;
    private static final long SELECT_MS = 25000;
    private AudioTrack track, primer;
    private boolean silentProbe, primed, primerMoved;
    private long foundAt = -1;

    static VoiceOutput silentProbe(Context context, BooleanSupplier connected, Listener listener) {
        VoiceOutput probe = new VoiceOutput(context, connected, listener, new byte[5 * VoiceNote.RATE * 2], 0, 0);
        probe.silentProbe = true;
        return probe;
    }

    boolean awaitingSelection() { return primer != null && target == null && !closed; }

    private AudioFocusRequest focus;

    VoiceOutput(Context context, BooleanSupplier connected, Listener listener, byte[] pcm, int position, int gain) {
        this.context = context;
        manager = context.getSystemService(AudioManager.class);
        this.connected = connected;
        this.listener = listener;
        stream = new VoiceStream(pcm, position);
        duration = pcm.length / VoiceStream.BYTES_PER_MS;
        this.gain = gain;
    }

    private boolean same(AudioDeviceInfo device) {
        return device != null && target != null && device.getId() == target.getId()
                && VoiceDevices.matches(route, watchAddress, device, VoiceDevices.needsLookup(device)
                        ? manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) : null);
    }

    private boolean onlyWatch() {
        if (android.os.Build.VERSION.SDK_INT >= 36) {
            java.util.List<AudioDeviceInfo> routes = track.getRoutedDevices();
            return routes.size() == 1 && same(routes.get(0));
        }
        return same(track.getRoutedDevice());
    }

    private final BroadcastReceiver bluetooth = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (closed || watchAddress == null) return;
            try {
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                if (device == null || !watchAddress.equalsIgnoreCase(device.getAddress())) return;
                int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                if (route == VoiceRoute.MEDIA && BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(intent.getAction())
                        && state != BluetoothProfile.STATE_CONNECTED) {
                    stop("Cierre de A2DP");
                    return;
                }
                if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(intent.getAction()) ||
                        (BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(intent.getAction())
                                && state == BluetoothProfile.STATE_DISCONNECTED)) {
                    stop("Desconexión Bluetooth");
                } else if (route != VoiceRoute.MEDIA && BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED.equals(intent.getAction())) {
                    long elapsed = SystemClock.elapsedRealtime() - started;
                    if (state == BluetoothHeadset.STATE_AUDIO_CONNECTED && hfpUp < 0) hfpUp = elapsed;
                    WatchExtras.trace("v9 HFP=" + state + " ms=" + elapsed +
                            (hfpUp < 0 ? "" : " conectado_ms=" + (elapsed - hfpUp)));
                    if (state == BluetoothHeadset.STATE_AUDIO_DISCONNECTED) stop("Cierre de audio HFP");
                }
            } catch (RuntimeException e) { stop("Estado Bluetooth desconocido"); }
        }
    };

    private final AudioDeviceCallback devices = new AudioDeviceCallback() {
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
            for (AudioDeviceInfo device : removed) {
                if (target != null && device.getId() == target.getId()) stop("Salida del reloj retirada");
            }
        }
    };

    private final AudioManager.OnCommunicationDeviceChangedListener communication = device -> {
        if (closed || target == null) return;
        try {
            boolean exact = same(device);
            WatchExtras.trace("v9 comunicación coincide=" + exact + " ms=" + (SystemClock.elapsedRealtime() - started));
            if (exact) matched = true;
            else if (matched) stop("Cambió la salida de comunicación");
        } catch (RuntimeException e) { stop("Ruta de comunicación desconocida"); }
    };

    void play(String address) { play(address, VoiceRoute.TRACK_FIRST); }

    private void requestSco() {
        selected = manager.setCommunicationDevice(target);
        if (!selected) stop("Android rechazó SCO");
        else report("SCO solicitado");
    }

    void play(String address, VoiceRoute requested) {
        route = requested;
        boolean media = route == VoiceRoute.MEDIA;
        WatchExtras.trace("v9 intento=" + route + " pcm_ms=" + duration + " desde_ms=" + stream.position() / VoiceStream.BYTES_PER_MS);
        try {
            if (closed) return;
            if (!connected.getAsBoolean() || manager.getMode() != AudioManager.MODE_NORMAL ||
                    manager.isMusicActive() || Sound.owns || Sound.mp != null || Sound.selection != null) {
                stop("Audio ocupado o reloj desconectado");
                return;
            }
            if (!BluetoothAdapter.checkBluetoothAddress(address) || "00:00:00:00:00:00".equals(address)
                    || "02:00:00:00:00:00".equals(address) || "FF:FF:FF:FF:FF:FF".equals(address)) {
                stop("Sin dirección de llamadas válida");
                return;
            }
            if (media && android.os.Build.VERSION.SDK_INT < 36) {
                stop("A2DP requiere verificar todas las salidas en Android 16 o superior");
                return;
            }
            watchAddress = address;
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(media ? AudioAttributes.USAGE_MEDIA : AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attributes)
                    .setOnAudioFocusChangeListener(change -> {
                        if (change < 0) stop("Pérdida de foco");
                    }, handler).build();
            focused = manager.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if (!focused) { stop("Android rechazó el foco"); return; }
            IntentFilter events = new IntentFilter(BluetoothDevice.ACTION_ACL_DISCONNECTED);
            events.addAction(media ? BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED : BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED);
            events.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
            context.registerReceiver(bluetooth, events, Context.RECEIVER_EXPORTED);
            manager.registerAudioDeviceCallback(devices, handler);
            if (!media) {
                manager.addOnCommunicationDeviceChangedListener(handler::post, communication);
                manager.setMode(AudioManager.MODE_IN_COMMUNICATION);
                mode = true;
            }
            discover(attributes, true);
        } catch (RuntimeException e) { stop("Error de preparación de audio"); }
    }

    // Some devices expose no active HFP output until a communication stream exists.
    // This separate static track cannot accept note bytes. It contains only zeroes.
    private void prime(AudioAttributes attributes) {
        byte[] zeros = new byte[32000];
        primer = new AudioTrack.Builder().setAudioAttributes(attributes)
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setSampleRate(16000).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(zeros.length).build();
        if (primer.write(zeros, 0, zeros.length) != zeros.length
                || primer.setVolume(0f) != AudioTrack.SUCCESS
                || primer.setLoopPoints(0, 16000, 26) != AudioTrack.SUCCESS) {
            stop("No se pudo preparar el silencio");
            return;
        }
        primer.play();
        primed = true;
        report("Esperando SCO. Si sigue sin aparecer, abre Bluetooth y selecciona el reloj ya vinculado.");
    }

    private void releasePrimer() {
        AudioTrack silent = primer;
        primer = null;
        if (silent != null) {
            release(silent::pause);
            release(silent::release);
        }
    }

    // Only a silent probe may keep a muted selector open. A regular Play never does.
    private void discover(AudioAttributes attributes, boolean initial) {
        if (closed || target != null) return;
        try {
            boolean media = route == VoiceRoute.MEDIA;
            long elapsed = SystemClock.elapsedRealtime() - started;
            int currentMode = manager.getMode();
            if (!connected.getAsBoolean() || manager.isMusicActive()
                    || (currentMode != AudioManager.MODE_NORMAL && (media || currentMode != AudioManager.MODE_IN_COMMUNICATION))) {
                stop("Reloj desconectado o audio ocupado");
                return;
            }
            AudioDeviceInfo[] outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            var candidates = media ? java.util.Arrays.asList(outputs) : manager.getAvailableCommunicationDevices();
            var scan = VoiceDevices.scan(route, watchAddress, candidates, outputs);
            boolean assist = silentProbe && !media;
            long limit = assist ? SELECT_MS : DISCOVERY_MS;
            if (primer != null) primerMoved |= primer.getPlaybackHeadPosition() > 0;
            if (initial || scan.device() != null || elapsed >= limit)
                WatchExtras.trace("v9 inventario ms=" + elapsed + " " + scan.status());
            if (scan.device() == null || elapsed > limit + 200) {
                if (media || scan.ambiguous() || elapsed >= limit) {
                    stop(scan.device() == null ? scan.status() : "Tiempo de selección agotado");
                    return;
                }
                if (initial && assist) {
                    prime(attributes);
                    if (closed) return;
                } else if (initial) report("Esperando salida de comunicación");
                handler.postDelayed(() -> discover(attributes, false), 200);
                return;
            }
            target = scan.device();
            foundAt = elapsed;
            trackStart = SystemClock.elapsedRealtime();
            if (route == VoiceRoute.DEVICE_FIRST) {
                requestSco();
                if (closed) return;
            }
            track = new AudioTrack.Builder().setAudioAttributes(attributes)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setSampleRate(VoiceNote.RATE).build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(Math.max(VoiceStream.BLOCK * 3, AudioTrack.getMinBufferSize(
                            VoiceNote.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT))).build();
            if (!track.setPreferredDevice(target)) { stop("Preferencia de salida rechazada"); return; }
            track.addOnRoutingChangedListener((android.media.AudioRouting.OnRoutingChangedListener) router -> {
                if (closed || !routed) return;
                try {
                    if (!onlyWatch()) stop("Cambió la ruta de la pista");
                } catch (RuntimeException e) { stop("Ruta desconocida"); }
            }, handler);
            if (track.setVolume(gain / 100f) != AudioTrack.SUCCESS) { stop("Fallo de volumen"); return; }
            track.play();
            if (stream.tick(0, false, 0, this::write) == VoiceStream.Result.INVALID) { stop("Fallo de pista"); return; }
            report("Pista activa con silencio");
            if (route == VoiceRoute.TRACK_FIRST) requestSco();
            releasePrimer();
            pump();
        } catch (RuntimeException e) { stop("Error de inicio de audio"); }
    }

    private void report(String event) {
        WatchExtras.trace("v9 " + event + " ms=" + (SystemClock.elapsedRealtime() - started));
        listener.changed(event, stream.started() ? Stage.PLAYING : Stage.CONNECTING, stream.position());
    }

    void volume(int value) {
        if (silentProbe) return;
        gain = value;
        if (track != null && !closed && track.setVolume(gain / 100f) != AudioTrack.SUCCESS)
            stop("Fallo de volumen");
    }

    private int write(byte[] data, int offset, int length) {
        if (closed || !connected.getAsBoolean()) return -1;
        return track.write(data, offset, length, AudioTrack.WRITE_NON_BLOCKING);
    }

    private void pump() {
        if (closed) return;
        try {
            long elapsed = SystemClock.elapsedRealtime() - trackStart;
            int currentMode = manager.getMode();
            boolean media = route == VoiceRoute.MEDIA;
            boolean ready = currentMode == (media ? AudioManager.MODE_NORMAL : AudioManager.MODE_IN_COMMUNICATION);
            boolean changing = currentMode == AudioManager.MODE_NORMAL && elapsed < 1000 && !stream.matched();
            if (!connected.getAsBoolean() || (!ready && !changing) || (!media && manager.isMusicActive()) || elapsed > 135000) {
                stop("Comunicación interrumpida");
                return;
            }
            boolean selectedNow = media || same(manager.getCommunicationDevice());
            boolean trackNow = onlyWatch();
            if ((matched && !selectedNow) || (routed && !trackNow)) { stop("Ruta del reloj perdida"); return; }
            matched |= selectedNow;
            routed |= trackNow;
            if (!stream.matched() && ready && selectedNow && trackNow) report(media ? "Pista exclusiva A2DP" : "SCO y pista coinciden");
            VoiceStream.Result result = stream.tick(elapsed, ready && selectedNow && trackNow,
                    track.getPlaybackHeadPosition() * 2, (data, offset, size) -> {
                        if (ready && selectedNow && trackNow) {
                            // Recheck after the system calls above, before queuing any new samples.
                            if (!onlyWatch() || (!media && !same(manager.getCommunicationDevice()))) return -1;
                        }
                        return write(data, offset, size);
                    });
            switch (result) {
                case LOST -> { stop("Ruta perdida o agotada"); return; }
                case STALLED -> { stop("Pista sin avance"); return; }
                case INVALID -> { stop("Error de pista o ruta"); return; }
                case FINISHED -> { stop("Fin", true); return; }
                case START -> report("Reproducción");
                default -> { }
            }
            int seconds = stream.position() / (2 * VoiceStream.RATE);
            if (stream.started() && seconds > progress) {
                progress = seconds;
                listener.changed("Reproducción", Stage.PLAYING, stream.position());
            }
            handler.postDelayed(this::pump, 10);
        } catch (RuntimeException e) { stop("Fallo de ruta"); }
    }

    void stop(String reason) { stop(reason, false); }

    private static void release(Runnable action) {
        try { action.run(); } catch (RuntimeException ignored) {}
    }

    private void stop(String reason, boolean complete) {
        if (closed) return;
        completed = complete;
        closed = true;
        handler.removeCallbacksAndMessages(null);
        releasePrimer();

        if (track != null) {
            release(() -> track.setVolume(0));
            release(track::pause);
            if (stream.started()) {
                try { stream.observe(track.getPlaybackHeadPosition() * 2); }
                catch (RuntimeException ignored) {}
            }
            release(track::flush);
            release(track::release);
        }
        release(() -> context.unregisterReceiver(bluetooth));
        if (mode) release(() -> manager.removeOnCommunicationDeviceChangedListener(communication));
        release(() -> manager.unregisterAudioDeviceCallback(devices));
        if (selected) release(manager::clearCommunicationDevice);
        if (mode) release(() -> manager.setMode(AudioManager.MODE_NORMAL));
        if (focused) release(() -> manager.abandonAudioFocusRequest(focus));
        WatchExtras.trace("v9 ruta=" + route + " completado=" + complete + " consumido_ms="
                + stream.position() / VoiceStream.BYTES_PER_MS + " " + reason + " ms=" + (SystemClock.elapsedRealtime() - started));
        String details = silentProbe ? " · auxiliar=" + primed + " avance=" + primerMoved
                + " puerto_ms=" + foundAt + " HFP12_ms=" + hfpUp + " ruta=" + routed
                + " consumido_ms=" + stream.position() / VoiceStream.BYTES_PER_MS : "";
        listener.changed(reason + details, Stage.ENDED, complete ? 0 : stream.position());
    }
}
