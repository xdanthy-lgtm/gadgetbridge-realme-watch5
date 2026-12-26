/*  Copyright (C) 2026 Vitalii Tomin

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Queue;

import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitPacker;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitPicture;
import nodomain.freeyourgadget.gadgetbridge.util.GB;
import nodomain.freeyourgadget.gadgetbridge.util.NotificationUtils;

/**
 * The icon the watch draws beside a notification, one per app it holds a switch for.
 * <p>
 * The watch is the one to say what it wants: an app is named, the answer gives the size and the
 * format to draw it at, and the picture then goes over the file channel under a name that is the
 * same for every app. Nothing in the file says which app it belongs to — what settles that is the
 * question asked a moment earlier, so they can only be sent one at a time.
 */
class VeryFitAppIcons {
    private static final Logger LOG = LoggerFactory.getLogger(VeryFitAppIcons.class);

    private final VeryFitSupport support;
    private final Queue<String> queue = new ArrayDeque<>();
    private volatile String current;
    private Bitmap preview;
    private String source;
    private boolean writing;
    private java.util.function.Consumer<Boolean> result;

    synchronized boolean special(String name, Bitmap bitmap, java.util.function.Consumer<Boolean> callback) {
        return start(name, bitmap, callback, false);
    }

    synchronized boolean photo(WatchPhotoSlots.Choice choice, Bitmap bitmap, java.util.function.Consumer<Boolean> callback) {
        return start(choice.name(), bitmap, callback, choice.overwrite());
    }

    private boolean start(String name, Bitmap bitmap, java.util.function.Consumer<Boolean> callback, boolean overwrite) {
        if(current!=null)return false;
        current=name;
        source="com.whatsapp";
        preview=bitmap;
        writing=false;
        result=callback;
        support.queryAppIcon(VeryFitSupport.appId(current), overwrite);
        return true;
    }

    private void complete(boolean ok) {
        final java.util.function.Consumer<Boolean> cb=result;
        if(cb==null){next();return;}
        reset();
        support.onAppIconsFinished();
        cb.accept(ok);
    }

    VeryFitAppIcons(final VeryFitSupport support) {
        this.support = support;
    }

    boolean isRunning() {
        return current != null;
    }

    synchronized void reset() {
        result=null;source=null;writing=false;
        preview=null;queue.clear();
        current = null;
    }

    /** Starts over on the apps the settings screen has ticked, taking them one at a time. */
    synchronized void upload(final Collection<String> packages) {
        if(isRunning())return;
        reset();
        queue.addAll(packages);
        LOG.info("Sending the icons of {} apps", queue.size());
        next();
    }

    private void next() {
        writing=false;
        do { current=queue.poll(); } while(current!=null && WatchSlots.reserved(VeryFitSupport.appId(current)));
        source=current!=null && current.equals(support.getContext().getPackageName())?"com.whatsapp":current;
        preview=null;
        if (current == null) {
            support.onAppIconsFinished();
            return;
        }
        support.queryAppIcon(VeryFitSupport.appId(current));
    }

    /** What the watch wants drawn, and for which app; it names one only after being asked. */
    synchronized void onParameters(final byte[] payload) {
        if(writing)return;
        if (current == null || payload.length < VeryFitConstants.ICON_PARAMS_LEN) {
            return;
        }
        if (payload[0] != VeryFitConstants.ICON_OK) {
            LOG.warn("Watch will take no icon for {}: {}", current, GB.hexdump(payload));
            complete(false);
            return;
        }
        if (readShort(payload, VeryFitConstants.ICON_APP_OFFSET) != VeryFitSupport.appId(current)) {
            LOG.warn("Icon parameters for another app than {}", current);
            return;
        }

        int w=readShort(payload,VeryFitConstants.ICON_WIDTH_OFFSET);
        int h=readShort(payload,VeryFitConstants.ICON_HEIGHT_OFFSET);
        byte format=payload[VeryFitConstants.ICON_FORMAT_OFFSET];
        WatchExtras.trace("params slot="+VeryFitSupport.appId(current)+" size="+w+"x"+h+" format="+(format&255));
        try {
            if(w<=0 || h<=0 || w>390 || h>450 || (w&1)!=0){complete(false);return;}
            final Bitmap target=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            final android.graphics.Canvas canvas = new android.graphics.Canvas(target);
            if(preview!=null) {
                canvas.drawColor(android.graphics.Color.TRANSPARENT);
                int pw=preview.getWidth(),ph=preview.getHeight();
                int[] pixels=null;
                if(preview.hasAlpha() && pw<=256 && ph<=256){
                    pixels=new int[pw*ph];
                    preview.getPixels(pixels,0,pw,0,0,pw,ph);
                }
                int[] area=WatchPreview.visible(pixels,pw,ph);
                android.graphics.Rect src=new android.graphics.Rect(area[0],area[1],area[2],area[3]);
                boolean fill=WatchExtras.prefs(support.getContext()).getBoolean("fillPhoto",false);
                float[] bounds=WatchPreview.place(src.width(),src.height(),w,h,fill);
                android.graphics.RectF dst=new android.graphics.RectF(bounds[0],bounds[1],bounds[2],bounds[3]);
                canvas.drawBitmap(preview,src,dst,new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
                WatchExtras.trace("preview fill="+fill+" trimmed="+(src.width()!=pw||src.height()!=ph));
                preview=null;
            } else {
                Drawable icon=NotificationUtils.getAppIcon(support.getContext(),source);
                if(icon==null){complete(false);return;}
                icon.setBounds(0,0,w,h);
                icon.draw(canvas);
            }
            byte[] picture=VeryFitPicture.encode(target,format);
            byte[] packed=VeryFitPacker.pack(picture,VeryFitConstants.ICON_BLOCK_LEN);
            writing=true;
            support.sendAppIcon(packed);
        } catch (RuntimeException e) {
            WatchExtras.trace("draw failed="+e.getClass().getSimpleName());
            complete(false);
        }
    }

    synchronized void onUploaded(final boolean success) {
        if(!writing || current==null)return;
        WatchExtras.trace("uploaded slot="+VeryFitSupport.appId(current)+" ack="+success);
        complete(success);
    }

    private static int readShort(final byte[] payload, final int offset) {
        return (payload[offset] & 0xff) | ((payload[offset + 1] & 0xff) << 8);
    }

}


