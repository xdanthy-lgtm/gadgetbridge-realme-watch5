// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import static org.junit.Assert.*;

import android.app.Application;
import android.app.Notification;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import nodomain.freeyourgadget.gadgetbridge.model.NotificationSpec;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class WatchPhotoHistoryTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final Person sender = new Person.Builder().setName("Prueba").build();
    private final NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(
            new Person.Builder().setName("Local").build());

    @After public void clean() { WatchPhotoHistory.clearActive(); }

    private Notification build() {
        return new NotificationCompat.Builder(context, "test").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setStyle(style).build();
    }

    private void add(long timestamp, String uri, String mime, Person person) {
        style.addMessage(new NotificationCompat.MessagingStyle.Message("Contenido", timestamp, person)
                .setData(mime, Uri.parse(uri)));
    }

    @Test public void onlyIndependentIncomingPhotoUrisSurvive() {
        add(1,"content://test/a","image/png",sender);
        add(1,"content://test/a","image/png",sender);
        add(2,"content://test/b","image/jpeg",sender);
        add(3,"content://test/c","audio/ogg",sender);
        add(4,"file:///test/d","image/png",sender);
        add(5,"content://test/e","image/png",null);
        style.addMessage("Último texto",6,sender);
        Notification n = build();
        n.flags |= Notification.FLAG_GROUP_SUMMARY;
        WatchMedia.Batch batch = WatchMedia.grouped(n,false);
        assertTrue(batch.summary());
        assertFalse(batch.lastIsPhoto());
        assertEquals(2,batch.photos().size());
        assertEquals("/a",batch.photos().get(0).key.uri().getPath());
        assertEquals("/b",batch.photos().get(1).key.uri().getPath());
        n.visibility = Notification.VISIBILITY_SECRET;
        assertNull(WatchMedia.grouped(n,false));
    }

    @Test public void ambiguousUrisAreNotSubstitutedAndBareSummariesAreIgnored() {
        style.addMessage("Tres fotos",1,sender);
        assertNull(WatchMedia.grouped(build(),false));
        add(2,"content://test/shared","image/png",sender);
        add(3,"content://test/shared","image/png",sender);
        assertTrue(WatchMedia.grouped(build(),false).photos().isEmpty());
    }

    @Test public void threePhotosHaveIndependentIdsAndNoDuplicateOnSummaryUpdate() {
        WatchMedia.Batch batch = WatchMedia.demoGroup(context);
        assertEquals(3,batch.photos().size());
        NotificationSpec parent = new NotificationSpec(70, 123L);
        parent.setSourceAppId(context.getPackageName());
        parent.setChannelId("watch5_expand_demo");
        parent.setTitle("Último remitente");
        parent.setBody("Último pie de foto");
        WatchPhotoHistory history = WatchPhotoHistory.forDevice("device-a",1);
        WatchPhotoQueue queue = new WatchPhotoQueue();
        assertEquals(3,queue.group(parent,batch,9,7,history::contains));
        assertEquals(0,queue.group(parent,batch,9,7,history::contains));
        for (int i=1; i<=3; i++) {
            WatchPhotoQueue.Job job = queue.start();
            assertEquals(0,queue.group(parent,batch,9,7,history::contains));
            assertTrue(job.localOnly());
            assertEquals("Fotografía "+i+"/3",job.spec().getBody());
            assertNull(job.spec().getAttachedActions());
            assertEquals(70,job.spec().getId());
            Bitmap image = Bitmap.createBitmap(i,1,Bitmap.Config.ARGB_8888);
            history.remember(-i,70,new WatchPhotoHistory.Photo(image,job.media().key),true,ExpandSlots.TTL);
            queue.finish();
        }
        assertTrue(queue.isEmpty());
        assertEquals(0,queue.group(parent,batch,9,7,history::contains));
        for (int i : new int[]{2,1,3,2}) {
            var entry = history.lookup(-i,1);
            assertEquals(i,entry.image().bitmap().getWidth());
            assertEquals("/"+i,entry.image().key().uri().getPath());
        }
        assertNull(history.lookup(-1,2));
        assertSame(history,WatchPhotoHistory.forDevice("device-a",1));
        assertEquals(3,history.size());
        assertEquals(0,WatchPhotoHistory.forDevice("device-b",1).size());
        assertEquals(0,history.size());
    }

    @Test public void reconnectPreservesOnlyTheSameDeviceAndSlotAndClearRevokesSelections() {
        WatchPhotoHistory history = WatchPhotoHistory.forDevice("watch",2);
        Bitmap image = Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
        var photo = new WatchPhotoHistory.Photo(image, null);
        history.remember(-15,15,photo,true,ExpandSlots.TTL);
        var pick = history.lookup(-15,2);
        assertNotNull(pick);
        assertSame(pick,WatchPhotoHistory.forDevice("watch",2).lookup(-15,2));
        WatchPhotoHistory.clearActive();
        assertFalse(history.valid(-15,pick));
        assertNull(history.lookup(-15,2));
        history.remember(-16,16,photo,true,ExpandSlots.TTL);
        assertEquals(0,WatchPhotoHistory.forDevice("watch",3).size());
        assertNull(history.lookup(-16,2));
    }

    @Test public void cancellingParentStopsQueuedSiblingsAndInvalidatesActiveJob() {
        WatchPhotoQueue queue = new WatchPhotoQueue();
        NotificationSpec parent = new NotificationSpec(41, 150);
        queue.group(parent,WatchMedia.demoGroup(context),9,7,key -> false);
        WatchPhotoQueue.Job active = queue.start();
        assertTrue(queue.live(active.spec()));
        queue.forget(41);
        assertFalse(queue.live(active.spec()));
        assertTrue(queue.isEmpty());
        assertNull(queue.finish());
    }

    @Test public void identicalMetadataInDifferentConversationsCannotCrossTheHandoffOrHistory() {
        add(12345, "content://test/shared", "image/jpeg", sender);
        Notification n = build();
        var a = WatchMedia.grouped(n, false, "notice-A").photos().get(0);
        var b = WatchMedia.grouped(n, false, "notice-B").photos().get(0);
        assertNotEquals(a.key, b.key);
        assertTrue(WatchMedia.collect(context, n, 41, "notice-A", true));
        assertNull(WatchMedia.take(41, "notice-B"));
        assertNotNull(WatchMedia.take(41, "notice-A"));
        assertNull(WatchMedia.take(41, "notice-A"));
        var history = WatchPhotoHistory.forDevice("watch", 1);
        int icon = WatchSlots.id(35);
        var image = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        history.remember(-1, 41, new WatchPhotoHistory.Photo(image, a.key, icon), true, ExpandSlots.TTL);
        assertTrue(history.contains(a.key));
        assertFalse(history.contains(b.key));
        assertTrue(history.replaceNotice(-1, history.lookup(-1, 1), -2));
        assertEquals(java.util.Set.of(icon), WatchPhotoHistory.protectedIcons("watch"));
        assertTrue(WatchPhotoHistory.protectedIcons("other").isEmpty());
        assertEquals(icon, WatchPhotoHistory.forDevice("watch", 1).lookup(-2, 1).image().icon());
        history.forget(41);
        assertTrue(WatchPhotoHistory.protectedIcons("watch").isEmpty());
        assertNull(history.lookup(-2, 1));
    }
}
