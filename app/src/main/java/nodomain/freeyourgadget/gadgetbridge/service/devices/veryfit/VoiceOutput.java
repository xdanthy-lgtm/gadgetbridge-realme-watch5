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

    static final class Gate {
        private long since = -1;
        enum Decision { SILENCE, PCM, STOP }
        Decision check(long elapsed, boolean communication, boolean routed) {
            if (!communication || !routed) {
                return since >= 0 || elapsed >= 8000 ? Decision.STOP : Decision.SILENCE;
            }
            if (since < 0) {
                if (elapsed >= 8000) return Decision.STOP;
                since = elapsed;
            }
            return elapsed - since >= 1500 ? Decision.PCM : Decision.SILENCE;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Context context;
    private final AudioManager manager;
    private final BooleanSupplier connected;
    private final Listener listener;
    private VoiceRoute route = VoiceRoute.TRACK_FIRST;
    private final Gate gate = new Gate();
    private final byte[] silence = new byte[VoiceNote.RATE / 25]; // 20 ms, PCM16
    private final long started = SystemClock.elapsedRealtime();
    private final byte[] pcm;
    private final int start;
    private int offset, written, gain;
    private int firstFrame = -1;
    private int lastPlayed, progress;
    private long lastProgress, hfpUp = -1;
    private boolean closed, mode, selected, focused, matched, routed;
    private AudioDeviceInfo target;
    private AudioTrack track;
    private AudioFocusRequest focus;

    VoiceOutput(Context context, BooleanSupplier connected, Listener listener, byte[] pcm, int position, int gain) {
        this.context = context;
        manager = context.getSystemService(AudioManager.class);
        this.connected = connected;
        this.listener = listener;
        this.pcm = pcm;
        start = offset = position >= pcm.length ? 0 : position;
        this.gain = gain;
    }

    private boolean same(AudioDeviceInfo device) {
        return device != null && target != null && device.getId() == target.getId()
                && route.accepts(android.os.Build.VERSION.SDK_INT, device.getType(), target.getAddress(), device.getAddress());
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
            if (closed || target == null) return;
            try {
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                if (device == null || !target.getAddress().equalsIgnoreCase(device.getAddress())) return;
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
                if (same(device)) stop("Salida del reloj retirada");
            }
        }
    };

    private final AudioManager.OnCommunicationDeviceChangedListener communication = device -> {
        if (closed) return;
        WatchExtras.trace("v9 comunicación coincide=" + same(device) + " ms=" + (SystemClock.elapsedRealtime() - started));
        if (same(device)) matched = true;
        else if (matched) stop("Cambió la salida de comunicación");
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
        WatchExtras.trace("v9 intento=" + route + " pcm_ms=" + pcm.length / 96 + " desde_ms=" + start / 96);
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
            java.util.List<AudioDeviceInfo> candidates = media
                    ? java.util.Arrays.asList(manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
                    : manager.getAvailableCommunicationDevices();
            for (AudioDeviceInfo candidate : candidates) {
                if (!candidate.isSink() || !route.accepts(android.os.Build.VERSION.SDK_INT,
                        candidate.getType(), address, candidate.getAddress())) continue;
                if (target != null) { stop("Ruta ambigua"); return; }
                target = candidate;
            }
            if (target == null) { stop("Sin salida coincidente para " + route.label); return; }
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
                if (route == VoiceRoute.DEVICE_FIRST) {
                    requestSco();
                    if (closed) return;
                }
            }
            track = new AudioTrack.Builder().setAudioAttributes(attributes)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setSampleRate(VoiceNote.RATE).build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(Math.max(silence.length * 3, AudioTrack.getMinBufferSize(
                            VoiceNote.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT))).build();
            if (!track.setPreferredDevice(target)) { stop("Preferencia de salida rechazada"); return; }
            track.addOnRoutingChangedListener((android.media.AudioRouting.OnRoutingChangedListener) router -> {
                if (closed || !routed) return;
                try {
                    if (!onlyWatch()) stop("Cambió la ruta de la pista");
                } catch (RuntimeException e) { stop("Ruta desconocida"); }
            }, handler);
            track.play();
            written = track.write(silence, 0, silence.length, AudioTrack.WRITE_NON_BLOCKING);
            if (written < 0) { stop("Fallo de pista"); return; }
            report("Pista activa con silencio");
            if (route == VoiceRoute.TRACK_FIRST) requestSco();
            pump();
        } catch (RuntimeException e) { stop("Error de inicio de audio"); }
    }

    private void report(String event) {
        WatchExtras.trace("v9 " + event + " ms=" + (SystemClock.elapsedRealtime() - started));
        listener.changed(event, firstFrame < 0 ? Stage.CONNECTING : Stage.PLAYING, start);
    }

    void volume(int value) {
        gain = value;
        if (track != null && !closed && firstFrame >= 0 && track.setVolume(gain / 100f) != AudioTrack.SUCCESS)
            stop("Fallo de volumen");
    }

    private void pump() {
        if (closed) return;
        try {
            long elapsed = SystemClock.elapsedRealtime() - started;
            int currentMode = manager.getMode();
            boolean media = route == VoiceRoute.MEDIA;
            boolean ready = currentMode == (media ? AudioManager.MODE_NORMAL : AudioManager.MODE_IN_COMMUNICATION);
            boolean changing = currentMode == AudioManager.MODE_NORMAL && elapsed < 1000 && gate.since < 0;
            if (!connected.getAsBoolean() || (!ready && !changing) || (!media && manager.isMusicActive()) || elapsed > 135000) {
                stop("Comunicación interrumpida");
                return;
            }
            boolean selectedNow = media || same(manager.getCommunicationDevice());
            boolean trackNow = onlyWatch();
            if ((matched && !selectedNow) || (routed && !trackNow)) { stop("Ruta del reloj perdida"); return; }
            matched |= selectedNow;
            routed |= trackNow;
            if (gate.since < 0 && ready && selectedNow && trackNow) report(media ? "Pista exclusiva A2DP" : "SCO y pista coinciden");
            Gate.Decision decision = gate.check(elapsed, ready && selectedNow, trackNow);
            if (decision == Gate.Decision.STOP) { stop("Tiempo agotado en la ruta"); return; }
            int played = track.getPlaybackHeadPosition() * 2;
            if (played != lastPlayed || firstFrame < 0) {
                lastPlayed = played;
                lastProgress = elapsed;
            } else if (elapsed - lastProgress >= 2000) {
                stop("Pista sin avance");
                return;
            }
            if (firstFrame >= 0 && played >= firstFrame) {
                int seconds = (start + played - firstFrame) / (2 * VoiceNote.RATE);
                if (seconds > progress) {
                    progress = seconds;
                    listener.changed("Reproducción", Stage.PLAYING, Math.min(offset, start + played - firstFrame));
                }
            }
            if (offset == pcm.length) {
                if (played >= written) { stop("Fin", true); return; }
            } else if (firstFrame < 0 || written - played < silence.length * 2) {
                boolean audible = decision == Gate.Decision.PCM;
                if (audible && firstFrame < 0) {
                    firstFrame = written;
                    volume(gain);
                    if (closed) return;
                    report("Reproducción");
                }
                int n = audible ? track.write(pcm, offset, Math.min(silence.length, pcm.length - offset),
                        AudioTrack.WRITE_NON_BLOCKING) :
                        track.write(silence, 0, silence.length, AudioTrack.WRITE_NON_BLOCKING);
                if (n < 0) { stop("Error de pista"); return; }
                written += n;
                if (audible) offset += n;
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
        closed = true;
        handler.removeCallbacksAndMessages(null);
        int position = start;
        if (track != null) {
            release(() -> track.setVolume(0));
            release(track::pause);
            if (firstFrame >= 0) {
                try { position += Math.max(0, track.getPlaybackHeadPosition() * 2 - firstFrame); }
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
                + (complete ? offset : Math.min(offset, position)) / 96 + " " + reason + " ms=" + (SystemClock.elapsedRealtime() - started));
        listener.changed(reason, Stage.ENDED, complete ? 0 : Math.min(offset, position));
    }
}
