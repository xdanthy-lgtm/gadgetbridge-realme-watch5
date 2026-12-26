// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

/** Passive profile inspection plus user-requested SDP. Never pair or connect a profile. */
final class VoiceProfiles extends BroadcastReceiver implements BluetoothProfile.ServiceListener {
    private static VoiceProfiles active;
    private final BluetoothAdapter adapter;
    private final BluetoothDevice device;
    private String sdp, hfp = "?", a2dp = "?", decoders = "";
    private boolean registered, result;
    private String hfpAudio = "?";
    private final Context context;

    private VoiceProfiles(Context context, String address) {
        this.context = context;
        adapter = context.getSystemService(BluetoothManager.class).getAdapter();
        device = adapter.getRemoteDevice(address);
    }

    /** Read existing Android profile state only, without initiating SDP or a connection. */
    static void snapshot(Context context, String address) {
        if (active != null) return;
        if (!BluetoothAdapter.checkBluetoothAddress(address)) {
            WatchExtras.profileStatus("Sin dirección de llamadas conocida");
            return;
        }
        try {
            VoiceProfiles scan = new VoiceProfiles(context, address);
            active = scan;
            scan.sdp = "Vinculado=" + (scan.device.getBondState() == BluetoothDevice.BOND_BONDED);
            try { scan.sdp += " · Caché " + describe(scan.device.getUuids()); }
            catch (RuntimeException ignored) { /* Profile state can still be available. */ }
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (active == scan) scan.close();
            }, 4000);
            scan.adapter.getProfileProxy(context, scan, BluetoothProfile.HEADSET);
            scan.adapter.getProfileProxy(context, scan, BluetoothProfile.A2DP);
            scan.show();
        } catch (RuntimeException e) {
            if (active != null) active.close();
            WatchExtras.profileStatus("Perfiles sin datos");
        }
    }

    static void query(Context context, String address) {
        if (active != null) return;
        if (!BluetoothAdapter.checkBluetoothAddress(address)) {
            WatchExtras.profileStatus("Sin dirección de llamadas conocida");
            return;
        }
        try {
            VoiceProfiles scan = new VoiceProfiles(context, address);
            active = scan;
            scan.start();
        } catch (RuntimeException e) {
            if (active != null) active.close();
            WatchExtras.profileStatus("Consulta Bluetooth no disponible o sin permiso");
        }
    }

    private void start() {
        try {
            java.util.Set<String> types = new java.util.HashSet<>();
            for (android.media.MediaCodecInfo codec : new android.media.MediaCodecList(
                    android.media.MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (!codec.isEncoder()) java.util.Collections.addAll(types, codec.getSupportedTypes());
            }
            decoders = "\nDecodificadores del Pixel · Opus " + types.contains("audio/opus")
                    + " · MP3 " + types.contains("audio/mpeg") + " · AAC " + types.contains("audio/mp4a-latm");
        } catch (RuntimeException ignored) { decoders = "\nCódecs sin consultar"; }
        sdp = "Caché " + describe(device.getUuids());
        context.registerReceiver(this, new IntentFilter(BluetoothDevice.ACTION_UUID), Context.RECEIVER_EXPORTED);
        registered = true;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (active != this) return;
            if (!result) sdp += " · sin confirmación SDP";
            show();
            close();
        }, 15000);
        if (!device.fetchUuidsWithSdp()) sdp += " · consulta rechazada";
        adapter.getProfileProxy(context, this, BluetoothProfile.HEADSET);
        adapter.getProfileProxy(context, this, BluetoothProfile.A2DP);
        show();
    }

    private String watchClass() {
        try {
            BluetoothClass type = device.getBluetoothClass();
            if (type != null) return String.valueOf(type.getDeviceClass() == BluetoothClass.Device.WEARABLE_WRIST_WATCH);
        } catch (RuntimeException ignored) { /* The profile may still be readable. */ }
        return "?";
    }

    static String describe(ParcelUuid[] ids) {
        if (ids == null || ids.length == 0) return "sin datos";
        boolean source = false, spp = false, sink = false, hands = false, headset = false;
        for (ParcelUuid id : ids) {
            if (id == null) continue;
            source |= id.toString().equals("0000110a-0000-1000-8000-00805f9b34fb");
            spp |= id.toString().equals("00001101-0000-1000-8000-00805f9b34fb");
            sink |= id.toString().equals("0000110b-0000-1000-8000-00805f9b34fb");
            hands |= id.toString().equals("0000111e-0000-1000-8000-00805f9b34fb");
            headset |= id.toString().equals("00001108-0000-1000-8000-00805f9b34fb");
        }
        return "Audio Sink " + sink + " · HFP " + hands + " · HSP " + headset + " · Audio Source " + source + " · SPP " + spp;
    }

    @Override public void onReceive(Context c, Intent intent) {
        if (this != active || !BluetoothDevice.ACTION_UUID.equals(intent.getAction()) ||
                !device.equals(intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class))) return;
        try {
            // Re-read from the adapter. Broadcast extras are never used to choose a route.
            sdp = "Tras SDP " + describe(device.getUuids());
            result = true;
            show();
        } catch (RuntimeException ignored) { close(); }
    }

    @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
        try {
            if (this != active) return;
            String state = String.valueOf(proxy.getConnectionState(device));
            if (profile == BluetoothProfile.HEADSET) {
                hfp = state;
                if (proxy instanceof BluetoothHeadset headset) {
                    try { hfpAudio = String.valueOf(headset.isAudioConnected(device)); }
                    catch (RuntimeException ignored) { /* Do not treat an unavailable field as disconnected. */ }
                }
                try { hfp += " (total=" + proxy.getConnectedDevices().size() + ")"; }
                catch (RuntimeException ignored) { /* Individual state remains useful. */ }
            }
            if (profile == BluetoothProfile.A2DP) a2dp = state;
            show();
        } catch (RuntimeException ignored) {
            WatchExtras.profileStatus("Perfiles no accesibles");
        } finally {
            adapter.closeProfileProxy(profile, proxy);
        }
    }

    @Override public void onServiceDisconnected(int profile) {}

    private void show() {
        boolean sco = false, stereo = false;
        try {
            AudioManager manager = context.getSystemService(AudioManager.class);
            AudioDeviceInfo[] outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo d : outputs) {
                if (!device.getAddress().equalsIgnoreCase(d.getAddress())) continue;
                sco |= d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO;
                stereo |= d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP;
            }
            boolean available = VoiceDevices.scan(VoiceRoute.TRACK_FIRST, device.getAddress(),
                    manager.getAvailableCommunicationDevices(), outputs).device() != null;
            String selected = "?";
            try {
                AudioDeviceInfo route = manager.getCommunicationDevice();
                if (route != null && (!VoiceDevices.needsLookup(route) || route.getType() != AudioDeviceInfo.TYPE_BLUETOOTH_SCO)) {
                    selected = String.valueOf(VoiceDevices.matches(VoiceRoute.TRACK_FIRST,
                            device.getAddress(), route, outputs));
                }
            } catch (RuntimeException ignored) { /* Keep the rest of the passive report. */ }
            String text = sdp + " · Clase reloj " + watchClass() + "\nPerfiles HFP " + hfp + " · A2DP " + a2dp +
                    "\nCanal HFP " + hfpAudio + " · SCO del reloj seleccionado " + selected +
                    "\nSalidas SCO " + sco + " · A2DP " + stereo + " · SCO seleccionable " + available + decoders;
            WatchExtras.profileStatus(text);
            WatchExtras.trace("v9 " + text.replace('\n', ' '));
        } catch (RuntimeException e) { WatchExtras.profileStatus("Salidas no accesibles"); }
    }

    private void close() {
        if (registered) context.unregisterReceiver(this);
        active = null;
    }
}
