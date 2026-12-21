package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.os.*;
import java.util.*;
class Folder {
 static final String path="primary:Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes";
 static final java.util.concurrent.ExecutorService executor=java.util.concurrent.Executors.newSingleThreadExecutor();
 static boolean busy;
 static Intent pick(){
  return new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(DocumentsContract.EXTRA_INITIAL_URI,DocumentsContract.buildDocumentUri("com.android.externalstorage.documents",path)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
 }
 static boolean valid(Uri u){return u!=null&&"com.android.externalstorage.documents".equals(u.getAuthority())&&DocumentsContract.isTreeUri(u)&&path.equals(DocumentsContract.getTreeDocumentId(u));}
 static Cursor list(Context c,Uri u,String id){
  return c.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(u,id),new String[]{"document_id","_display_name","last_modified","mime_type"},null,null,null);
 }
 static void scan(Context c){
  if(busy)return;
  for(UriPermission p:c.getContentResolver().getPersistedUriPermissions())if(valid(p.getUri())&&p.isReadPermission()){
   busy=true;executor.execute(()->read(c.getApplicationContext(),p.getUri()));return;
  }
  WatchExtras.info="Selecciona WhatsApp Voice Notes"; WatchExtras.refresh();
 }
 static void read(Context c,Uri u){
  ArrayList<Uri> a=new ArrayList<>();
  boolean ok=false;
  try{
   TreeSet<String> dirs=new TreeSet<>(Collections.reverseOrder());
   try(Cursor q=list(c,u,path)){while(q.moveToNext())if(q.getString(1).matches("[0-9]{6}"))dirs.add(q.getString(0));}
   TreeMap<Long,ArrayList<Uri>> sorted=new TreeMap<>(Collections.reverseOrder());
   for(String d:dirs){
    try(Cursor q=list(c,u,d)){while(q.moveToNext())if(q.getString(1).matches("(?i)PTT-.*[.]opus"))sorted.computeIfAbsent(q.getLong(2),k->new ArrayList<>()).add(DocumentsContract.buildDocumentUriUsingTree(u,q.getString(0)));}
    if(sorted.size()>=20)break;
   }
   for(ArrayList<Uri> group:sorted.values())for(Uri item:group)if(a.size()<20)a.add(item);
   ok=true;
  }catch(Exception ignored){}
  final boolean done=ok;
  Sound.h.post(()->{
   busy=false;
   if(!a.equals(WatchExtras.notes)){WatchExtras.notes=a;WatchExtras.index=0;}
   WatchExtras.info=done?"Notas disponibles · "+a.size()+" (máximo 20)":"Carpeta no accesible";
   android.util.Log.i("Watch5",WatchExtras.info); WatchExtras.refresh();
  });
 }
}

