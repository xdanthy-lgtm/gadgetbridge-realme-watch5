package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.nio.*;
class Sound {
 static final Handler h=new Handler(Looper.getMainLooper());
 static AudioManager am;
 static MediaPlayer mp;
 static AudioDeviceInfo device;
 static String status="En espera";
 static int gen;static Uri current;
 static boolean owns;
 static AudioTrack selection;

 // Android can keep connected watches out of the active HFP set. Let the user
 // choose an output in Settings during a finite, silent communication session.
 static boolean selectRoute(Context c){
  if(WatchVoice.usingOutput() || mp!=null || owns || selection!=null)return false;
  am=c.getApplicationContext().getSystemService(AudioManager.class);
  if(am.getMode()!=AudioManager.MODE_NORMAL){show("Audio ocupado");return false;}
  for(AudioDeviceInfo out:am.getAvailableCommunicationDevices()){
   if(match(out)){show("El reloj ya está disponible");return false;}
  }
  try {
   WatchExtras.diagnostics();
   int ticket=++gen;
   byte[] silence=new byte[32000];
   selection=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
       .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
       .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
       .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setSampleRate(16000).build())
       .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(silence.length).build();
   if(selection.write(silence,0,silence.length)!=silence.length||selection.setLoopPoints(0,16000,30)!=AudioTrack.SUCCESS)
    throw new IllegalStateException();
   selection.setVolume(0f);
   am.setMode(AudioManager.MODE_IN_COMMUNICATION);
   owns=true;
   selection.play();
   WatchExtras.trace("selector start");
   show("Selecciona realme Watch 5 BT en Dispositivos conectados");
   h.postDelayed(()->pollRoute(ticket,60),500);
   return true;
  }catch(RuntimeException e){stop("Selector no disponible");return false;}
 }
 static void pollRoute(int ticket,int count){
  if(ticket!=gen || selection==null)return;
  for(AudioDeviceInfo out:am.getAvailableCommunicationDevices()){
   if(match(out)){
    WatchExtras.trace("selector available");
    stop("Salida del reloj disponible");
    return;
   }
  }
  if(count<=1||am.getMode()!=AudioManager.MODE_IN_COMMUNICATION){
   WatchExtras.trace("selector expired");
   stop("Selección finalizada sin salida del reloj");
   return;
  }
  h.postDelayed(()->pollRoute(ticket,count-1),500);
 }
 static void show(String s){status=s; android.util.Log.i("Watch5",s); WatchExtras.refresh();}
 static void stop(String s){
  gen++;
  if(selection!=null){selection.release();selection=null;}
  if(mp!=null){mp.release();mp=null;}
  if(owns){
   owns=false;
   try{am.clearCommunicationDevice();}catch(RuntimeException ignored){}
   try{am.setMode(AudioManager.MODE_NORMAL);}catch(RuntimeException ignored){}
  }
  
  show(s);
 }
 static boolean match(AudioDeviceInfo d){
  return d!=null && d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO &&
   d.getProductName().toString().toLowerCase(java.util.Locale.ROOT).contains("realme watch 5");
 }
 static boolean same(AudioDeviceInfo d){return d!=null && d.getId()==device.getId();}
 static void sample(Context c) {
  if(am!=null && (mp!=null || owns))return;
  try {
   File f=new File(c.getCacheDir(),"watch5-local.opus");
   try(InputStream in=c.getAssets().open("watch5/local.opus"); FileOutputStream out=new FileOutputStream(f)){
    byte[] block=new byte[4096];int count;
    while((count=in.read(block))>0)out.write(block,0,count);
   }
   WatchExtras.diagnostics();
   WatchExtras.trace("sample start");
   start(c,Uri.fromFile(f));
  }catch(Exception e){show("No se pudo abrir la nota de prueba");}
 }
 static void start(Context c,Uri u){
  if(!WatchVoice.PRIVATE_AUDIO){show("Modo antiguo de audio bloqueado");return;}
  if(WatchVoice.usingOutput()){show("Finaliza el mando de audio v8");return;}
  stop("Buscando el reloj");
  am=c.getApplicationContext().getSystemService(AudioManager.class);
  if(am.getMode()!=AudioManager.MODE_NORMAL){show("Audio ocupado");return;}
  device=null;
  for(AudioDeviceInfo d:am.getAvailableCommunicationDevices())if(match(d))device=d;
  if(device==null){show("No hay salida SCO del Realme Watch 5");return;}
  try{
   am.setMode(AudioManager.MODE_IN_COMMUNICATION);owns=true;
   if(!am.setCommunicationDevice(device)){stop("Android rechazó la ruta");return;}
   int n=gen;
   h.postDelayed(()->waitFor(c,u,n,40),250);
  }catch(Exception e){stop("Error de ruta "+e.getClass().getSimpleName());}
 }
 static void waitFor(Context c,Uri u,int n,int left){
  if(gen!=n)return;
  if(!same(am.getCommunicationDevice())){
   if(left==0){stop("Tiempo agotado al conectar SCO");return;}
   h.postDelayed(()->waitFor(c,u,n,left-1),200);return;
  }
  try{
   current=u;mp=new MediaPlayer();
   mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
   
   if(u==null){
    File f=new File(c.getCacheDir(),"prueba.wav");
    ByteBuffer b=ByteBuffer.allocate(32044).order(ByteOrder.LITTLE_ENDIAN);
    b.put("RIFF".getBytes()).putInt(32036).put("WAVEfmt ".getBytes()).putInt(16).putShort((short)1).putShort((short)1).putInt(16000).putInt(32000).putShort((short)2).putShort((short)16).put("data".getBytes()).putInt(32000);
    for(int i=0;i<16000;i++)b.putShort((short)(1800*Math.sin(i*2*Math.PI*600/16000)*Math.sin(Math.PI*i/16000)));
    try(FileOutputStream o=new FileOutputStream(f)){o.write(b.array());}mp.setDataSource(f.getPath());
   }else mp.setDataSource(c,u);
   mp.setVolume(0,0);
   mp.setPreferredDevice(device);
   mp.addOnRoutingChangedListener((AudioRouting.OnRoutingChangedListener)router->{
    if(n!=gen || mp==null || router!=mp || !mp.isPlaying())return;
    AudioDeviceInfo route=router.getRoutedDevice();
    if(route!=null && !same(route)){
     mp.setVolume(0,0);
     stop("Se perdió el altavoz del reloj");
    }
   },h);
   mp.setOnErrorListener((p,a,b)->{if(n==gen)stop("Audio no disponible");return true;});
   mp.setOnCompletionListener(p->{
    if(n!=gen)return;
    if(u!=null && "file".equals(u.getScheme()))WatchExtras.trace("sample end ms="+p.getCurrentPosition()+" sco="+same(p.getRoutedDevice()));
    stop("Fin de reproducción");
   });
   mp.setOnPreparedListener(p->{if(n!=gen)return;if(u!=null&&u.equals(WatchExtras.paused)){p.seekTo(WatchExtras.position);WatchExtras.paused=null;}p.start();check(n,0);});
   mp.prepareAsync();
   h.postDelayed(()->{if(gen==n&&!mp.isPlaying())stop("Audio sin iniciar");},7000);
  }catch(Exception e){stop("Error de audio "+e.getClass().getSimpleName());}
 }
 static void check(int n,int i){
  if(gen!=n)return;
  if(i<0&&!mp.isPlaying()){stop("Fin de reproducción");return;}
  if(!same(am.getCommunicationDevice())||am.getMode()!=AudioManager.MODE_IN_COMMUNICATION){stop("Ruta interrumpida");return;}
  if(!same(mp.getRoutedDevice())){
   if(i<0||i>=15){stop("Salida de audio no verificada");return;}
   h.postDelayed(()->check(n,i+1),20);return;
  }
  if(i>=0){
   mp.setVolume(1,1);
   if(current!=null && "file".equals(current.getScheme()))WatchExtras.trace("sample route=sco duration="+mp.getDuration());
   show("Salida verificada · Realme Watch 5 SCO");
  }
  h.postDelayed(()->check(n,-1),70);
 }
}


