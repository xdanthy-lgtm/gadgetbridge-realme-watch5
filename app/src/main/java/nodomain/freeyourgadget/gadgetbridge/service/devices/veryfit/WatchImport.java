package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;
import android.content.*;
import android.bluetooth.BluetoothAdapter;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;
import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager;
import nodomain.freeyourgadget.gadgetbridge.model.DeviceType;
import nodomain.freeyourgadget.gadgetbridge.database.*;
import nodomain.freeyourgadget.gadgetbridge.util.GB;
public final class WatchImport extends BroadcastReceiver {
 public void onReceive(Context c,Intent i){
  String addr=i.getStringExtra("addr");
  byte[] auth=i.getByteArrayExtra("auth");
  if(!BluetoothAdapter.checkBluetoothAddress(addr)||auth==null||auth.length!=12||!isOrderedBroadcast())return;
  SharedPreferences p=GBApplication.getDeviceSpecificSharedPrefs(addr);
  if(p.contains("veryfit_bind_auth")&&!GB.hexdump(auth).equals(p.getString("veryfit_bind_auth","")))return;
  GBDevice dev=new GBDevice(addr,"realme Watch 5",null,null,DeviceType.REALME_WATCH_5);
  try(DBHandler db=GBApplication.acquireDB()){
   DBHelper.getDevice(dev,db.getDaoSession());
   if(!p.edit().putString("veryfit_bind_auth",GB.hexdump(auth)).commit())return;
  }catch(Exception ignored){return;}
  LocalBroadcastManager.getInstance(c).sendBroadcast(new Intent(DeviceManager.ACTION_REFRESH_DEVICELIST));
  setResultCode(android.app.Activity.RESULT_OK);
 }
}
