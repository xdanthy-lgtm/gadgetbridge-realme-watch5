// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.app.Notification;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import java.util.*;
import java.util.concurrent.*;

/** Short-lived handoff from the listener to the service in the same process. No disk photo cache. */
public final class WatchMedia {
    private record Handoff(int id, String notice) {
        @Override public String toString() { return "photo handoff"; }
    }
    private static final Map<Handoff,Batch> items = new LinkedHashMap<>();
    private static final ThreadPoolExecutor io = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4));
    private final Object input;
    private final boolean local;
    record Key(long timestamp, String sender, Uri uri, String notice) {
        @Override public String toString() { return "photo"; }
    }

    record Batch(WatchMedia single, List<WatchMedia> photos, boolean summary, boolean lastIsPhoto) {}
    final Key key;
    private WatchMedia(Object input,boolean local) { this(input, local, null); }
    private WatchMedia(Object input, boolean local, Key key) {
        this.input = input;
        this.local = local;
        this.key = key;
    }

    // Only explicit attachments of current incoming messages. Never infer an older picture
    // from a caption, historic messages, a large icon, the summary text or a filesystem path.
    static Batch grouped(Notification n, boolean demo) {
        return grouped(n, demo, null);
    }

    static Batch grouped(Notification n, boolean demo, String notice) {
        if (Build.VERSION.SDK_INT < 33 || n.visibility == Notification.VISIBILITY_SECRET || n.extras == null)
            return null;
        NotificationCompat.MessagingStyle style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n);
        if (style == null) return null;
        Map<Uri,WatchMedia> distinct = new LinkedHashMap<>();
        Set<Uri> ambiguous = new HashSet<>();
        Key last = null;
        for (NotificationCompat.MessagingStyle.Message message : style.getMessages()) {
            last = null;
            String mime = message.getDataMimeType();
            Uri uri = message.getDataUri();
            if (message.getPerson() == null || message.getPerson().getName() == null ||
                    message.getTimestamp() <= 0 || mime == null || !mime.toLowerCase(Locale.ROOT).startsWith("image/")
                    || uri == null || !"content".equals(uri.getScheme()) || uri.getAuthority() == null ||
                    uri.getAuthority().contains("@") || ambiguous.contains(uri)) continue;
            String sender = message.getPerson().getName().toString().trim();
            if (sender.isEmpty()) continue;
            Key key = new Key(message.getTimestamp(), sender, uri, notice);
            WatchMedia prior = distinct.get(uri);
            if (prior != null && !key.equals(prior.key)) {
                distinct.remove(uri);
                ambiguous.add(uri);
                continue;
            }
            distinct.put(uri, new WatchMedia(uri, demo, key));
            last = key;
        }
        if (distinct.isEmpty() && ambiguous.isEmpty()) return null;
        List<WatchMedia> photos = new ArrayList<>(distinct.values());
        if (photos.size() > ExpandSlots.LIMIT)
            photos = photos.subList(photos.size() - ExpandSlots.LIMIT, photos.size());
        return new Batch(null, photos, (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0, last != null);
    }

    public static boolean hasGrouped(Notification n) {
        try {
            if (!WatchExpand.collectGroups()) return false;
            Batch batch = grouped(n, false);
            return batch != null && !batch.photos().isEmpty();
        } catch (RuntimeException ignored) { return false; }
    }


    /** Same MessagingStyle parser as a grouped notification, without posting to Android. */
    static Batch demoGroup(Context context) {
        androidx.core.app.Person local = new androidx.core.app.Person.Builder().setName("Prueba").build();
        androidx.core.app.Person sender = new androidx.core.app.Person.Builder().setName("Watch 5").build();
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(local);
        long now = System.currentTimeMillis();
        for (int i = 1; i <= 3; i++) {
            style.addMessage(new NotificationCompat.MessagingStyle.Message("Imagen", now + i, sender)
                    .setData(i == 1 ? "image/png" : "image/webp", Uri.parse("content://watch5.demo/" + i)));
        }
        Notification n = new NotificationCompat.Builder(context, "watch5_group_fixture")
                .setSmallIcon(android.R.drawable.ic_dialog_info).setStyle(style).build();
        return grouped(n, true);
    }

    static WatchMedia demo(Bitmap bitmap) { return new WatchMedia(bitmap, true); }

    private static Object attachment(Notification n) {
        if (Build.VERSION.SDK_INT < 31 || n.extras == null ||
                (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || n.visibility == Notification.VISIBILITY_SECRET)
            return null;
        NotificationCompat.MessagingStyle style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n);
        if (style != null) {
            List<NotificationCompat.MessagingStyle.Message> messages = style.getMessages();
            if (messages.isEmpty()) return null;
            // Only a URI attached to the final incoming item. Never scan backwards for a photo.
            NotificationCompat.MessagingStyle.Message last = messages.get(messages.size()-1);
            String mime = last.getDataMimeType();
            if (last.getPerson()==null || mime==null || !mime.toLowerCase(Locale.ROOT).startsWith("image/"))
                return null;
            return last.getDataUri();
        }
        if (n.extras.containsKey(Notification.EXTRA_MESSAGES)) return null;
        Object pic = n.extras.get(Notification.EXTRA_PICTURE);
        if (pic instanceof Bitmap) return pic;
        Object icon = n.extras.get(Notification.EXTRA_PICTURE_ICON);
        return icon instanceof Icon ? icon : null;
    }

    public static String lastCaption(Notification n,String previous){
        try{
            if(attachment(n)==null)return previous;
            NotificationCompat.MessagingStyle style=NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n);
            if(style==null)return previous;
            CharSequence t=style.getMessages().get(style.getMessages().size()-1).getText();
            String label=t==null?"":t.toString().trim();
            if(label.isEmpty() || label.matches("[📸📷]️?"))return "Fotografía recibida";
            return WatchSlots.clean(label);
        }catch(RuntimeException ignore){return previous;}
    }

    public static boolean has(Notification n) {
        try { return attachment(n)!=null; } catch (RuntimeException ignored) { return false; }
    }

    public static boolean collect(Context context, Notification n, int id, String notice, boolean test) {
        if (!test && (notice == null || notice.isEmpty())) return false;
        try {
            Object data = attachment(n);
            NotificationCompat.MessagingStyle style=NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n);
            if(style!=null && !style.getMessages().isEmpty()){
                NotificationCompat.MessagingStyle.Message last=style.getMessages().get(style.getMessages().size()-1);
                String mime=last.getDataMimeType();
                WatchExtras.trace("attachment test="+test+" uri="+(last.getDataUri()!=null)
                    +" image="+(mime!=null&&mime.startsWith("image/"))+" audio="+(mime!=null&&mime.startsWith("audio/"))
                    +" incoming="+(last.getPerson()!=null));
            }
            boolean enabled = test || WatchExtras.prefs(context).getBoolean("v5Photos",false);
            Batch group = enabled && !test && WatchExpand.collectGroups() ? grouped(n, false, notice) : null;
            boolean available = group == null ? data != null : !group.photos().isEmpty();
            WatchExtras.trace("image test="+test+" style="+n.extras.containsKey(Notification.EXTRA_MESSAGES)
                    +" big="+n.extras.containsKey(Notification.EXTRA_PICTURE)
                    +" icon="+n.extras.containsKey(Notification.EXTRA_PICTURE_ICON)
                    +" input="+(data instanceof Uri ? "uri" : data instanceof Bitmap ? "bitmap" :
                    data instanceof Icon ? "icon":"none")+" enabled="+enabled);
            if(!test && (n.flags & Notification.FLAG_GROUP_SUMMARY)==0){
                if(!available) WatchExtras.mediaStatus("Último aviso · sin imagen adjunta identificable");
                else if(!enabled) WatchExtras.mediaStatus("Último aviso · imagen detectada, envío desactivado");
                else WatchExtras.mediaStatus("Último aviso · imagen detectada");
            }
            if (!enabled || !available) return false;
            Batch batch = group != null ? group : new Batch(new WatchMedia(data,test), Collections.emptyList(), false, true);
            Handoff handoff = new Handoff(id, notice);
            synchronized(items) {
                if (items.size()>=ExpandSlots.LIMIT) items.remove(items.keySet().iterator().next());
                items.put(handoff, batch);
            }
            Sound.h.postDelayed(() -> {
                synchronized (items) { items.remove(handoff, batch); }
            }, 12000);
            return true;
        } catch (RuntimeException e) { WatchExtras.trace("image unreadable"); return false; }
    }

    // Bounded, process-local FIFO of decoded previews. Pixel equality is checked
    // before sharing a bitmap. Every notification keeps its own ID and recipient.
    private static final ArrayDeque<Bitmap> cache=new ArrayDeque<>();
    private static int bytes;
    private static synchronized Bitmap intern(Bitmap b){
        if (b == null) return null;
        // A mutable notification bitmap must not change under an existing icon or wire ID.
        if (b.isMutable()) b = b.copy(Bitmap.Config.ARGB_8888, false);
        if (b == null) return null;
        int size=b.getAllocationByteCount();
        if(size>262144)return b;
        for(Bitmap old:cache)if(old.sameAs(b))return old;
        while(!cache.isEmpty() && (cache.size()>=6 || bytes+size>1048576))
            bytes-=cache.removeFirst().getAllocationByteCount();
        cache.addLast(b);bytes+=size;
        Bitmap cached = b;
        Sound.h.postDelayed(()->expire(cached),60000);
        return b;
    }
    private static synchronized void expire(Bitmap b){
        if(cache.remove(b))bytes-=b.getAllocationByteCount();
    }

    static Batch take(int id, String notice) {
        synchronized (items) { return items.remove(new Handoff(id, notice)); }
    }

    void read(Context context, java.util.function.Consumer<Bitmap> callback) {
        try {
            io.execute(()->{
                Bitmap result = null;
                try { result = intern(load(context)); }
                catch (Exception | OutOfMemoryError e) { WatchExtras.trace("decode error="+e.getClass().getSimpleName()); }
                final Bitmap small = result;
                Sound.h.post(()->callback.accept(small));
            });
        } catch (RejectedExecutionException e) { callback.accept(null); }
    }

    private Bitmap load(Context c) throws Exception {
        Object obj = input;
        if (obj instanceof Icon i) {
            switch (i.getType()) {
                case Icon.TYPE_URI: case Icon.TYPE_URI_ADAPTIVE_BITMAP: obj=i.getUri(); break;
                case Icon.TYPE_BITMAP: case Icon.TYPE_ADAPTIVE_BITMAP:
                    android.graphics.drawable.Drawable d = i.loadDrawable(c);
                    if(d==null) return null;
                    Bitmap thumb = Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);
                    float k = 256f/Math.max(1,Math.max(d.getIntrinsicWidth(),d.getIntrinsicHeight()));
                    int w = Math.max(1,Math.round(k*d.getIntrinsicWidth()));
                    int h = Math.max(1,Math.round(k*d.getIntrinsicHeight()));
                    d.setBounds((256-w)/2,(256-h)/2,(256-w)/2+w,(256-h)/2+h);
                    d.draw(new Canvas(thumb));
                    return thumb;
                default: return null;
            }
        }
        if(obj instanceof Bitmap b) {
            if(b.isRecycled())return null;
            float k=Math.min(1f,450f/Math.max(b.getWidth(),b.getHeight()));
            Bitmap scaled=Bitmap.createScaledBitmap(b,Math.max(1,Math.round(b.getWidth()*k)),
                    Math.max(1,Math.round(b.getHeight()*k)),true);
            return scaled.getConfig()==Bitmap.Config.HARDWARE ? scaled.copy(Bitmap.Config.ARGB_8888,false) : scaled;
        }
        if(!(obj instanceof Uri u) || !"content".equals(u.getScheme()))return null;
        // Explicit URI grants are only one way Android can authorize a provider read.
        // Ask ContentResolver for exactly this attachment. Never inspect a raw path.
        String authority=u.getAuthority();
        if(authority==null || authority.contains("@"))return null;
        if (local && key != null) {
            if (!"watch5.demo".equals(authority)) return null;
            String asset = switch (u.getPath()) {
                case "/1" -> "demo.png";
                case "/2" -> "star.webp";
                case "/3" -> "ball.webp";
                default -> null;
            };
            if (asset == null) return null;
            try (java.io.InputStream stream = c.getAssets().open("watch5/" + asset)) {
                return BitmapFactory.decodeStream(stream);
            }
        }
        if(authority.equals(c.getPackageName()+".screenshot_provider")) {
            if(!local || !(u.getPath()!=null && u.getPath().matches("/images/w5-(star[.]webp|ball[.]webp|square[.]gif|landscape[.]jpg|mountain[.]png)") || "/images/w5-sun.png".equals(u.getPath())))return null;
        } else {
            android.content.pm.ProviderInfo provider=c.getPackageManager().resolveContentProvider(authority,0);
            if(provider!=null && provider.applicationInfo.uid==android.os.Process.myUid())return null;
        }
        WatchExtras.trace("read image system="+authority.equals("com.android.bitmapoffload"));
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(),u),(decoder,info,src)->{
            String mime=info.getMimeType();
            WatchExtras.trace("decoder webp="+("image/webp".equals(mime))+" gif="+("image/gif".equals(mime))+
                    " jpeg="+("image/jpeg".equals(mime))+" animated="+info.isAnimated());
            int w=info.getSize().getWidth(), h=info.getSize().getHeight();
            if(w<1 || h<1 || (long)w*h>64000000L)throw new IllegalArgumentException();
            float k=Math.min(1f,450f/Math.max(w,h));
            decoder.setTargetSize(Math.max(1,Math.round(w*k)),Math.max(1,Math.round(h*k)));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }
}
