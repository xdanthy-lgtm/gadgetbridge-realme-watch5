package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;
import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import java.util.*;

public final class WatchExtras extends Activity {
 private static volatile long deadline=SystemClock.elapsedRealtime()+1200000;
 static void diagnostics(){deadline=SystemClock.elapsedRealtime()+1200000;}
 public static void trace(String stage){
  if(SystemClock.elapsedRealtime()<deadline)android.util.Log.i("W5Check","WA "+stage);
 }
 static WatchExtras visible;
 static ArrayList<Uri> notes=new ArrayList<>();
 static int index;
 static String info="Sin consultar";
 static volatile String imageStatus="Sin adjunto de WhatsApp comprobado en esta sesión";
 static void mediaStatus(String label){
  imageStatus=label;
  Sound.h.post(()->{
   if(visible!=null && visible.photoStatus!=null)visible.photoStatus.setText(label);
  });
 }
 TextView photoStatus;
 private static volatile String trialInfo="Sin prueba de pantalla completa en esta sesión.";
 private TextView trialView;
 static void trialStatus(String message) {
  trialInfo=message;
  Sound.h.post(()->{
   if(visible!=null && visible.trialView!=null)visible.trialView.setText(trialInfo);
  });
 }
 private void confirmLandscape(boolean notification) {
  String message=notification
    ? "Se enviará un aviso sintético. Mira el reloj antes de tocar Ampliar en el aviso del Pixel."
    : "Mira el reloj antes de iniciar la transferencia.";
  message+="\n\nEl paisaje de 390 × 450 se mostrará durante 20 segundos. Mantén Bluetooth conectado para restaurar la carátula anterior y retirar la copia de prueba.";
  android.app.AlertDialog.Builder dialog=new android.app.AlertDialog.Builder(this)
    .setTitle("Paisaje de prueba").setMessage(message).setNegativeButton("Cancelar",null)
    .setPositiveButton(notification?"Aviso en el Pixel":"Iniciar transferencia",(d,which)->{
     if(notification)WatchDemo.landscape(this,false);else WatchTrial.start(false);
    });
  dialog.show();
 }
 static Runnable after;
 static long voiceUntil;
 private android.app.AlertDialog hardwareDialog;
 TextView state;
 LinearLayout box;
 static SharedPreferences prefs(Context c){return c.getSharedPreferences("watch5local",0);}
 static void refresh(){
  if(visible!=null)visible.runOnUiThread(()->{
   if(visible==null)return;
   visible.state.setText(WatchVoice.PRIVATE_AUDIO?info+"\n"+Sound.status+"\n"+(armed()?"Play del reloj · nota "+(index+1):"Play del reloj · música"):Sound.status);
  });
  if(!Folder.busy&&after!=null){Runnable r=after;after=null;r.run();}
 }
 static Uri paused; static int position;
 static boolean armed(){return WatchVoice.PRIVATE_AUDIO && SystemClock.elapsedRealtime()<voiceUntil;}
 static boolean control(Context c,int key){
  if(!WatchVoice.PRIVATE_AUDIO)return false;
  if(android.os.Build.VERSION.SDK_INT>=33 && prefs(c).getBoolean("permanent",false))voiceUntil=Long.MAX_VALUE;
  if(android.os.Build.VERSION.SDK_INT<33||(!armed()&&Sound.mp==null))return false;
  if(key!=1&&key!=2&&key!=4&&key!=5)return false;
  Sound.h.post(()->{
   if(key==2){after=null;if(Sound.mp!=null && Sound.current!=null && Sound.mp.isPlaying()){paused=Sound.current;position=Sound.mp.getCurrentPosition();}Sound.stop("En pausa");return;}
   if(key==4||key==5){after=null;paused=null;Sound.stop("Selección cambiada");index=Math.max(0,Math.min(notes.size()-1,index+(key==5?1:-1)));refresh();return;}
   if(paused!=null){Sound.start(c.getApplicationContext(),paused);return;}
   after=()->{if(!notes.isEmpty()&&armed())Sound.start(c.getApplicationContext(),notes.get(index));else Sound.show("Sin nota disponible");};
   Folder.scan(c.getApplicationContext());
  });
  return true;
 }
 void button(String name,Runnable run){Button b=new Button(this);b.setText(name);b.setAllCaps(false);b.setOnClickListener(v->run.run());box.addView(b);}
 void text(String msg){TextView t=new TextView(this);t.setText(msg);t.setTextSize(16);t.setPadding(0,28,0,20);box.addView(t);}
 void option(String key,String label){CheckBox t=new CheckBox(this);t.setText(label);t.setChecked(prefs(this).getBoolean(key,false));t.setOnCheckedChangeListener((v,on)->{prefs(this).edit().putBoolean(key,on).apply();if(key.equals("permanent")){voiceUntil=on?Long.MAX_VALUE:0;refresh();}});box.addView(t);}
 private static String voiceText="Audio v9 desactivado", profileText="Perfiles sin consultar";
 private TextView voiceView, profileView;

 static void audioStatus(String message){
  voiceText=message;
  if(visible!=null && visible.voiceView!=null)visible.voiceView.setText(message);
 }
 static void profileStatus(String message){
  profileText=message;
  if(visible!=null && visible.profileView!=null)visible.profileView.setText(message);
 }
 private void voice(java.util.function.Consumer<WatchVoice> action){
  WatchVoice target=WatchVoice.device();
  if(target!=null)action.accept(target);
 }
 private void expansion(java.util.function.Consumer<WatchExpand> action) {
  VeryFitSupport support=WatchTrial.currentSupport();
  if(support==null || !support.getDevice().isInitialized()){
   trialStatus("Conecta el Watch 5 primero.");
   return;
  }
  action.accept(support.expand);
 }
 private void photoPanel(){
  text("Fotos · Respuesta rápida → Ampliar");
  text("Prueba primero con el paisaje. Si el reloj muestra Ampliar, púlsalo en ese aviso. La carátula anterior se restaurará tras 15 segundos. Mantén Bluetooth conectado.");
  trialView=new TextView(this);trialView.setTextSize(16);trialView.setText(trialInfo);box.addView(trialView);
  button("Configurar Ampliar y probar con paisaje",()->new android.app.AlertDialog.Builder(this)
    .setTitle("Reservar una respuesta local")
    .setMessage("Se enviará la lista global configurada en Gadgetbridge con Ampliar en una posición libre. Puede aparecer en otros avisos. La posición quedará protegida contra envíos. En fotos ampliables se bloquean todas las respuestas al chat. No pulses otras respuestas durante la prueba.")
    .setNegativeButton("Cancelar",null).setPositiveButton("Preparar prueba",(d,i)->expansion(WatchExpand::demo)).show());
  button("Probar tres fotos agrupadas",()->new android.app.AlertDialog.Builder(this)
    .setTitle("Tres imágenes sintéticas")
    .setMessage("Se sincronizará la lista con Ampliar y se enviarán tres avisos numerados al reloj. Abre uno y elige Ampliar. Espera a que vuelva la carátula original antes de volver a usarlo.")
    .setNegativeButton("Cancelar",null).setPositiveButton("Preparar grupo",(d,i)->expansion(x->x.demo(true))).show());
  option(WatchExpand.REPOST,"Volver a avisar después de ampliar");
  text("Después de restaurar la carátula, el reloj podrá vibrar y mostrar otra vez la miniatura, incluso de fotos reales si las activaste. Elige Ampliar en el nuevo aviso para verla de nuevo.");
  text("Historial de ampliación · Hasta 30 imágenes en memoria. Puedes abrirlas varias veces sin renovar el plazo. Al cerrar el proceso se pierden. El reloj puede conservar menos avisos.");
  text("Duración para fotos nuevas");
  RadioGroup durations=new RadioGroup(this);
  for(int hours:new int[]{1,6,24}){
   RadioButton choice=new RadioButton(this);
   choice.setId(android.view.View.generateViewId());
   choice.setText(hours==1?"1 hora":hours+" horas");
   durations.addView(choice);
   choice.setChecked(prefs(this).getInt(WatchExpand.HOURS,24)==hours);
   choice.setOnClickListener(view->prefs(this).edit().putInt(WatchExpand.HOURS,hours).apply());
  }
  box.addView(durations);
  button("Consultar historial",()->expansion(x->trialStatus(x.summary())));
  button("Vaciar historial de ampliación",()->new android.app.AlertDialog.Builder(this)
    .setTitle("¿Olvidar las imágenes en memoria?")
    .setMessage("Los avisos anteriores ya no se podrán ampliar. Las fotos de WhatsApp y las carátulas originales se conservarán.")
    .setNegativeButton("Cancelar",null).setPositiveButton("Vaciar",(d,i)->{
     VeryFitSupport support=WatchTrial.currentSupport();
     if(support!=null)support.expand.clear();
     else {WatchPhotoHistory.clearActive();trialStatus("Historial de ampliación vacío.");}
    }).show());
  button("Confirmar paisaje y activar fotos de WhatsApp",()->new android.app.AlertDialog.Builder(this)
    .setTitle("¿Viste el paisaje y volvió la carátula anterior?")
    .setMessage("Se guardarán en memoria hasta 30 imágenes nuevas por el plazo elegido, incluidas las agrupadas que Android identifique. Podrás ampliarlas varias veces. Si se corta Bluetooth, la imagen puede seguir visible hasta reconectar. Usa esta opción solo después de verificar la prueba.")
    .setNegativeButton("Cancelar",null).setPositiveButton("Sí, activar",(d,i)->expansion(WatchExpand::enable)).show());
  button("Desactivar ampliación de fotos",()->expansion(WatchExpand::disable));
  button("Restaurar carátula original",WatchTrial::restore);
  button("Limpiar exclusivamente la carátula temporal de prueba",WatchTrial::clean);
 }
 private void audioPanel(){
  text("Audio · Solo tonos sintéticos. El audio privado está bloqueado.");
  text("Espera la confirmación del usuario antes de pulsar Play. Si oyes el Pixel, detén la prueba.");
  for(VoiceRoute route:VoiceRoute.values())button("Elegir "+route.label,()->voice(v->v.route(route)));
  profileView=new TextView(this);box.addView(profileView);
  button("Ver perfiles en reposo · sin sonido ni búsqueda",()->voice(WatchVoice::cachedProfiles));
  button("Consultar SDP y perfiles del reloj",()->voice(WatchVoice::profiles));
  button("Comprobar ruta con silencio · 5 s",()->voice(WatchVoice::probe));
  text("Si aparece Esperando SCO, tienes 25 segundos para elegir el reloj vinculado en Bluetooth. Vuelve aquí sin cambiar ajustes ni emparejar.");
  button("Abrir Bluetooth durante la espera",()->voice(v->{
   if(!v.awaitingSelection()) {
    Toast.makeText(this,"Solo durante la espera de SCO",Toast.LENGTH_SHORT).show();
    return;
   }
   try { startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)); }
   catch(ActivityNotFoundException | SecurityException e) {
    Toast.makeText(this,"No se pudo abrir Bluetooth",Toast.LENGTH_SHORT).show();
   }
  }));
  voiceView=new TextView(this);voiceView.setTextSize(17);box.addView(voiceView);
  text("Carga tonos individuales. El mando v9 reserva los controles de música durante 3 minutos desde la última tecla. Anterior elige una nota más antigua. Pulsa Play para escucharla.");
  for(int n:new int[]{5,15,30,60})button("Cargar tono Opus · "+n+" s",()->voice(v->v.demo(n)));
  button("Activar mando de audio v9",()->voice(WatchVoice::arm));
  button("Play o reanudar en el reloj",()->voice(v->v.command(1,0)));
  button("Pausar audio v9",()->voice(v->v.command(2,0)));
  button("Detener audio v9 y vaciar memoria",()->voice(WatchVoice::reset));
  text("Límite de la caché en memoria");
  RadioGroup sizes=new RadioGroup(this);
  for(int n:new int[]{3,5,10}){
   RadioButton x=new RadioButton(this);x.setId(android.view.View.generateViewId());x.setText(n+" notas");sizes.addView(x);
   x.setChecked(prefs(this).getInt("voiceLimit",5)==n);
   x.setOnClickListener(view->{prefs(this).edit().putInt("voiceLimit",n).apply();voice(v->v.limit(n));});
  }
  box.addView(sizes);
  if(WatchVoice.PRIVATE_AUDIO)button("Recepción experimental de WhatsApp",()->new android.app.AlertDialog.Builder(this)
    .setTitle("Solo después de validar la salida")
    .setMessage("Durante las pruebas usa solo tonos y pulsa Cancelar. Esta opción guarda adjuntos de audio y remitentes en memoria hasta la desconexión. Android podría emitir un fragmento en el teléfono al perder la ruta. Activarla borra los tonos cargados.")
    .setNegativeButton("Cancelar",null).setPositiveButton("Activar esta sesión",(d,i)->voice(WatchVoice::enable)).show());
 }
 public void onCreate(Bundle b){
  super.onCreate(b);getWindow().addFlags(8192);
  ScrollView sc=new ScrollView(this);box=new LinearLayout(this);box.setOrientation(1);box.setPadding(48,110,48,110);sc.addView(box);setContentView(sc);
  text("Realme Watch 5  /  WhatsApp · v9.7 (271)");
  if(Build.VERSION.SDK_INT<33){text("Requiere Android 13 o posterior");return;}
  state=new TextView(this);state.setTextSize(18);box.addView(state);
  button("Consultar hardware · solo lectura",()->{
   if(hardwareDialog==null || !hardwareDialog.isShowing())hardwareDialog=WatchHardwareDialog.show(this);
  });
  button("Diagnóstico técnico durante 20 minutos",()->{deadline=SystemClock.elapsedRealtime()+1200000;trace("start");Sound.show("Diagnóstico activo");});
  button("Finalizar diagnóstico",()->{deadline=0;Sound.show("Diagnóstico detenido");});
  photoPanel();
  audioPanel();
  text("Versión 7.1 · Fotos, stickers y respuestas");
  text(prefs(this).getString("lastFaceInventory","Para consultar el espacio de esferas, abre el gestor de aplicaciones del reloj."));
  option("plainHearts","Si falta el corazón rojo, describir 💖 y 💟 en español");
  button("Probar emojis, stickers, GIF y JPEG",()->WatchDemo.media(this));
  button("Probar sol, texto y montaña",()->WatchDemo.run(this));
  text("Los avisos de prueba son locales. Una respuesta al texto de prueba se queda en este teléfono.");
  text(prefs(this).getBoolean("localReply",false)?"Última prueba · respuesta recibida":"Sin respuesta local confirmada");
  text("Activa las fotos solo si el historial conserva los tres iconos por separado. El reloj puede guardar cada imagen en su lista de aplicaciones. Desactivar impide envíos nuevos. No borra las imágenes del reloj.");
  option("v5Photos","Enviar la imagen adjunta por WhatsApp cuando Android la permita");
  option("fillPhoto","Acercar al centro y llenar el icono. Se recortan los bordes de imágenes rectangulares.");
  text("La miniatura usa 60 × 60 píxeles. Se eliminan los márgenes transparentes. Desmarca el acercamiento para mantener la foto completa.");
  text("Registro del reloj · "+prefs(this).getInt("registry7",0)+" recursos. Se reutilizan solo miniaturas propias antiguas. Se protegen las últimas 30 y las fotos del historial. Si no hay espacio seguro, el aviso puede mostrar el logotipo y conservar Ampliar.");
  text("Pruebas anteriores · Paisaje sintético de 390 × 450 durante 20 segundos. La acción de estas pruebas está en el Pixel.");
  button("Probar imagen a pantalla completa",()->confirmLandscape(false));
  button("Probar notificación multimedia con opción Ampliar",()->confirmLandscape(true));
  text("Duración de las otras cuatro tarjetas de prueba");
  RadioGroup times=new RadioGroup(this);
  for(int n:new int[]{5,10,15,20,30}){
   RadioButton x=new RadioButton(this);x.setId(android.view.View.generateViewId());x.setText(n+" segundos");times.addView(x);
   x.setChecked(prefs(this).getInt("seconds7",15)==n);
   x.setOnClickListener(z->prefs(this).edit().putInt("seconds7",n).apply());
  }
  box.addView(times);
  option("crop7","Llenar pantalla recortando al centro. Desactivado muestra la imagen completa con fondo negro.");
  for(int k=0;k<4;k++){
   int card=k;
   button("Prueba · "+new String[]{"Horizontal","Vertical","Cuadrada","Sticker transparente"}[k],()->WatchTrial.show(card));
  }
  photoStatus=new TextView(this);photoStatus.setTextSize(16);photoStatus.setText(imageStatus);box.addView(photoStatus);
  option("nativeWA","Usar el identificador alternativo de WhatsApp");
  text("Personaliza hasta 10 respuestas en Ajustes del reloj → Notificaciones → Respuestas predefinidas.");
  if(WatchVoice.PRIVATE_AUDIO){
  text("Notas locales de WhatsApp. Selecciona WhatsApp Voice Notes. Play inicia la última nota, Siguiente selecciona una anterior y Pausa detiene. El reloj debe estar conectado para llamadas.");
  button("Elegir carpeta de notas",()->startActivityForResult(Folder.pick(),7));
  text("Si Android no ofrece el altavoz, pulsa Elegir salida y toca realme Watch 5 BT en Dispositivos conectados. El selector usa hasta 30 segundos de audio silencioso, sin llamada ni micrófono.");
  button("Elegir salida del reloj",()->{
   if(Sound.selectRoute(this)){
    try{startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));}
    catch(RuntimeException e){Sound.stop("No se pudo abrir Ajustes");}
   }
  });
  button("Escuchar la nota Opus de prueba · 7 segundos",()->Sound.sample(this));
  button("Probar un tono en el reloj",()->Sound.start(this,null));
  button("Usar el mando para notas durante 10 min",()->{voiceUntil=SystemClock.elapsedRealtime()+600000;index=0;Folder.scan(this);refresh();});
  option("permanent","Reservar Play del reloj para notas hasta desactivarlo. Puede sonar audio privado.");
  button("Detener y volver a música",()->{prefs(this).edit().putBoolean("permanent",false).apply();paused=null;voiceUntil=0;after=null;Sound.stop("Música");recreate();});
  }
  option("pages","Dividir textos largos y limitar avisos repetidos");
  button("Aviso Android de prueba",()->{
   android.app.NotificationManager m=getSystemService(android.app.NotificationManager.class);
   m.createNotificationChannel(new android.app.NotificationChannel("watch5_test","Prueba Watch 5",3));
   m.notify(57451,new android.app.Notification.Builder(this,"watch5_test").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(getString(nodomain.freeyourgadget.gadgetbridge.R.string.test_notification)).setContentText("Watch 5 · Android → VeryFit").setTimeoutAfter(60000).build());
  });
  button("Limpiar miniaturas locales de más de un minuto",()->{
   java.io.File[] files=new java.io.File(getCacheDir(),"notification-pictures").listFiles();int count=0;
   if(files!=null)for(java.io.File f:files)if(f.isFile()&&f.getName().matches("[0-9]+")&&System.currentTimeMillis()-f.lastModified()>60000&&f.delete())count++;
   Sound.show("Miniaturas eliminadas · "+count);
  });
  text("Los avisos solo incluyen el contenido entregado por Android. Una respuesta rápida en una conversación real puede enviar un mensaje.");
 }

 public void onResume(){super.onResume();if(Build.VERSION.SDK_INT>=33){visible=this;voiceView.setText(voiceText);profileView.setText(profileText);trialView.setText(trialInfo);if(WatchVoice.PRIVATE_AUDIO){if(prefs(this).getBoolean("permanent",false))voiceUntil=Long.MAX_VALUE;Folder.scan(this);}refresh();}}
 public void onPause(){
  if(hardwareDialog!=null){hardwareDialog.dismiss();hardwareDialog=null;}
  visible=null;
  super.onPause();
 }
 public void onActivityResult(int req,int result,Intent data){
  super.onActivityResult(req,result,data);
  if(WatchVoice.PRIVATE_AUDIO&&req==7&&result==RESULT_OK&&data!=null&&Folder.valid(data.getData())){
   getContentResolver().takePersistableUriPermission(data.getData(),Intent.FLAG_GRANT_READ_URI_PERMISSION);Folder.scan(this);
  }
 }
}


