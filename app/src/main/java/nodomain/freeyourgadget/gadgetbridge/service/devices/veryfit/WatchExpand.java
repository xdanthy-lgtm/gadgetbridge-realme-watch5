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
import nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit.WatchPhotoHistory.Photo;

import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import nodomain.freeyourgadget.gadgetbridge.model.NotificationSpec;

/** Watch 5 only. No Android reply handles in the cache. Attachment keys stay in process memory. */
final class WatchExpand {
    private static final String SLOT = "watch5_expand_slot";
    // Longer retention and multiple attachments require a fresh explicit opt-in.
    private static final String ENABLED = "watch5_expand_photos_82";
    static final String REPOST = "watch5_expand_repost_83";
    static final String HOURS = "watch5_photo_hours";
    private static final String SINCE = "watch5_expand_since_82";
    private static final String COUNTER = "watch5_expand_counter";
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 10,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(1));

    private final Executor encoder;
    private final VeryFitSupport host;
    private final WatchTrial trial;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile WatchPhotoHistory images;
    private volatile ExpandSlots.Plan sent;
    private volatile int generation;
    private volatile boolean preparing;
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
        images = null;
        sent = null;
        preparing = verified = false;
        main.removeCallbacksAndMessages(null);
    }

    static boolean collectGroups() {
        VeryFitSupport support = WatchTrial.currentSupport();
        return support != null && support.expand != null && support.expand.allowed(false);
    }

    void connectedNow() {
        WatchPhotoHistory.forDevice(host.getDevice().getAddress(), pinned());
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
        images = WatchPhotoHistory.forDevice(host.getDevice().getAddress(), plan.slot());
        sent = plan;
        WatchExtras.trace("expand sync slot=" + plan.slot());
        return true;
    }

    boolean reserved() { return pinned() != 0; }

    boolean consistent() {
        ExpandSlots.Plan plan = sent;
        return plan != null && plan.equals(ExpandSlots.plan(configured(), pinned()));
    }

    void demo() { demo(false); }
    void demo(boolean group) {
        if (!connected() || trial.busy() || !host.trialReady() || trial.prefs().contains(trial.key)) {
            WatchExtras.trialStatus("Conecta el reloj y finaliza cualquier transferencia o restauración.");
            return;
        }
        if (!sync(configured(), true)) return;
        int ticket = generation;
        WatchExtras.trialStatus(group ? "Espera tres avisos de prueba numerados. Abre uno y pulsa Ampliar."
                : "Espera el aviso Paisaje 8.3 y comprueba si aparece Ampliar en Respuesta rápida.");
        main.postDelayed(() -> {
            if (ticket == generation && connected() && consistent()) {
                if (group) host.expandGroupDemo();
                else host.expandDemo();
            }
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
        prefs().edit().putLong(SINCE, System.currentTimeMillis()).putBoolean(ENABLED, true).apply();
        WatchExtras.trialStatus("Ampliar activado para fotos nuevas. " + summary());
    }

    void disable() {
        prefs().edit().putBoolean(ENABLED, false).apply();
        clear();
        verified = false;
        WatchExtras.trialStatus("Ampliación desactivada. La posición Ampliar sigue bloqueada para el envío de mensajes.");
    }

    void clear() {
        generation++;
        preparing = false;
        if (prefs().getBoolean(ENABLED, false)) prefs().edit().putLong(SINCE, System.currentTimeMillis()).apply();
        host.cancelPhotoQueue();
        WatchPhotoHistory.clearActive();
        WatchExtras.trialStatus("Historial de ampliación vacío. El reloj conserva sus avisos.");
    }

    private int hours() {
        int hours = trial.prefs().getInt(HOURS, 24);
        return hours == 1 || hours == 6 ? hours : 24;
    }

    String summary() {
        WatchPhotoHistory history = images;
        return (history == null ? 0 : history.size()) + " de 30 imágenes en memoria. Fotos nuevas durante " + hours() + " h.";
    }

    // A WhatsApp update may include earlier messages. Do not repopulate a cleared or
    // newly enabled history from those attachments.
    boolean skip(WatchMedia.Key key) {
        return key.timestamp() < prefs().getLong(SINCE, Long.MAX_VALUE)
                || key.timestamp() <= System.currentTimeMillis() - hours() * 3600000L
                || contains(key);
    }

    boolean contains(WatchMedia.Key key) {
        WatchPhotoHistory history = images;
        return history != null && history.contains(key);
    }

    boolean allowed(boolean demo) {
        return connected() && consistent() && (demo || (prefs().getBoolean(ENABLED, false)
                && trial.prefs().getBoolean("v5Photos", false)));
    }

    /** The notice binds to the confirmed photo or the neutral app logo, never to a pending ID. */
    int register(NotificationSpec spec, Bitmap bitmap, boolean demo, WatchMedia.Key key, int icon) {
        WatchPhotoHistory history = images;
        if (history == null || bitmap == null || spec.getId() <= 0 || !allowed(demo) || history.contains(key)) return 0;
        if (!demo && key != null && skip(key)) return 0;
        if (!demo && (!"com.whatsapp".equals(spec.getSourceAppId()) || spec.getKey() == null ||
                spec.getBody() == null || spec.getBody().isEmpty())) return 0;
        int wire = nextWire();
        // Preferences can be restored while a previous session's in-memory history survives.
        // Fail closed rather than replacing a live original or its "Volver a ver" alias.
        if (wire == 0 || history.lookup(wire, pinned()) != null) return 0;
        history.remember(wire, spec.getId(), new Photo(bitmap, key, icon), demo, hours() * 3600000L);
        WatchExtras.trace("expand register count=" + history.size());
        return wire;
    }

    private int nextWire() {
        int index = prefs().getInt(COUNTER, 0);
        if (index < 0 || index >= 0x0fffffff || !prefs().edit().putInt(COUNTER, index + 1).commit()) return 0;
        return 0x90000000 | index;
    }

    void forget(int id) {
        WatchPhotoHistory history = images;
        if (history != null) {
            int before = history.size();
            history.forget(id);
            WatchExtras.trace("expand removed before=" + before + " after=" + history.size());
        }
    }

    /** A pinned slot remains local even after a restart, expiry, list change or failed upload. */
    boolean intercept(int id, int slot, byte[] pick) {
        int pinned = pinned();
        if (pinned == 0) return false;
        if (slot != pinned && consistent() && id >= 0) return false;
        WatchPhotoHistory history = images;
        ExpandSlots.Entry<Photo> entry = history == null || pinned != slot ? null : history.lookup(id, slot);
        boolean accept = entry != null && allowed(entry.demo()) && !preparing && !trial.busy()
                && !trial.prefs().contains(trial.key);
        host.sendReplyOutcome(accept, pick);
        WatchExtras.trace("expand pick slot=" + slot + " bound=" + accept
                + " fixture=" + fixture(entry) + " count=" + (history == null ? 0 : history.size()));
        if (accept) {
            int ticket = generation;
            main.post(() -> {
                if (ticket == generation && history == images && history.valid(id, entry) && allowed(entry.demo()))
                    prepare(history, id, entry, ticket);
            });
        }
        return true;
    }

    private static int fixture(ExpandSlots.Entry<Photo> entry) {
        if (entry == null || !entry.demo() || entry.image().key() == null) return 0;
        return switch (entry.image().key().uri().getPath()) {
            case "/1" -> 1;
            case "/2" -> 2;
            case "/3" -> 3;
            default -> 0;
        };
    }

    private void repost(WatchPhotoHistory history, int wire, ExpandSlots.Entry<Photo> entry, int ticket) {
        if (ticket != generation || history != images || !trial.prefs().getBoolean(REPOST, false)
                || !allowed(entry.demo()) || trial.busy() || trial.prefs().contains(trial.key)
                || !history.valid(wire, entry)) return;
        int icon = entry.image().icon();
        if (!host.canRepostIcon(icon)) {
            WatchExtras.trace("expand repost skipped unavailable icon or busy");
            return;
        }
        int next = nextWire();
        if (!history.replaceNotice(wire, entry, next)) return;
        host.repostPhoto(icon, next, fixture(entry));
        WatchExtras.trace("expand repost queued=true fixture=" + fixture(entry) + " count=" + history.size());
    }

    private void prepare(WatchPhotoHistory history, int wire, ExpandSlots.Entry<Photo> entry, int ticket) {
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
                    Bitmap source = entry.image().bitmap();
                    result = PhotoFace.build(in.readNBytes(65536), pixels(source, 156, 180), pixels(source, 390, 450));
                } catch (Exception | OutOfMemoryError ignored) {
                    WatchExtras.trace("expand encode failed");
                }
                PhotoFace face = result;
                main.post(() -> {
                    if (ticket != generation) return;
                    preparing = false;
                    if (face == null || !allowed(entry.demo()) || !history.valid(wire, entry)) {
                        WatchExtras.trialStatus("No se puede ampliar este aviso.");
                        return;
                    }
                    trial.expand(face, () -> ticket == generation && history == images
                            && history.valid(wire, entry) && allowed(entry.demo()), () -> {
                        // Only after verified restoration, removal and space recovery. Never replay automatically.
                        if (trial.prefs().getBoolean(REPOST, false)) main.postDelayed(() -> repost(history, wire, entry, ticket), 1200);
                        if (entry.demo() && ticket == generation) {
                            WatchMedia.Key key = entry.image().key();
                            if (key == null || "/1".equals(key.uri().getPath())) {
                                verified = true;
                                WatchExtras.trialStatus("Original y espacio recuperados. Si viste el paisaje, puedes confirmar y activar las fotos.");
                            } else {
                                WatchExtras.trialStatus("Original y espacio recuperados. Comprueba los avisos disponibles en el reloj.");
                            }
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
