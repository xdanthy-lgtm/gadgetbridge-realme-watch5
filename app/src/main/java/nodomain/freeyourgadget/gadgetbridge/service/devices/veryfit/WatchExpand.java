// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import nodomain.freeyourgadget.gadgetbridge.model.NotificationSpec;

/** Watch 5 only. No Android reply handles, conversation identifiers or media paths in the cache. */
final class WatchExpand {
    private static final String SLOT = "watch5_expand_slot";
    private static final String ENABLED = "watch5_expand_photos";
    private static final String COUNTER = "watch5_expand_counter";
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 10,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(1));

    private final Executor encoder;
    private final VeryFitSupport host;
    private final WatchTrial trial;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExpandSlots<Bitmap> images = new ExpandSlots<>();
    private volatile ExpandSlots.Plan sent;
    private volatile int generation;
    private boolean preparing;
    private boolean verified;

    WatchExpand(VeryFitSupport host, WatchTrial trial) {
        this(host, trial, worker);
    }

    WatchExpand(VeryFitSupport host, WatchTrial trial, Executor encoder) {
        this.encoder = encoder;
        this.host = host;
        this.trial = trial;
    }

    private SharedPreferences prefs() { return host.getDevicePrefs().getPreferences(); }
    private int pinned() { return prefs().getInt(SLOT, 0); }
    private List<String> configured() { return VeryFitCannedReplies.fromPrefs(host.getDevicePrefs()); }
    private boolean connected() { return host.getDevice().isInitialized() && WatchTrial.currentSupport() == host; }

    void reset() {
        generation++;
        images.clear();
        sent = null;
        preparing = verified = false;
        main.removeCallbacksAndMessages(null);
    }

    void connectedNow() {
        if (pinned() != 0 && sync(configured(), false) && !trial.prefs().contains(trial.key)) {
            WatchExtras.trialStatus(prefs().getBoolean(ENABLED, false)
                    ? "Ampliar activado para fotos nuevas. Lista solicitada al reconectar."
                    : "Ampliar reservado. Fotos privadas desactivadas.");
        }
    }

    // A successful write is not evidence of firmware acceptance. Only a synthetic pick plus
    // verified restoration and explicit visual confirmation can enable private pictures.
    boolean sync(List<String> requested, boolean install) {
        int slot = pinned();
        if (slot == 0 && !install) return false;
        ExpandSlots.Plan plan = ExpandSlots.plan(requested, slot);
        if (plan == null || !configured().equals(requested)) {
            reset();
            WatchExtras.trialStatus("Sin posición libre o lista cambiada. Conserva la posición de Ampliar. No se envió la lista.");
            return false;
        }
        if (slot == 0 && !prefs().edit().putInt(SLOT, plan.slot()).commit()) {
            WatchExtras.trialStatus("No se pudo proteger la posición local. No se envió la lista.");
            return false;
        }
        reset();
        if (!host.writeExpandReplies(plan.replies())) {
            WatchExtras.trialStatus("No se pudo sincronizar Ampliar. La posición sigue protegida.");
            return false;
        }
        sent = plan;
        WatchExtras.trace("expand sync slot=" + plan.slot());
        return true;
    }

    boolean reserved() { return pinned() != 0; }

    boolean consistent() {
        ExpandSlots.Plan plan = sent;
        return plan != null && plan.equals(ExpandSlots.plan(configured(), pinned()));
    }

    void demo() {
        if (!connected() || trial.busy() || !host.trialReady() || trial.prefs().contains(trial.key)) {
            WatchExtras.trialStatus("Conecta el reloj y finaliza cualquier transferencia o restauración.");
            return;
        }
        if (!sync(configured(), true)) return;
        int ticket = generation;
        WatchExtras.trialStatus("Lista solicitada. Espera el aviso Paisaje 8.1 y comprueba si aparece Ampliar en Respuesta rápida.");
        main.postDelayed(() -> {
            if (ticket == generation && connected() && consistent()) host.expandDemo();
        }, 1500);
    }

    void enable() {
        if (!connected() || !verified || !consistent()) {
            WatchExtras.trialStatus("Completa primero la prueba de Ampliar desde el reloj y verifica la restauración.");
            return;
        }
        if (!trial.prefs().getBoolean("v5Photos", false)) {
            WatchExtras.trialStatus("Activa primero el envío de miniaturas de WhatsApp.");
            return;
        }
        prefs().edit().putBoolean(ENABLED, true).apply();
        WatchExtras.trialStatus("Ampliar activado para nuevas fotos con miniatura confirmada durante 2 minutos por aviso.");
    }

    void disable() {
        prefs().edit().putBoolean(ENABLED, false).apply();
        generation++;
        preparing = verified = false;
        images.clear();
        WatchExtras.trialStatus("Ampliación desactivada. La posición Ampliar sigue bloqueada para el envío de mensajes.");
    }

    private boolean allowed(boolean demo) {
        return connected() && consistent() && (demo || (prefs().getBoolean(ENABLED, false)
                && trial.prefs().getBoolean("v5Photos", false)));
    }

    /** Register only after the exact thumbnail has been acknowledged. Return zero for normal delivery. */
    int register(NotificationSpec spec, Bitmap bitmap, boolean demo) {
        if (bitmap == null || spec.getId() <= 0 || !allowed(demo)) return 0;
        if (!demo && (!"com.whatsapp".equals(spec.getSourceAppId()) || spec.getKey() == null ||
                spec.getBody() == null || spec.getBody().isEmpty())) return 0;
        int index = prefs().getInt(COUNTER, 0);
        if (index < 0 || index >= 0x0fffffff || !prefs().edit().putInt(COUNTER, index + 1).commit()) return 0;
        int wire = 0x90000000 | index;
        images.remember(wire, spec.getId(), bitmap, demo, SystemClock.elapsedRealtime());
        main.postDelayed(() -> images.expire(wire), ExpandSlots.TTL);
        return wire;
    }

    void forget(int id) { images.forget(id); }

    /** A pinned slot remains local even after a restart, expiry, list change or failed upload. */
    boolean intercept(int id, int slot, byte[] pick) {
        int pinned = pinned();
        if (pinned == 0) return false;
        if (slot != pinned && consistent() && id >= 0) return false;
        ExpandSlots.Entry<Bitmap> entry = images.take(id, slot, pinned, SystemClock.elapsedRealtime());
        boolean accept = entry != null && allowed(entry.demo());
        host.sendReplyOutcome(accept, pick);
        WatchExtras.trace("expand pick slot=" + slot + " bound=" + accept);
        if (accept) {
            int ticket = generation;
            main.post(() -> {
                if (ticket == generation && allowed(entry.demo())) prepare(entry, ticket);
            });
        }
        return true;
    }

    private void prepare(ExpandSlots.Entry<Bitmap> entry, int ticket) {
        if (preparing || trial.busy() || trial.prefs().contains(trial.key)) {
            WatchExtras.trialStatus("Otra transferencia o recuperación está pendiente.");
            return;
        }
        preparing = true;
        WatchExtras.trialStatus("Preparando la imagen seleccionada…");
        try {
            encoder.execute(() -> {
                PhotoFace result = null;
                try (InputStream in = host.getContext().getAssets().open("watch5/demo.iwf")) {
                    Bitmap source = entry.image();
                    result = PhotoFace.build(in.readNBytes(65536), pixels(source, 156, 180), pixels(source, 390, 450));
                } catch (Exception | OutOfMemoryError ignored) {
                    WatchExtras.trace("expand encode failed");
                }
                PhotoFace face = result;
                main.post(() -> {
                    if (ticket != generation) return;
                    preparing = false;
                    if (face == null || !allowed(entry.demo()) || SystemClock.elapsedRealtime() >= entry.until()) {
                        WatchExtras.trialStatus("No se puede ampliar este aviso.");
                        return;
                    }
                    trial.expand(face, () -> ticket == generation && allowed(entry.demo()), () -> {
                        if (entry.demo() && ticket == generation) {
                            verified = true;
                            WatchExtras.trialStatus("Original y espacio recuperados. Si viste el paisaje, puedes confirmar y activar las fotos.");
                        }
                    });
                });
            });
        } catch (RejectedExecutionException e) {
            preparing = false;
            WatchExtras.trialStatus("Procesador de imágenes ocupado.");
        }
    }

    private static int[] pixels(Bitmap source, int width, int height) {
        Bitmap target = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(target);
        canvas.drawColor(Color.BLACK);
        float scale = Math.min((float) width / source.getWidth(), (float) height / source.getHeight());
        float left = (width - scale * source.getWidth()) / 2;
        float top = (height - scale * source.getHeight()) / 2;
        canvas.drawBitmap(source, null, new RectF(left, top, width - left, height - top),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] rgb = new int[width * height];
        target.getPixels(rgb, 0, width, 0, 0, width, height);
        target.recycle();
        return rgb;
    }
}
