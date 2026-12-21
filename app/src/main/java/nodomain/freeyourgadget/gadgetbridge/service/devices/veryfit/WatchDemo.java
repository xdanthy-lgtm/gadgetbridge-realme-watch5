// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import androidx.core.content.FileProvider;
import java.io.*;

/** Only local fixtures, with a local RemoteInput destination. No external recipient. */
public final class WatchDemo extends BroadcastReceiver {
    public static final String CHANNEL="watch5_test";
    private static final String ACTION="watchlab.v5.CHECK";
    private static final String RESPONSE="watchlab.v5.LOCAL_REPLY";
    private static long last;
    public static int number(Context c,String pkg,Notification n) {
        if(!c.getPackageName().equals(pkg)||!CHANNEL.equals(n.getChannelId()))return 0;
        int value=n.extras.getInt("watchlab_fixture",0);
        return value>=1&&value<=9 ? value : 0;
    }
    @Override public void onReceive(Context c,Intent i) {
        if(RESPONSE.equals(i.getAction())){
            Bundle results=RemoteInput.getResultsFromIntent(i);
            boolean received=results!=null&&results.getCharSequence("local")!=null;
            WatchExtras.trace("test remoteInput="+received);
            if(received) WatchExtras.prefs(c).edit().putBoolean("localReply",true).apply();
        } else if(ACTION.equals(i.getAction()))run(c);
        else if("watchlab.v7.PICK".equals(i.getAction())){WatchExtras.diagnostics();post(c,9);}
        else if("watchlab.v7.CARD".equals(i.getAction()))WatchTrial.show(i.getIntExtra("card",-1));
        else if("watchlab.v7.EMOJI".equals(i.getAction())){WatchExtras.diagnostics();post(c,4);Sound.h.postDelayed(()->post(c,5),5000);}
        else if("watchlab.v61.TRIAL".equals(i.getAction()))WatchTrial.start(false);
        else if("watchlab.v61.RESTORE".equals(i.getAction()))WatchTrial.start(true);
        else if("watchlab.v6.CHECK".equals(i.getAction()))media(c);
        else if("watchlab.v5.ROUTE".equals(i.getAction()) && Build.VERSION.SDK_INT>=33)
            Sound.selectRoute(c.getApplicationContext());
        else if("watchlab.v5.OPUS".equals(i.getAction()) && Build.VERSION.SDK_INT>=33 && Sound.mp==null)
            Sound.sample(c.getApplicationContext());
    }
    static void media(Context c) {
        long now=SystemClock.elapsedRealtime();
        if(last>0 && now-last<50000)return;
        last=now;
        WatchExtras.diagnostics();
        Context app=c.getApplicationContext();
        for(int i=4;i<=9;i++){
            int n=i;
            Sound.h.postDelayed(()->post(app,n),1000+(n-4)*8000);
        }
    }
    public static String title(int step){
        return new String[]{"","1 · Sol amarillo","2 · Texto","3 · Montaña","Prueba 💖","Grupo 💖",
            "Estrella","Pelota","Cuadrado","Paisaje"}[step];
    }
    static void run(Context c) {
        if(Build.VERSION.SDK_INT<33)return;
        long now=SystemClock.elapsedRealtime();
        if(last>0 && now-last<28000)return;
        last=now;
        Context app=c.getApplicationContext();
        WatchExtras.diagnostics();
        WatchExtras.prefs(app).edit().putBoolean("localReply",false).apply();
        for(int i=1;i<=3;i++){
            int step=i;
            Sound.h.postDelayed(()->post(app,step),1000+(i-1)*12000);
        }
    }
    private static Bitmap draw(boolean sun){
        Bitmap b=Bitmap.createBitmap(160,160,Bitmap.Config.ARGB_8888);
        Canvas cv=new Canvas(b);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        cv.drawColor(sun?0xff0750aa:0xffed6a28);
        if(sun){
            p.setColor(0xffffd624);cv.drawCircle(80,80,54,p);
        } else {
            Path mountain=new Path();
            mountain.moveTo(4,139);mountain.lineTo(80,14);mountain.lineTo(156,139);mountain.close();
            p.setColor(0xff143d30);cv.drawPath(mountain,p);
            Path snow=new Path();
            snow.moveTo(46,70);snow.lineTo(80,14);snow.lineTo(114,70);snow.close();
            p.setColor(Color.WHITE);cv.drawPath(snow,p);
        }
        return b;
    }
    private static void post(Context c,int step) {
        try {
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Prueba Watch 5",3));
            Intent target=new Intent(c,WatchDemo.class).setAction(RESPONSE);
            PendingIntent reply=PendingIntent.getBroadcast(c,58400+step,target,
                    PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_MUTABLE);
            Notification.Action local=new Notification.Action.Builder(null,"Prueba local",reply)
                    .addRemoteInput(new RemoteInput.Builder("local").setLabel("Prueba local").build()).build();
            Bundle extras=new Bundle();extras.putInt("watchlab_fixture",step);
            Notification.Builder b=new Notification.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(c.getString(nodomain.freeyourgadget.gadgetbridge.R.string.test_notification))
                    .setContentText(step==2?"Texto intermedio":":camera: Envió una foto")
                    .setOnlyAlertOnce(true).addExtras(extras).addAction(local).setTimeoutAfter(300000);
            if(step==1 || step==3){
                File dir=new File(c.getCacheDir(),"images");dir.mkdirs();
                File file=new File(dir,step==1?"w5-sun.png":"w5-mountain.png");
                try(FileOutputStream out=new FileOutputStream(file)){
                    draw(step==1).compress(Bitmap.CompressFormat.PNG,100,out);
                }
                Uri u=FileProvider.getUriForFile(c,c.getPackageName()+".screenshot_provider",file);
                if(step==1){
                    b.setStyle(new Notification.BigPictureStyle().bigPicture(android.graphics.drawable.Icon.createWithContentUri(u)));
                }else{
                Person author=new Person.Builder().setName("Prueba B").build();
                Notification.MessagingStyle ms=new Notification.MessagingStyle(new Person.Builder().setName("Local").build());
                ms.addMessage(new Notification.MessagingStyle.Message("Anterior",System.currentTimeMillis()-2000,author));
                ms.addMessage(new Notification.MessagingStyle.Message("📷 Envió una foto",System.currentTimeMillis(),author).setData("image/png",u));
                b.setStyle(ms);
                }
            }
            if(step==4)b.setContentText("💟😂💖 ♥ 💕");
            if(step==5)b.setContentText("Hola 💟 ¿Todo bien? 😂");
            if(step>=6){
                String fileName=new String[]{"star.webp","ball.webp","square.gif","landscape.jpg"}[step-6];
                String mime=new String[]{"image/webp","image/webp","image/gif","image/jpeg"}[step-6];
                String text=step==9?"Ampliar · pulsa una respuesta rápida local":step==8?"Envió un GIF":"💟 Envió un sticker";
                File dir=new File(c.getCacheDir(),"images");dir.mkdirs();
                File file=new File(dir,"w5-"+fileName);
                try(InputStream in=c.getAssets().open("watch5/"+fileName);FileOutputStream out=new FileOutputStream(file)){
                    byte[] buf=new byte[4096];int len;
                    while((len=in.read(buf))>0)out.write(buf,0,len);
                }
                Uri u=FileProvider.getUriForFile(c,c.getPackageName()+".screenshot_provider",file);
                Person author=new Person.Builder().setName(title(step)).build();
                b.setContentText(text).setStyle(new Notification.MessagingStyle(new Person.Builder().setName("Local").build())
                  .addMessage(new Notification.MessagingStyle.Message(text,System.currentTimeMillis(),author).setData(mime,u)));
            }
            WatchExtras.trace("test post="+step);
            nm.notify(58400+step,b.build());
        }catch(Exception e){WatchExtras.trace("test error="+e.getClass().getSimpleName());}
    }
}
