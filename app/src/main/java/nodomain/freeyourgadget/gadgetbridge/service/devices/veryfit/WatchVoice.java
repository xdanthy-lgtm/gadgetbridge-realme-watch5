// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.app.Notification;
import android.content.Context;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants.*;

/** One Watch 5 connection, explicit user activation, no disk cache, no reply intents. */
public final class WatchVoice {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 15,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(8));
    private static volatile WatchVoice current;
    private final VeryFitSupport host;
    private final Context context;
    private final VoiceQueue queue = new VoiceQueue();
    private final LinkedHashMap<Integer, VoiceNote.Attachment> pending = new LinkedHashMap<>();
    // Production input stays locked until an exclusive route has been demonstrated on hardware.
    static final boolean PRIVATE_AUDIO = false;
    private VoiceRoute route = VoiceRoute.TRACK_FIRST;
    private volatile boolean receive;
    private volatile boolean alive = true;
    private volatile int epoch;
    private int gain = 35;
    private String verifiedAddress;
    private long demoId;
    private VoiceOutput output;
    private AtomicBoolean decoding;
    private boolean playing;

    private WatchVoice(VeryFitSupport support) {
        host = support;
        context = support.getContext().getApplicationContext();
        queue.limit(WatchExtras.prefs(context).getInt("voiceLimit", 5));
    }

    private static long now() { return SystemClock.elapsedRealtime(); }
    private boolean connected() { return alive && current == this && host.getDevice().isInitialized(); }

    static void attach(VeryFitSupport host) {
        if (Build.VERSION.SDK_INT < 33) return;
        main.post(() -> {
            if (!host.getDevice().isInitialized()) return;
            if (current != null) current.reset();
            current = new WatchVoice(host);
            WatchExtras.audioStatus("Audio v9 desactivado");
        });
    }

    static void detach(VeryFitSupport host) {
        WatchVoice v = current;
        if (v == null || v.host != host) return;
        v.alive = false;
        main.postAtFrontOfQueue(() -> {
            if (current == v) {
                v.reset();
                current = null;
                WatchExtras.audioStatus("Reloj desconectado · audio borrado");
            }
        });
    }

    static void interrupt(VeryFitSupport host) {
        WatchVoice v = current;
        if (v != null && v.host == host) v.interruptAudio();
    }

    /** Only inspect classification. Never access a caller, action or reply intent. */
    public static void yieldForCall(String pkg, Notification notice) {
        WatchVoice v = current;
        if (v == null || Build.VERSION.SDK_INT < 33 || !"com.whatsapp".equals(pkg)) return;
        if (Notification.CATEGORY_CALL.equals(notice.category)
                || (notice.extras != null && Notification.CallStyle.class.getName().equals(
                        notice.extras.getString(Notification.EXTRA_TEMPLATE)))) {
            v.interruptAudio();
        }
    }

    private void interruptAudio() {
        if (Looper.myLooper() != main.getLooper()) {
            main.postAtFrontOfQueue(this::interruptAudio);
            return;
        }
        if (current != this || !alive) return;
        if (verifiedAddress == null && output == null && decoding == null && !queue.ownsDisplay()) return;
        verifiedAddress = null;
        leave("Interrupción de comunicación · repite el silencio antes de reproducir");
    }

    /** Called by the notification listener after its filters. Do not open anything until
     * DeviceService has applied the user's privacy rules and forwarded the same id and key. */
    public static void capture(String pkg, Notification n, int id, String key) {
        WatchVoice v = current;
        if (!PRIVATE_AUDIO || v == null || !v.receive || !"com.whatsapp".equals(pkg)) return;
        try {
            VoiceNote.Attachment a = VoiceNote.extract(key, n);
            if (a == null) return;
            synchronized (v.pending) {
                if (!v.receive) return;
                v.pending.put(id, a);
                if (v.pending.size() > 12) v.pending.remove(v.pending.keySet().iterator().next());
            }
            main.postDelayed(() -> { synchronized (v.pending) { v.pending.remove(id, a); } }, 10000);
        } catch (RuntimeException ignored) {
            WatchExtras.trace("v9 adjunto inválido");
        }
    }

    static void forwarded(VeryFitSupport host, int id, String key, String sender, String body) {
        WatchVoice v = current;
        if (!PRIVATE_AUDIO || v == null || v.host != host || !v.receive) return;
        VoiceNote.Attachment a;
        synchronized (v.pending) { a = v.pending.remove(id); }
        if (a != null && a.key().equals(key) && a.sender().equals(sender) &&
                body != null && !body.isEmpty()) v.load(a, 0);
    }

    private void load(VoiceNote.Attachment a, int fixture) {
        if (!VoiceRoute.fixture(fixture) && !(fixture == 0 && PRIVATE_AUDIO && receive)) return;
        int token = epoch;
        try {
            worker.execute(() -> {
                if (token != epoch || !alive) return;
                try (InputStream in = fixture == 0 ? context.getContentResolver().openInputStream(a.uri())
                        : context.getAssets().open("watch5/voice" + fixture + ".opus")) {
                    VoiceNote note = VoiceNote.inspect(a, VoiceNote.read(in));
                    main.post(() -> {
                        if (token != epoch || !connected()) return;
                        received(note);
                    });
                } catch (Exception e) {
                    main.post(() -> { if (connected() && token == epoch) status("Adjunto inaccesible o formato incompatible"); });
                }
            });
        } catch (RejectedExecutionException e) { status("Cola de lectura llena"); }
    }

    void received(VoiceNote note) {
        if (!connected()) return;
        if (!queue.add(note, now(), false)) return;
        status(host.voiceNotice(note.label(), false) ? "Nota guardada" : "Nota guardada · sin aviso en el reloj");
    }

    private void status(String text) {
        VoiceNote selected = queue.selected();
        WatchExtras.audioStatus(text + " · " + route.label + (selected == null ? "" :
                "\n" + selected.label() + " · " + queue.count() + " en memoria · " + gain + "%"));
    }

    static WatchVoice device() {
        WatchVoice v = current;
        if (v != null && v.connected()) return v;
        WatchExtras.audioStatus("Conecta el Watch 5 primero");
        return null;
    }

    void cachedProfiles() { VoiceProfiles.snapshot(context, host.callAddress()); }

    void profiles() { VoiceProfiles.query(context, host.callAddress()); }

    void limit(int value) {
        queue.limit(value);
        status("Límite de " + value + " notas");
    }

    static void cancelFind() {
        WatchVoice v = current;
        if (v != null) v.queue.cancelInvite();
    }

    private boolean available() {
        if (WatchExtras.armed()
                || Sound.owns || Sound.mp != null || Sound.selection != null || WatchExtras.after != null) {
            status("Finaliza primero el modo de notas de la carpeta");
            return false;
        }
        if (output == null) {
            AudioManager audio = context.getSystemService(AudioManager.class);
            if (audio == null || audio.getMode() != AudioManager.MODE_NORMAL) {
                verifiedAddress = null;
                status("Comunicación en curso o audio no disponible");
                return false;
            }
            if (audio.isMusicActive()) {
                status("Música activa · mando sin cambios");
                return false;
            }
        }
        return connected();
    }

    void route(VoiceRoute requested) {
        if (output != null || decoding != null) { status("Pausa antes de cambiar la ruta"); return; }
        if (route != requested) verifiedAddress = null;
        route = requested;
        status("Ruta elegida");
    }

    void enable() {
        if (!PRIVATE_AUDIO) { status("Audio privado bloqueado"); return; }
        if (!available()) return;
        reset();
        receive = true;
        status("Recepción habilitada solo hasta desconectar");
    }

    // No note, decoder or notification is involved. A successful probe is not proof of audibility.
    boolean awaitingSelection() {
        return output != null && output.awaitingSelection();
    }

    void probe() {
        if (output != null || decoding != null || !available()) return;
        verifiedAddress = null;
        String address = host.callAddress();
        VoiceProfiles.snapshot(context, address);
        leave("Preparando comprobación de ruta");
        WatchExtras.trace("v9 prueba silenciosa 5 s");
        output = VoiceOutput.silentProbe(context, this::connected, (event, stage, position) -> {
            if (stage == VoiceOutput.Stage.ENDED) {
                if (output != null && output.completed() && connected()) verifiedAddress = address;
                output = null;
            }
            status("Prueba silenciosa · " + event);
        });
        output.play(address, route);
    }

    void demo(int seconds) {
        if (!VoiceRoute.fixture(seconds)) return;
        if (!available()) return;
        if (output != null || decoding != null) { status("Pausa primero el audio"); return; }
        if (receive) reset();
        leave("Cargando tono sintético");
        WatchExtras.trace("v9 cargar segundos=" + seconds);
        androidx.core.app.Person sender = new androidx.core.app.Person.Builder().setName("Tono " + seconds).build();
        androidx.core.app.NotificationCompat.MessagingStyle style = new androidx.core.app.NotificationCompat.MessagingStyle(
                new androidx.core.app.Person.Builder().setName("Local").build());
        style.addMessage(new androidx.core.app.NotificationCompat.MessagingStyle.Message("Audio", ++demoId, sender)
                .setData("audio/ogg", Uri.parse("content://synthetic/voice" + seconds)));
        // In-memory fixture only. Never post to Android, forward to WhatsApp or resolve this fake URI.
        Notification n = new androidx.core.app.NotificationCompat.Builder(context, "watch5_voice_fixture")
                .setSmallIcon(android.R.drawable.ic_dialog_info).setStyle(style).build();
        VoiceNote.Attachment a = VoiceNote.extract("synthetic", n);
        if (a != null) load(a, seconds);
        else status("Aviso sintético no reconocido");
    }

    void arm() {
        if (output != null || decoding != null) { status("Espera al final de la prueba o detén el audio"); return; }
        if (queue.selected() == null) { status("Sin notas"); return; }
        if (!available()) return;
        queue.arm(now());
        update();
        status("Mando de audio v9 · 3 min");
    }

    static boolean usingOutput() {
        WatchVoice v = current;
        return v != null && (v.output != null || v.decoding != null || v.queue.active(now()));
    }

    static boolean controls(VeryFitSupport host) {
        WatchVoice v = current;
        return v != null && v.host == host && v.connected() && v.queue.active(now());
    }

    static boolean media(VeryFitSupport host, int key, int volume) {
        WatchVoice v = current;
        if (v == null || !controls(host) || (key != MEDIA_PLAY && key != MEDIA_PAUSE &&
                key != MEDIA_PREVIOUS && key != MEDIA_NEXT && key != MEDIA_VOLUME)) return false;
        main.post(() -> {
            if (v.connected() && v.queue.active(now())) v.command(key, volume);
        });
        return true;
    }

    static boolean find(VeryFitSupport host, byte[] payload) {
        WatchVoice v = current;
        if (v == null || v.host != host || !v.connected() || !host.findPhoneEnabled()) return false;
        VoiceQueue.Find result = v.queue.find(payload, now());
        if (result == VoiceQueue.Find.PLAY) {
            VoiceNote selected = v.queue.selected();
            main.post(() -> {
                if (v.connected() && v.queue.active(now()) && selected == v.queue.selected())
                    v.command(MEDIA_PLAY, 0);
            });
        }
        return result != VoiceQueue.Find.NORMAL;
    }

    void command(int key, int volume) {
        if (key == MEDIA_PAUSE && output != null && !queue.active(now())) { pause("Pausa"); return; }
        if (!queue.active(now()) || !connected()) { status("Activa el mando de audio v9"); return; }
        if (key != MEDIA_PAUSE && !available()) { leave("Mando devuelto a música"); return; }
        WatchExtras.trace("v9 tecla=" + key);
        queue.arm(now());
        switch (key) {
            case MEDIA_PLAY -> play();
            case MEDIA_PAUSE -> pause("Pausa");
            case MEDIA_PREVIOUS, MEDIA_NEXT -> {
                pause("Pausa");
                queue.move(key == MEDIA_PREVIOUS);
                status("Selección · pulsa Play");
            }
            case MEDIA_VOLUME -> {
                gain = Math.max(0, Math.min(100, volume));
                if (output != null) output.volume(gain);
                status("Volumen de la nota");
            }
            default -> { return; }
        }
        update();
    }

    private void play() {
        if (output != null || decoding != null) return;
        VoiceNote note = queue.selected();
        if (note == null) return;
        if (verifiedAddress == null || !verifiedAddress.equalsIgnoreCase(host.callAddress())) {
            status("Completa primero el silencio de 5 s en esta ruta");
            return;
        }
        if (!PRIVATE_AUDIO && !note.synthetic()) { status("Audio privado bloqueado"); return; }
        AtomicBoolean cancel = new AtomicBoolean();
        decoding = cancel;
        status("Decodificando Opus");
        try {
            worker.execute(() -> {
                try {
                    byte[] data = note.decode(cancel);
                    main.post(() -> {
                        if (cancel.get() || !connected() || !queue.active(now()) || note != queue.selected()) return;
                        decoding = null;
                        if (verifiedAddress == null || !verifiedAddress.equalsIgnoreCase(host.callAddress())) {
                            status("Cambió la dirección de llamadas");
                            return;
                        }
                        output = new VoiceOutput(context, this::connected, (event, stage, position) -> {
                            if (stage == VoiceOutput.Stage.ENDED) {
                                output = null;
                                note.position = position;
                                playing = false;
                            } else {
                                playing = stage == VoiceOutput.Stage.PLAYING;
                                if (playing) note.position = position;
                            }
                            status(event);
                            update();
                        }, data, note.position, gain);
                        output.play(verifiedAddress, route);
                    });
                } catch (Exception e) {
                    main.post(() -> { if (!cancel.get()) pause("Error de decodificación Opus"); });
                }
            });
        } catch (RejectedExecutionException e) { pause("Cola ocupada"); }
    }

    private final Runnable expire = () -> {
        if (connected() && !queue.active(now())) leave("Mando devuelto a música");
    };

    private void update() {
        if (!connected() || !queue.active(now())) return;
        VoiceNote note = queue.selected();
        host.voiceMusic(note.label(), note.seconds, note.position / (2 * VoiceNote.RATE), playing, gain);
        main.removeCallbacks(expire);
        main.postDelayed(expire, queue.remaining(now()));
    }

    private void pause(String reason) {
        if (decoding != null) decoding.set(true);
        decoding = null;
        if (output != null) output.stop(reason);
        status(reason);
    }

    private void leave(String reason) {
        boolean restore = queue.ownsDisplay();
        queue.leave();
        main.removeCallbacks(expire);
        pause(reason);
        if (restore && connected()) host.restoreMusic();
    }

    void reset() {
        verifiedAddress = null;
        epoch++;
        receive = false;
        synchronized (pending) { pending.clear(); }
        leave("Audio v9 detenido");
        queue.clear();
        status("Audio v9 desactivado · memoria vacía");
    }
}
