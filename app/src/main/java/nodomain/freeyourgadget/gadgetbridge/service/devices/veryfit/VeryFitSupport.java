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

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import nodomain.freeyourgadget.gadgetbridge.GBApplication;
import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.database.DBHelper;
import nodomain.freeyourgadget.gadgetbridge.activities.SettingsActivity;
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventAppInfo;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventBatteryInfo;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventFindPhone;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventMusicControl;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventVersionInfo;
import nodomain.freeyourgadget.gadgetbridge.devices.miband.MiBandConst;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitCapabilities;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitFeature;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitWatchfaceFile;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDeviceApp;
import nodomain.freeyourgadget.gadgetbridge.model.ActivityUser;
import nodomain.freeyourgadget.gadgetbridge.model.Alarm;
import nodomain.freeyourgadget.gadgetbridge.model.CallSpec;
import nodomain.freeyourgadget.gadgetbridge.model.CannedMessagesSpec;
import nodomain.freeyourgadget.gadgetbridge.model.Contact;
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService;
import nodomain.freeyourgadget.gadgetbridge.model.MusicSpec;
import nodomain.freeyourgadget.gadgetbridge.model.MusicStateSpec;
import nodomain.freeyourgadget.gadgetbridge.model.WeatherSpec;
import nodomain.freeyourgadget.gadgetbridge.model.weather.Weather;
import nodomain.freeyourgadget.gadgetbridge.model.weather.WeatherMapper;
import nodomain.freeyourgadget.gadgetbridge.model.NotificationSpec;
import nodomain.freeyourgadget.gadgetbridge.service.btle.AbstractBTLESingleDeviceSupport;
import nodomain.freeyourgadget.gadgetbridge.service.btle.GattService;
import nodomain.freeyourgadget.gadgetbridge.service.btle.TransactionBuilder;
import nodomain.freeyourgadget.gadgetbridge.util.GB;
import nodomain.freeyourgadget.gadgetbridge.util.MediaManager;
import nodomain.freeyourgadget.gadgetbridge.util.preferences.DevicePrefs;
import nodomain.freeyourgadget.gadgetbridge.util.StringUtils;

/**
 * Connection handling for the VeryFit family.
 * <p>
 * Newer watches challenge the host on every connect and stay silent until they get the right
 * answer back, so the settings are only pushed once the feature tables have arrived. Older bands
 * answer neither the bind nor the feature queries, so the same flow just falls through to pushing
 * the settings straight away.
 */
public class VeryFitSupport extends AbstractBTLESingleDeviceSupport {
    private static final Logger LOG = LoggerFactory.getLogger(VeryFitSupport.class);

    private static final int TARGET_MTU = 247;
    private static final String PREF_BIND_AUTH = "veryfit_bind_auth";
    private static final int QUERY_TIMEOUT_MILLIS = 2000;
    private static final int LINK_EVENT_ECHO_LEN = 12;
    private static final int MIN_CHUNK_LEN = 20;
    private static final int WATCHFACE_SETTLE_MILLIS = 1000;

    private final VeryFitProtocol protocol = new VeryFitProtocol();
    private final VeryFitHealthSync healthSync = new VeryFitHealthSync(this);
    private final WatchTrial trial=new WatchTrial(this);
    final WatchExpand expand = new WatchExpand(this, trial);
    private final VeryFitWatchfaces watchfaces = new VeryFitWatchfaces();
    private final VeryFitFileUpload fileUpload = new VeryFitFileUpload(this);
    private final VeryFitAppIcons appIcons = new VeryFitAppIcons(this);
    private final VeryFitCannedReplies cannedReplies = new VeryFitCannedReplies(this);
    private final VeryFitCalls calls = new VeryFitCalls(this);

    private MediaManager mediaManager;
    private boolean musicOpen;
    private byte[] lastMusic;
    private byte[] lastBrightness;
    private int lastVolume = -1;
    private ByteArrayOutputStream pending;
    private int pendingLength;
    private byte[] pendingAuth;
    private volatile WatchHardwareProbe hardware;
    private byte[] features;
    private byte[] featuresExtra;
    private byte[] limits;
    private List<? extends Contact> pendingContacts;
    private final Map<Integer, Boolean> apps = new java.util.concurrent.ConcurrentHashMap<>();

    public VeryFitSupport() {
        super(LOG);
        addSupportedService(GattService.SERVICE_GAP.uuid);
        addSupportedService(GattService.SERVICE_GATT.uuid);
        addSupportedService(VeryFitConstants.UUID_SERVICE);
    }

    @Override
    public void setContext(final GBDevice device, final BluetoothAdapter adapter, final Context context) {
        super.setContext(device, adapter, context);
        mediaManager = new MediaManager(context);
    }

    @Override
    protected TransactionBuilder initializeDevice(@NonNull final TransactionBuilder builder) {
        closeHardware();
        if (watch5()) hardware = new WatchHardwareProbe();
        builder.setDeviceState(GBDevice.State.INITIALIZING);
        builder.requestMtu(TARGET_MTU);
        builder.notify(VeryFitConstants.UUID_CHARACTERISTIC_NOTIFY, true);

        pending = null;
        pendingAuth = null;
        if (healthSync.reset()) {
            GB.updateTransferNotification(null, "", false, 100, getContext());
        }
        WatchVoice.detach(this);
        expand.reset();
        trial.reset();
        if (watch5()) cannedReplies.reset();
        fileUpload.reset();
        pendingContacts = null;
        features = null;
        featuresExtra = null;
        apps.clear();
        appIcons.reset();
        session++;
        waHandler.post(()->{
            operation++;
            busyPhoto=logoChecked=registrySeen=quarantine=false;
            photoRegistry.clear();readyPhotoRegistry.clear();
            photoSlots = null;
            appliedRegistry = 0;
            photoQueue.clear();confirmedIcons.clear();
        });
        musicOpen = false;
        lastMusic = null;
        lastBrightness = null;
        lastVolume = -1;

        final byte[] storedAuth = getStoredAuth();
        if (storedAuth != null) {
            pendingAuth = storedAuth;
            write(builder, protocol.bindAuth(storedAuth));
        } else {
            write(builder, protocol.bindRequest());
        }

        // Older devices ignore both the bind and the queries, so give the answers a moment to
        // arrive and then carry on with whatever we learned.
        queryDevice(builder);
        builder.sleep(QUERY_TIMEOUT_MILLIS);
        builder.run(this::finishInitialization);
        return builder;
    }

    private void queryDevice(final TransactionBuilder builder) {
        write(builder, VeryFitProtocol.query(VeryFitConstants.QUERY_DEVICE));
        write(builder, VeryFitProtocol.query(VeryFitConstants.QUERY_ADDRESS));
        write(builder, VeryFitProtocol.query(VeryFitConstants.QUERY_FEATURES));
        write(builder, VeryFitProtocol.query(VeryFitConstants.QUERY_FEATURES_EXTRA));
        write(builder, VeryFitProtocol.query(VeryFitConstants.QUERY_FIRMWARE));
        write(builder, VeryFitProtocol.query(VeryFitConstants.QUERY_LIMITS));
        write(builder, VeryFitProtocol.query(VeryFitConstants.QUERY_BATTERY));
    }

    @Override
    public boolean useAutoConnect() {
        return true;
    }

    @Override
    public boolean getImplicitCallbackModify() {
        return true;
    }

    @Override
    public boolean getSendWriteRequestResponse() {
        return false;
    }

    @Override
    public boolean onCharacteristicChanged(final BluetoothGatt gatt,
                                           final BluetoothGattCharacteristic characteristic,
                                           final byte[] value) {
        if (super.onCharacteristicChanged(gatt, characteristic, value)) {
            return true;
        }
        if (!VeryFitConstants.UUID_CHARACTERISTIC_NOTIFY.equals(characteristic.getUuid())) {
            return false;
        }

        // The file channel runs beside the command packets and is put together by whoever asked
        // for it, not here.
        if (value.length > 0 && value[0] == VeryFitConstants.FILE_MARKER) {
            fileUpload.onPacket(value);
            return true;
        }

        final byte[] complete = reassemble(value);
        if (complete == null) {
            return true;
        }

        final VeryFitProtocol.Packet packet = protocol.parse(complete);
        if (packet.kind == VeryFitProtocol.Packet.Kind.SHORT) {
            handleShort(packet);
        } else if (packet.kind == VeryFitProtocol.Packet.Kind.FRAMED) {
            handleFramed(packet);
        }
        return true;
    }

    /**
     * Long frames arrive split across notifications, every piece marked but only the first one
     * carrying the header. Short packets can turn up between two pieces, so only a marked,
     * headerless notification counts as a continuation of what is being collected.
     */
    private byte[] reassemble(final byte[] value) {
        if (value.length == 0) {
            return value;
        }

        if (pending != null) {
            if (value[0] != VeryFitConstants.FRAME_MARKER) {
                return value;
            }
            if (!VeryFitProtocol.isFramed(value)) {
                pending.write(value, 1, value.length - 1);
                if (pending.size() < pendingLength) {
                    return null;
                }
                final byte[] complete = pending.toByteArray();
                pending = null;
                return complete;
            }
            LOG.warn("Dropping {} bytes of an unfinished frame", pending.size());
            pending = null;
        }

        if (!VeryFitProtocol.isFramed(value)) {
            return value;
        }
        pendingLength = ((value[6] & 0xff) | ((value[7] & 0xff) << 8)) + 3;
        if (value.length >= pendingLength) {
            return value;
        }
        pending = new ByteArrayOutputStream();
        pending.write(value, 0, value.length);
        return null;
    }

    private void handleFramed(final VeryFitProtocol.Packet packet) {
        if(packet.cmd==VeryFitConstants.FRAMED_NOTIFICATION){
            WatchExtras.trace("notification frame crc="+packet.crcValid+" sequence="+packet.sequence);
            return;
        }
        if (watch5() && packet.cmd == VeryFitConstants.FRAMED_CANNED_REPLIES) {
            // No documented read-back of individual slots. Do not infer acceptance from CRC.
            WatchExtras.trace("canned frame crc="+packet.crcValid+" length="+packet.payload.length);
            return;
        }
        if (packet.cmd == VeryFitConstants.FRAMED_ALARMS_QUERY) {
            handleAlarms(packet.payload);
            return;
        }
        if (packet.cmd == VeryFitConstants.FRAMED_APP_REGISTRY) {
            if(!watch5()||packet.crcValid)handleApps(packet.payload);
            return;
        }
        if (packet.cmd == VeryFitConstants.FRAMED_WATCHFACE_LIST) {
            final WatchHardwareProbe probe = hardware;
            if (probe != null) probe.info.inventory(packet.payload, packet.crcValid && !packet.incomplete);
            handleWatchfaces(packet.payload);
            // Publish only after the BLE thread has rebuilt the inventory used by trialRoom.
            if(packet.crcValid)trial.list(packet.payload);
            return;
        }
        if (packet.cmd == VeryFitConstants.FRAMED_WATCHFACE) {
            if(packet.crcValid)trial.result(packet.payload);
            handleWatchfaceOperation(packet.payload);
            return;
        }
        if (packet.cmd == VeryFitConstants.FRAMED_CONTACTS) {
            handleContacts(packet.payload);
            return;
        }
        if (packet.cmd == VeryFitConstants.FRAMED_HEALTH
                || packet.cmd == VeryFitConstants.FRAMED_HEALTH_TYPES) {
            healthSync.onPacket(packet.cmd, packet.payload);
            return;
        }
        LOG.debug("Unhandled framed packet cmd=0x{} crc={} payload={}",
                Integer.toHexString(packet.cmd), packet.crcValid, GB.hexdump(packet.payload));
    }

    private void handleShort(final VeryFitProtocol.Packet packet) {
        switch (packet.group) {
            case VeryFitConstants.GROUP_QUERY:
                handleQueryResponse(packet);
                break;
            case VeryFitConstants.GROUP_BIND:
                handleBind(packet);
                break;
            case VeryFitConstants.GROUP_LINK:
                handleLink(packet);
                break;
            default:
                LOG.debug("Unhandled packet {} {}", Integer.toHexString(packet.group),
                        Integer.toHexString(packet.key));
        }
    }

    private void handleQueryResponse(final VeryFitProtocol.Packet packet) {
        final WatchHardwareProbe probe = hardware;
        if (probe != null) {
            probe.info.observe(packet.key, packet.payload);
            if (packet.key == (VeryFitConstants.QUERY_DEVICE & 255)) return;
        }
        switch ((byte) packet.key) {
            case VeryFitConstants.QUERY_FEATURES:
                features = packet.payload;
                storeFeatures();
                break;
            case VeryFitConstants.QUERY_FEATURES_EXTRA:
                featuresExtra = packet.payload;
                storeFeatures();
                break;
            case VeryFitConstants.QUERY_BATTERY:
                handleBattery(packet.payload);
                break;
            case VeryFitConstants.QUERY_FIRMWARE:
                handleFirmware(packet.payload);
                break;
            case VeryFitConstants.QUERY_LIMITS:
                limits = packet.payload;
                storeFeatures();
                break;
            case VeryFitConstants.QUERY_ADDRESS:
                handleAddresses(packet.payload);
                break;
            case VeryFitConstants.QUERY_BRIGHTNESS:
                handleBrightness(packet.payload);
                break;
            case VeryFitConstants.QUERY_AUTO_WORKOUT:
                handleAutoWorkout(packet.payload);
                break;
            case VeryFitConstants.QUERY_APP_ICON:
                appIcons.onParameters(packet.payload);
                break;
            default:
                LOG.debug("Unhandled query response {}: {}", Integer.toHexString(packet.key),
                        GB.hexdump(packet.payload));
        }
    }

    /** Battery level, and the cell voltage in millivolts ahead of it. */
    private void handleBattery(final byte[] payload) {
        if (payload.length < 5) {
            return;
        }
        final GBDeviceEventBatteryInfo event = new GBDeviceEventBatteryInfo();
        event.level = payload[4] & 0xff;
        event.voltage = ((payload[1] & 0xff) | ((payload[2] & 0xff) << 8)) / 1000f;
        evaluateGBDeviceEvent(event);
    }

    /** The nine switches as the watch holds them, behind the status byte its answer starts with. */
    private void handleAutoWorkout(final byte[] payload) {
        if (payload.length < VeryFitConstants.AUTO_WORKOUT_SWITCHES + 1) {
            return;
        }
        LOG.info("Watch workout detection: {}",
                GB.hexdump(payload, 1, VeryFitConstants.AUTO_WORKOUT_SWITCHES));
    }

    /** What the watch settled on: it keeps its own values for the fields it does not like. */
    private void handleBrightness(final byte[] payload) {
        if (payload.length < 10) {
            return;
        }
        LOG.info("Watch brightness: level {}, night dimming {} from {}:{} to {}:{} at level {}",
                payload[0] & 0xff, payload[3] & 0xff, payload[4] & 0xff, payload[5] & 0xff,
                payload[6] & 0xff, payload[7] & 0xff, payload[8] & 0xff);
    }

    private void handleFirmware(final byte[] payload) {
        if (payload.length < 3) {
            return;
        }
        final GBDeviceEventVersionInfo event = new GBDeviceEventVersionInfo();
        event.fwVersion = String.format("%d.%d.%d", payload[0] & 0xff, payload[1] & 0xff, payload[2] & 0xff);
        evaluateGBDeviceEvent(event);
    }

    private void handleAddresses(final byte[] payload) {
        if (payload.length < 2 * VeryFitConstants.ADDRESS_LEN) {
            return;
        }
        final StringBuilder address = new StringBuilder();
        for (int i = VeryFitConstants.ADDRESS_LEN; i < 2 * VeryFitConstants.ADDRESS_LEN; i++) {
            address.append(String.format("%s%02X", address.length() == 0 ? "" : ":", payload[i] & 0xff));
        }
        LOG.info("Watch takes calls on {}", address);
        getDevicePrefs().getPreferences().edit()
                .putString(VeryFitCapabilities.PREF_CALL_ADDRESS, address.toString())
                .apply();
    }

    private void storeFeatures() {
        if (features == null || featuresExtra == null) {
            return;
        }
        final SharedPreferences.Editor editor =
                GBApplication.getDeviceSpecificSharedPrefs(getDevice().getAddress()).edit();
        editor.putString(VeryFitCapabilities.PREF_FEATURES, GB.hexdump(features));
        editor.putString(VeryFitCapabilities.PREF_FEATURES_EXTRA, GB.hexdump(featuresExtra));
        if (limits != null) {
            editor.putString(VeryFitCapabilities.PREF_LIMITS, GB.hexdump(limits));
        }
        editor.apply();

        final VeryFitCapabilities capabilities = getCapabilities();
        LOG.info("Device reports {} alarm slots, {} contact slots and features {}",
                capabilities.getAlarmSlots(), capabilities.getContactSlots(), capabilities.getFeatures());
    }

    private void finishInitialization() {
        applyAllSettings();
        setInitialized();
        if (watch5()) {
            trial.connected();
            if (android.os.Build.VERSION.SDK_INT >= 33) expand.connectedNow();
            WatchVoice.attach(this);
            WatchExtras.trace("connected canned configured=" + VeryFitCannedReplies.fromPrefs(getDevicePrefs()).size()
                    + " limit=" + VeryFitConstants.REPLY_SLOTS + " framed="
                    + getCapabilities().supports(VeryFitFeature.FRAMED_PROTOCOL));
        }
        if (getCapabilities().supports(VeryFitFeature.FRAMED_PROTOCOL)) {
            queryAlarms();
        }
        if (getCapabilities().supports(VeryFitFeature.FRAMED_PROTOCOL)) {
            queryApps();
            if(watch5()){
                int epoch=session;
                if(!WatchExtras.prefs(getContext()).contains("lastFaceInventory")){
                    waHandler.postDelayed(()->{
                        if(epoch==session && getDevice().isInitialized() && !fileUpload.isRunning())queryWatchfaces();
                    },5500);
                }
                for(int ms:new int[]{3200,7500,15000})waHandler.postDelayed(()->{
                    if(epoch==session && !registrySeen && getDevice().isInitialized()){
                        WatchExtras.trace("registry retry");
                        queryApps();
                    }
                },ms);
            }
        }
        if (getCapabilities().isKnown()) {
            queryBrightness();
            send("veryfit workout detection read",
                    VeryFitProtocol.query(VeryFitConstants.QUERY_AUTO_WORKOUT));
        }
        mediaManager.refresh();
        sendMusic();
    }

    private void handleBind(final VeryFitProtocol.Packet packet) {
        if (packet.key == VeryFitConstants.BIND_START) {
            handleBindChallenge(packet.payload);
            return;
        }
        if (packet.key != VeryFitConstants.BIND_AUTH && packet.key != VeryFitConstants.BIND_PLAIN_AUTH) {
            return;
        }

        final boolean accepted = packet.payload.length >= 1 && packet.payload[0] == 0x00;
        LOG.info("Bind {}", accepted ? "accepted" : "rejected");
        if (accepted) {
            if (pendingAuth != null) {
                storeAuth(pendingAuth);
                pendingAuth = null;
            }
            return;
        }

        // The watch was re-bound elsewhere; drop the stored credential and start over.
        clearAuth();
        pendingAuth = null;
        final TransactionBuilder builder = createTransactionBuilder("veryfit rebind");
        write(builder, protocol.bindRequest());
        builder.queue();
    }

    private void handleBindChallenge(final byte[] payload) {
        if (payload.length < 3 || payload[0] != 0x00) {
            LOG.warn("Unusable bind challenge {}", GB.hexdump(payload));
            return;
        }
        final int length = (payload[1] & 0xff) | ((payload[2] & 0xff) << 8);
        if (length < 12 || payload.length < 15) {
            LOG.warn("Bind challenge too short ({})", length);
            return;
        }

        pendingAuth = VeryFitConstants.bindResponse(Arrays.copyOfRange(payload, 3, 15));
        // Still INITIALIZING here, so this cannot go through performInitialized.
        final TransactionBuilder builder = createTransactionBuilder("veryfit bind");
        write(builder, protocol.bindAuth(pendingAuth));
        builder.queue();
    }

    private void handleLink(final VeryFitProtocol.Packet packet) {
        switch ((byte) packet.key) {
            case VeryFitConstants.LINK_EVENT:
                acknowledgeLinkEvent(packet.payload);
                if (packet.payload.length > 2
                        && packet.payload[0] == VeryFitConstants.LINK_EVENT_CHANGED
                        && packet.payload[2] == VeryFitConstants.LINK_EVENT_CHANGED_ALARMS
                        && getCapabilities().supports(VeryFitFeature.FRAMED_PROTOCOL)) {
                    queryAlarms();
                }
                break;
            case VeryFitConstants.LINK_MEDIA:
                handleMedia(packet.payload);
                break;
            case VeryFitConstants.LINK_FIND_PHONE:
                handleFindPhone(packet.payload);
                break;
            case VeryFitConstants.LINK_REPLY:
                cannedReplies.onPick(packet.payload);
                break;
            default:
                LOG.debug("Unhandled link event {}", Integer.toHexString(packet.key));
        }
    }

    /**
     * The watch's own slider reports a percentage rather than a direction, so anything but the
     * level it already has becomes a step in that direction.
     */
    private void handleMedia(final byte[] payload) {
        if (payload.length < 2) {
            return;
        }

        if (watch5() && WatchVoice.media(this, payload[0], payload[1] & 0xff)) return;
        android.util.Log.i("W5Check","media "+payload[0]);
        if (getDevice().getType() == nodomain.freeyourgadget.gadgetbridge.model.DeviceType.REALME_WATCH_5 && WatchExtras.control(getContext(), payload[0])) return;
        final GBDeviceEventMusicControl event = new GBDeviceEventMusicControl();
        switch (payload[0]) {
            case VeryFitConstants.MEDIA_PLAY:
                event.event = GBDeviceEventMusicControl.Event.PLAY;
                break;
            case VeryFitConstants.MEDIA_PAUSE:
                event.event = GBDeviceEventMusicControl.Event.PAUSE;
                break;
            case VeryFitConstants.MEDIA_PREVIOUS:
                event.event = GBDeviceEventMusicControl.Event.PREVIOUS;
                break;
            case VeryFitConstants.MEDIA_NEXT:
                event.event = GBDeviceEventMusicControl.Event.NEXT;
                break;
            case VeryFitConstants.MEDIA_VOLUME:
                final int requested = payload[1] & 0xff;
                if (requested == mediaManager.getPhoneVolume()) {
                    return;
                }
                event.event = requested > mediaManager.getPhoneVolume()
                        ? GBDeviceEventMusicControl.Event.VOLUMEUP
                        : GBDeviceEventMusicControl.Event.VOLUMEDOWN;
                break;
            default:
                LOG.debug("Unhandled media event {}", GB.hexdump(payload));
                return;
        }
        evaluateGBDeviceEvent(event);
    }

    /** Sent as a start/stop pair, one pair per press of the watch's find-my-phone button. */
    private final Runnable stopSearch = () -> {
        GBDeviceEventFindPhone e=new GBDeviceEventFindPhone();e.event=GBDeviceEventFindPhone.Event.STOP;evaluateGBDeviceEvent(e);
    };
    private void handleFindPhone(final byte[] payload) {
        android.util.Log.i("W5Check","find");
        final boolean stop = payload.length > 0 && payload[0] == VeryFitConstants.LINK_FIND_PHONE_STOP;
        final GBDeviceEventFindPhone event = new GBDeviceEventFindPhone();
        waHandler.removeCallbacks(stopSearch);
        if(!stop)waHandler.postDelayed(stopSearch,60000);
        event.event = stop ? GBDeviceEventFindPhone.Event.STOP : GBDeviceEventFindPhone.Event.START;
        evaluateGBDeviceEvent(event);
    }

    /**
     * The list of apps the watch keeps a notification switch for. Its own settings screen is what
     * turns them off, and it says so here rather than anywhere else, so what it reports wins.
     */
    private void handleApps(final byte[] payload) {
        final Map<Integer, Boolean> snapshot = WatchPhotoSlots.parse(payload);
        if (snapshot == null) return;
        final int epoch = session;
        final long read = registryReads.incrementAndGet();
        apps.clear();
        apps.putAll(snapshot);
        if (watch5()) waHandler.post(() -> {
            if (epoch != session || read <= appliedRegistry) return;
            appliedRegistry = read;
            WatchExtras.trace("registry fields=" + (payload[0] & 255) + "," + (payload[1] & 255)
                    + " entries=" + snapshot.size());
            registryChanged(snapshot);
        });
        LOG.info("Watch holds {} notification apps, {} of them still pending", apps.size(),
                Collections.frequency(apps.values(), Boolean.FALSE));
    }

    private void handleWatchfaces(final byte[] payload) {
        final List<GBDeviceApp> faces = watchfaces.parse(payload);
        if (faces.isEmpty()) {
            return;
        }
        final GBDeviceEventAppInfo event = new GBDeviceEventAppInfo();
        event.apps = faces.toArray(new GBDeviceApp[0]);
        evaluateGBDeviceEvent(event);
    }

    /** The watch has its own alarm UI, so what it reports wins over what we last pushed. */
    private void handleAlarms(final byte[] payload) {
        LOG.info("Watch alarms: {}", VeryFitProtocol.describeAlarms(payload));

        int updated = 0;
        for (final nodomain.freeyourgadget.gadgetbridge.entities.Alarm alarm
                : DBHelper.getAlarms(getDevice())) {
            final int offset = 2 + alarm.getPosition() * VeryFitConstants.ALARM_RECORD_LEN;
            if (offset + VeryFitConstants.ALARM_RECORD_LEN > payload.length) {
                continue;
            }

            final boolean unused = payload[offset + 1] != VeryFitConstants.ALARM_IN_USE;
            final int repeat = payload[offset + 5] & 0xff;
            final boolean enabled = !unused && (repeat & 1) != 0;
            final int repetition = (repeat >> 1) & 0x7f;
            final int hour = payload[offset + 3] & 0xff;
            final int minute = payload[offset + 4] & 0xff;
            final String title = new String(payload, offset + 10, VeryFitConstants.ALARM_NAME_LEN,
                    StandardCharsets.UTF_8).split("\u0000", 2)[0];

            if (alarm.getUnused() == unused && alarm.getEnabled() == enabled
                    && alarm.getHour() == hour && alarm.getMinute() == minute
                    && alarm.getRepetition() == repetition) {
                continue;
            }

            LOG.debug("Alarm {} was unused={} on={} {}:{} repeat={}, watch says unused={} on={} {}:{} repeat={}",
                    alarm.getPosition(), alarm.getUnused(), alarm.getEnabled(), alarm.getHour(),
                    alarm.getMinute(), alarm.getRepetition(), unused, enabled, hour, minute, repetition);

            alarm.setUnused(unused);
            alarm.setEnabled(enabled);
            alarm.setHour(hour);
            alarm.setMinute(minute);
            alarm.setRepetition(repetition);
            if (!title.isEmpty()) {
                alarm.setTitle(title);
            }
            DBHelper.store(alarm);
            updated++;
        }

        if (updated > 0) {
            LOG.info("Took {} alarm changes from the watch", updated);
            LocalBroadcastManager.getInstance(getContext())
                    .sendBroadcast(new Intent(DeviceService.ACTION_SAVE_ALARMS));
        }
    }

    /** The watch wants the event echoed back without the device address it appends. */
    private void acknowledgeLinkEvent(final byte[] payload) {
        final byte[] echo = Arrays.copyOf(payload, Math.min(payload.length, LINK_EVENT_ECHO_LEN));
        final TransactionBuilder builder = createTransactionBuilder("veryfit link event");
        write(builder, VeryFitProtocol.command(VeryFitConstants.GROUP_LINK, VeryFitConstants.LINK_EVENT, echo));
        builder.queue();
    }

    private void setInitialized() {
        if (getDevice().getState() == GBDevice.State.INITIALIZED) {
            return;
        }
        getDevice().setState(GBDevice.State.INITIALIZED);
        getDevice().sendDeviceUpdateIntent(getContext());
    }

    private void applyAllSettings() {
        final VeryFitCapabilities capabilities = getCapabilities();
        final DevicePrefs prefs = getDevicePrefs();
        final TransactionBuilder builder = createTransactionBuilder("veryfit settings");

        write(builder, VeryFitSettings.hostOs());
        write(builder, VeryFitSettings.time(capabilities));
        // Preserve existing health, display and reminder settings at reconnect.
        if (getDevice().getType() == nodomain.freeyourgadget.gadgetbridge.model.DeviceType.REALME_WATCH_5) {
            write(builder, VeryFitSettings.music());
            write(builder, VeryFitSettings.findPhone(prefs));
            builder.queue();
            return;
        }
        write(builder, VeryFitSettings.user(capabilities));
        write(builder, VeryFitSettings.units(prefs));
        write(builder, VeryFitSettings.stepGoal(capabilities));
        write(builder, VeryFitSettings.findPhone(prefs));
        write(builder, VeryFitSettings.heartRate(prefs));
        if (capabilities.isKnown()) {
            write(builder, VeryFitSettings.music());
            write(builder, VeryFitSettings.wristWake(prefs));
            write(builder, VeryFitSettings.autoWorkout(prefs));
            lastBrightness = VeryFitSettings.brightness(prefs);
            write(builder, lastBrightness);
            write(builder, VeryFitSettings.inactivity(prefs));
            write(builder, VeryFitSettings.hydration(prefs));
        }
        if (capabilities.supports(VeryFitFeature.FRAMED_PROTOCOL)) {
            write(builder, VeryFitSettings.cycle(prefs));
            write(builder, VeryFitSettings.cycleReminder(prefs));
        }
        builder.queue();
    }

    @Override
    public void onSendConfiguration(final String config) {
        final VeryFitCapabilities capabilities = getCapabilities();
        final DevicePrefs prefs = getDevicePrefs();
        final byte[] command;

        switch (config) {
            case ActivityUser.PREF_USER_HEIGHT_CM:
            case ActivityUser.PREF_USER_WEIGHT_KG:
            case ActivityUser.PREF_USER_GENDER:
            case ActivityUser.PREF_USER_DATE_OF_BIRTH:
                command = VeryFitSettings.user(capabilities);
                break;
            case ActivityUser.PREF_USER_STEPS_GOAL:
                command = VeryFitSettings.stepGoal(capabilities);
                break;
            case SettingsActivity.PREF_UNIT_DISTANCE:
            case SettingsActivity.PREF_UNIT_WEIGHT:
            case SettingsActivity.PREF_UNIT_TEMPERATURE:
            case DeviceSettingsPreferenceConst.PREF_TIMEFORMAT:
            case DeviceSettingsPreferenceConst.PREF_LANGUAGE:
                command = VeryFitSettings.units(prefs);
                break;
            case DeviceSettingsPreferenceConst.PREF_FIND_PHONE:
                command = VeryFitSettings.findPhone(prefs);
                break;
            case DeviceSettingsPreferenceConst.PREF_UPLOAD_NOTIFICATIONS_APP_ICON:
                sendAppIcons();
                return;
            case VeryFitConstants.PREF_CALLS_PAIR:
                calls.pair(prefs.getString(VeryFitCapabilities.PREF_CALL_ADDRESS, null));
                return;
            case VeryFitConstants.PREF_CALLS_UNPAIR:
                calls.unpair(prefs.getString(VeryFitCapabilities.PREF_CALL_ADDRESS, null));
                return;
            case VeryFitConstants.PREF_CYCLE_ENABLED:
            case VeryFitConstants.PREF_CYCLE_PERIOD_DAYS:
            case VeryFitConstants.PREF_CYCLE_LENGTH_DAYS:
            case VeryFitConstants.PREF_CYCLE_LAST_PERIOD:
            case VeryFitConstants.PREF_CYCLE_REMINDER:
                sendCycle();
                return;
            case DeviceSettingsPreferenceConst.PREF_WORKOUT_DETECTION_CATEGORIES:
            case DeviceSettingsPreferenceConst.PREF_WORKOUT_AUTO_PAUSE:
            case DeviceSettingsPreferenceConst.PREF_WORKOUT_AUTO_END:
                sendAutoWorkout();
                return;
            case DeviceSettingsPreferenceConst.PREF_LIFTWRIST_NOSHED:
                command = VeryFitSettings.wristWake(prefs);
                break;
            case DeviceSettingsPreferenceConst.PREF_SCREEN_BRIGHTNESS:
            case MiBandConst.PREF_NIGHT_MODE:
            case MiBandConst.PREF_NIGHT_MODE_START:
            case MiBandConst.PREF_NIGHT_MODE_END:
                sendBrightness();
                return;
            case DeviceSettingsPreferenceConst.PREF_INACTIVITY_ENABLE:
            case DeviceSettingsPreferenceConst.PREF_INACTIVITY_START:
            case DeviceSettingsPreferenceConst.PREF_INACTIVITY_END:
            case DeviceSettingsPreferenceConst.PREF_INACTIVITY_THRESHOLD:
            case DeviceSettingsPreferenceConst.PREF_INACTIVITY_MO:
            case DeviceSettingsPreferenceConst.PREF_INACTIVITY_TU:
            case DeviceSettingsPreferenceConst.PREF_INACTIVITY_WE:
            case DeviceSettingsPreferenceConst.PREF_INACTIVITY_TH:
            case DeviceSettingsPreferenceConst.PREF_INACTIVITY_FR:
            case DeviceSettingsPreferenceConst.PREF_INACTIVITY_SA:
            case DeviceSettingsPreferenceConst.PREF_INACTIVITY_SU:
                command = VeryFitSettings.inactivity(prefs);
                break;
            case DeviceSettingsPreferenceConst.PREF_HYDRATION_SWITCH:
            case DeviceSettingsPreferenceConst.PREF_HYDRATION_PERIOD:
            case DeviceSettingsPreferenceConst.PREF_HYDRATION_REMINDER_START:
            case DeviceSettingsPreferenceConst.PREF_HYDRATION_REMINDER_END:
                command = VeryFitSettings.hydration(prefs);
                break;
            case DeviceSettingsPreferenceConst.PREF_AUTOHEARTRATE_SWITCH:
            case DeviceSettingsPreferenceConst.PREF_AUTOHEARTRATE_START:
            case DeviceSettingsPreferenceConst.PREF_AUTOHEARTRATE_END:
                command = VeryFitSettings.heartRate(prefs);
                break;
            default:
                LOG.debug("Unhandled configuration {}", config);
                return;
        }

        send("veryfit " + config, command);
    }

    @Override
    public void onSendWeather() {
        final WeatherSpec spec = Weather.getWeatherSpec();
        if (spec == null || !getCapabilities().supports(VeryFitFeature.FRAMED_PROTOCOL)) {
            return;
        }

        LOG.debug("Weather for {} at {}: condition {}, {} K, today {}/{} K",
                spec.getLocation(), spec.getTimestamp(), spec.getCurrentConditionCode(),
                spec.getCurrentTemp(), spec.getTodayMaxTemp(), spec.getTodayMinTemp());
        for (int i = 0; i < spec.getForecasts().size() && i < 5; i++) {
            final WeatherSpec.Daily day = spec.getForecasts().get(i);
            LOG.debug("Weather day {}: condition {} -> {}, {}/{} K", i, day.getConditionCode(),
                    WeatherMapper.mapToVeryFitCondition(day.getConditionCode()),
                    day.getMaxTemp(), day.getMinTemp());
        }

        try {
            android.util.Log.i("W5Check","weather");
            final TransactionBuilder builder = performInitialized("veryfit weather");
            write(builder, VeryFitProtocol.setting(VeryFitConstants.SETTING_WEATHER,
                    VeryFitConstants.ON, (byte) 0, (byte) 0, (byte) 0));
            write(builder, protocol.framed(VeryFitConstants.FRAMED_WEATHER,
                    VeryFitProtocol.weather(spec)));
            builder.queue();
        } catch (final IOException e) {
            LOG.error("Failed to send the weather", e);
        }
    }

    @Override
    public void onFetchRecordedData(final int dataTypes) {
        if (!getCapabilities().supports(VeryFitFeature.FRAMED_PROTOCOL) || healthSync.isRunning()) {
            return;
        }

        GB.updateTransferNotification(getContext().getString(R.string.busy_task_fetch_activity_data),
                "", true, 0, getContext());
        getDevice().setBusyTask(R.string.busy_task_fetch_activity_data, getContext());
        getDevice().sendDeviceUpdateIntent(getContext());
        healthSync.start();
    }

    /** Nothing else runs while a round is in flight, so the device is free again once it ends. */
    void onHealthSyncFinished() {
        GB.signalActivityDataFinish(getDevice());
        GB.updateTransferNotification(null, "", false, 100, getContext());
        if (getDevice().isBusy()) {
            getDevice().unsetBusyTask();
            getDevice().sendDeviceUpdateIntent(getContext());
        }
    }

    void sendFramed(final String task, final int cmd, final byte[] payload) {
        send(task, protocol.framed(cmd, payload));
    }

    @Override
    public void onFindDevice(final boolean start) {
        // The vendor app only ever sends the start; the alert otherwise ends on the watch itself.
        final byte selector = start
                ? VeryFitConstants.APP_FIND_DEVICE_START : VeryFitConstants.APP_FIND_DEVICE_STOP;
        send("veryfit find device", VeryFitProtocol.command(VeryFitConstants.GROUP_APP,
                VeryFitConstants.APP_FIND_DEVICE, selector, (byte) 0, (byte) 0, (byte) 0));
    }

    @Override
    public void onSetAlarms(final ArrayList<? extends Alarm> alarms) {
        send("veryfit alarms", protocol.framed(VeryFitConstants.FRAMED_ALARMS,
                VeryFitProtocol.alarms(alarms)));
        queryAlarms();
    }

    @Override
    public void onAppInfoReq() {
        queryWatchfaces();
    }

    /**
     * A face goes out over the file channel under a name of the watch's own making, and the watch
     * shows it as soon as it has it.
     */
    @Override
    public void onInstallApp(final Uri uri, @NonNull final Bundle options) {
        if (trial.busy() || fileUpload.isRunning() || appIcons.isRunning()) {
            LOG.warn("A watchface is already on its way");
            return;
        }

        final VeryFitWatchfaceFile face = new VeryFitWatchfaceFile(uri, getContext());
        if (!face.isValid()) {
            LOG.warn("{} is not a watchface", uri);
            return;
        }

        final String file = watchfaces.nextFile();
        if (file == null) {
            LOG.warn("The watch has not said which faces it holds yet");
            queryWatchfaces();
            return;
        }
        if (!watchfaces.hasRoom(face.getOriginalSize())) {
            LOG.warn("No room left on the watch for {} bytes", face.getOriginalSize());
            return;
        }

        getDevice().setBusyTask(R.string.uploading_watchface, getContext());
        getDevice().sendDeviceUpdateIntent(getContext());
        fileUpload.start(file + VeryFitConstants.WATCHFACE_PACKED_SUFFIX, face.getPacked(),
                face.getOriginalSize());
    }

    /** The watch shows a face it has just taken, so the list is read back to see which one. */
    void onFileUploadFinished(final boolean success) {
        if (appIcons.isRunning()) {
            appIcons.onUploaded(success);
            return;
        }

        trial.sent(success);
        LOG.info("Watchface upload {}", success ? "done" : "failed");
        try {
            final TransactionBuilder builder = performInitialized("veryfit file done");
            builder.setProgress(success ? R.string.uploadwatchfaceoperation_complete
                    : R.string.uploadwatchfaceoperation_failed, false, 100);
            if (success) {
                // It takes the watch about a second to put the face away and start showing it.
                builder.sleep(WATCHFACE_SETTLE_MILLIS);
                write(builder, protocol.framed(VeryFitConstants.FRAMED_WATCHFACE_LIST, new byte[0]));
            }
            builder.queue();
        } catch (final IOException e) {
            LOG.error("Failed to close the upload", e);
        }

        if (getDevice().isBusy()) {
            getDevice().unsetBusyTask();
            getDevice().sendDeviceUpdateIntent(getContext());
        }
    }

    /** File channel packets are a stream of their own, so they go out as they are. */
    void sendFile(final String task, final List<byte[]> packets, final int percent, final int label) {
        try {
            final TransactionBuilder builder = performInitialized(task);
            builder.setProgress(label, true, percent);
            for (final byte[] packet : packets) {
                builder.write(VeryFitConstants.UUID_CHARACTERISTIC_WRITE, packet);
            }
            builder.queue();
        } catch (final IOException e) {

            LOG.error("Failed to run {}", task, e);
        }
    }

    /**
     * The watch answers this for an app it holds a switch for, so one it has never heard of is
     * registered first — the same registration a notification from it would have made.
     */
    void queryAppIcon(final int appId) {
        queryAppIcon(appId, false);
    }

    void queryAppIcon(final int appId, boolean overwrite) {
        if (!overwrite && !apps.containsKey(appId)) {
            apps.put(appId, true);
            sendFramed("veryfit app register", VeryFitConstants.FRAMED_APP_REGISTRY,
                    VeryFitProtocol.appRegistry(VeryFitConstants.REGISTRY_ADD, appId));
        }
        send("veryfit app icon read", VeryFitProtocol.appIcon(appId));
    }

    void sendAppIcon(final byte[] picture) {
        fileUpload.start(VeryFitConstants.ICON_FILE, picture, VeryFitConstants.FILE_ICON_TYPE,
                R.string.notifications_app_icon_upload);
    }

    void onAppIconsFinished() {
        try {
            final TransactionBuilder builder = performInitialized("veryfit app icons done");
            builder.setProgress(R.string.notifications_app_icon_upload, false, 100);
            builder.queue();
        } catch (final IOException e) {
            LOG.error("Failed to close the icon upload", e);
        }
    }

    /** The settings screen keeps what was ticked, and the button asks for it to be sent. */
    private void sendAppIcons() {
        if (trial.busy() || fileUpload.isRunning() || appIcons.isRunning()) {
            LOG.warn("A file is already on its way");
            return;
        }
        appIcons.upload(getDevicePrefs().getStringSet(
                DeviceSettingsPreferenceConst.PREF_UPLOAD_NOTIFICATIONS_APP_ICON,
                Collections.emptySet()));
    }

    int getFileChunkLen() {
        return Math.min(VeryFitConstants.FILE_CHUNK_LEN, getMTU() - 6);
    }

    @Override
    public void onAppStart(final UUID uuid, final boolean start) {
        if (!start) {
            return;
        }
        operateWatchface("veryfit watchface", VeryFitConstants.WATCHFACE_SELECT, uuid);
    }

    /** A face is deleted by the name it is stored under, which only the list knows. */
    @Override
    public void onAppDelete(final UUID uuid) {
        operateWatchface("veryfit watchface delete", VeryFitConstants.WATCHFACE_DELETE, uuid);
    }

    private void operateWatchface(final String task, final byte operate, final UUID uuid) {
        if(trial.busy())return;
        final String file = watchfaces.fileOf(uuid);
        if (file == null) {
            LOG.warn("No watchface known as {}", uuid);
            return;
        }
        send(task, protocol.framed(VeryFitConstants.FRAMED_WATCHFACE,
                VeryFitProtocol.watchface(operate, file)));
    }

    /** The watch only echoes what it was asked to do, so the list is what shows the result. */
    private void handleWatchfaceOperation(final byte[] payload) {
        if (payload.length < 2) {
            return;
        }
        if (payload[0] != VeryFitConstants.WATCHFACE_OK) {
            LOG.warn("Watch refused a watchface operation: {}", GB.hexdump(payload));
            return;
        }
        if (payload[1] == VeryFitConstants.WATCHFACE_SELECT
                || payload[1] == VeryFitConstants.WATCHFACE_DELETE) {
            queryWatchfaces();
        }
    }

    boolean findPhoneEnabled() {
        return !"off".equals(getDevicePrefs().getString(DeviceSettingsPreferenceConst.PREF_FIND_PHONE, "off"));
    }
    boolean trialReady(){
        return watch5() && getDevice().isInitialized() && !getDevice().isBusy() &&
               !fileUpload.isRunning() && !appIcons.isRunning() && !busyPhoto && !quarantine;
    }
    boolean trialRoom(int size){
        return trial.copyName().equals(watchfaces.nextFile()) && watchfaces.hasRoom(size);
    }
    void trialSend(byte[] data,int size){
        getDevice().setBusyTask(R.string.uploading_watchface,getContext());
        getDevice().sendDeviceUpdateIntent(getContext());
        fileUpload.start(trial.copyName()+VeryFitConstants.WATCHFACE_PACKED_SUFFIX,data,size);
    }
    void trialSelect(){
        send("trial restore",protocol.framed(VeryFitConstants.FRAMED_WATCHFACE,
            VeryFitProtocol.watchface(VeryFitConstants.WATCHFACE_SELECT,trial.original)));
    }
    void trialDelete(){
        send("trial remove",protocol.framed(VeryFitConstants.FRAMED_WATCHFACE,
            VeryFitProtocol.watchface(VeryFitConstants.WATCHFACE_DELETE,trial.copyName())));
    }
    void queryWatchfaces() {
        send("veryfit watchface list",
                protocol.framed(VeryFitConstants.FRAMED_WATCHFACE_LIST, new byte[0]));
    }

    /** The slider fires once per step, and neighbouring steps round onto the same level. */
    private void sendBrightness() {
        final byte[] command = VeryFitSettings.brightness(getDevicePrefs());
        if (Arrays.equals(command, lastBrightness)) {
            return;
        }
        lastBrightness = command;
        send("veryfit brightness", command);
        queryBrightness();
    }

    private void sendAutoWorkout() {
        send("veryfit workout detection", VeryFitSettings.autoWorkout(getDevicePrefs()));
        send("veryfit workout detection read",
                VeryFitProtocol.query(VeryFitConstants.QUERY_AUTO_WORKOUT));
    }

    /**
     * The settings, the reminder, and the period they describe as the watch's history, which is
     * what the vendor sends on every edit. A cycle that is switched off has no history to give.
     */
    private void sendCycle() {
        final DevicePrefs prefs = getDevicePrefs();
        send("veryfit cycle", VeryFitSettings.cycle(prefs));
        send("veryfit cycle reminder", VeryFitSettings.cycleReminder(prefs));
        if (prefs.getBoolean(VeryFitConstants.PREF_CYCLE_ENABLED, false)) {
            sendFramed("veryfit cycle history", VeryFitConstants.FRAMED_CYCLE_HISTORY,
                    VeryFitProtocol.cycleHistory(VeryFitSettings.cycleLastPeriod(prefs),
                            VeryFitSettings.cyclePeriodDays(prefs), VeryFitSettings.cycleLengthDays(prefs)));
        }
    }

    /** The vendor reads this one straight back after every write, and so do we. */
    private void queryBrightness() {
        send("veryfit brightness read", VeryFitProtocol.query(VeryFitConstants.QUERY_BRIGHTNESS));
    }

    private void queryApps() {
        sendFramed("veryfit app list", VeryFitConstants.FRAMED_APP_REGISTRY,
                VeryFitProtocol.appRegistry(VeryFitConstants.REGISTRY_LIST));
    }

    /** Reads the list straight back, which is the only way to see whether the watch took it. */
    private void queryAlarms() {
        send("veryfit alarm list", protocol.framed(VeryFitConstants.FRAMED_ALARMS_QUERY,
                new byte[]{0x00}));
    }

    @Override
    public void onSetMusicInfo(final MusicSpec musicSpec) {
        if (mediaManager.onSetMusicInfo(musicSpec)) {
            sendMusic();
        }
    }

    @Override
    public void onSetMusicState(final MusicStateSpec stateSpec) {
        if (mediaManager.onSetMusicState(stateSpec)) {
            sendMusic();
        }
    }

    /** Every change is announced twice, and the watch is told about it once. */
    @Override
    public void onSetPhoneVolume(final float volume) {
        if (WatchVoice.controls(this)) return;
        if (watchVolume() == lastVolume) {
            return;
        }
        lastVolume = watchVolume();
        send("veryfit volume", VeryFitSettings.volume(lastVolume));
    }

    /** The watch only listens once the screen has been opened, and stops when it is closed. */
    private void sendMusic() {
        if (WatchVoice.controls(this)) return;
        if (!getCapabilities().supports(VeryFitFeature.FRAMED_PROTOCOL)) {
            return;
        }

        final MusicSpec spec = mediaManager.getBufferMusicSpec();
        final MusicStateSpec state = mediaManager.getBufferMusicStateSpec();
        writeMusic(spec, state, watchVolume());
    }

    void voiceMusic(String label, int seconds, int position, boolean playing, int gain) {
        MusicSpec spec = new MusicSpec();
        spec.setTrack(label);
        spec.setArtist("Audio v9");
        spec.setDuration(seconds);
        MusicStateSpec state = new MusicStateSpec();
        state.setState((byte) (playing ? MusicStateSpec.STATE_PLAYING : MusicStateSpec.STATE_PAUSED));
        state.setPosition(position);
        writeMusic(spec, state, Math.round(gain * VeryFitConstants.MUSIC_VOLUME_STEPS / 100f));
    }

    void restoreMusic() {
        lastMusic = null;
        sendMusic();
    }

    private void writeMusic(MusicSpec spec, MusicStateSpec state, int volume) {
        final boolean playing = spec != null && state != null;

        // The track and its state arrive as two separate updates, which often say the same thing.
        final byte[] info = VeryFitProtocol.musicInfo(spec, state, volume);
        if (Arrays.equals(info, lastMusic)) {
            return;
        }
        lastMusic = info;

        try {
            final TransactionBuilder builder = performInitialized("veryfit music");
            if (playing != musicOpen) {
                musicOpen = playing;
                write(builder, VeryFitProtocol.command(VeryFitConstants.GROUP_APP,
                        VeryFitConstants.APP_MUSIC,
                        playing ? VeryFitConstants.APP_MUSIC_START : VeryFitConstants.APP_MUSIC_STOP,
                        (byte) 0, (byte) 0, (byte) 0));
            }
            write(builder, protocol.framed(VeryFitConstants.FRAMED_MUSIC, info));
            builder.queue();
        } catch (final IOException e) {
            LOG.error("Failed to send music info", e);
        }
    }

    private int watchVolume() {
        return Math.round(mediaManager.getPhoneVolume() * VeryFitConstants.MUSIC_VOLUME_STEPS / 100f);
    }

    @Override
    public void onSetTime() {
        send("veryfit set time", VeryFitSettings.time(getCapabilities()));
    }

    private final android.os.Handler waHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.Map<String, Integer> recent = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<>());
    private long nextPage;
    private final java.util.WeakHashMap<android.graphics.Bitmap,Integer> confirmedIcons=new java.util.WeakHashMap<>();
    private final WatchPhotoQueue photoQueue = new WatchPhotoQueue();
    private boolean busyPhoto, logoChecked, registrySeen, quarantine;
    private WatchPhotoSlots photoSlots;
    private final java.util.concurrent.atomic.AtomicLong registryReads = new java.util.concurrent.atomic.AtomicLong();
    private long appliedRegistry;
    private int operation;
    private volatile int session;
    private final Set<Integer> readyPhotoRegistry = new HashSet<>();
    private final Set<Integer> photoRegistry = new HashSet<>();


    boolean watch5() {
        return getDevice().getType()==nodomain.freeyourgadget.gadgetbridge.model.DeviceType.REALME_WATCH_5;
    }

    // Only this readback (never the optimistic registration map) can make a slot eligible.
    private void registryChanged(final Map<Integer,Boolean> snapshot) {
        if(!watch5())return;
        registrySeen=true;
        photoRegistry.clear();
        photoRegistry.addAll(snapshot.keySet());
        readyPhotoRegistry.clear();
        for(Map.Entry<Integer,Boolean> entry:snapshot.entrySet())if(Boolean.TRUE.equals(entry.getValue()))readyPhotoRegistry.add(entry.getKey());
        String name=getContext().getPackageName();
        int logo=appId(name);
        WatchExtras.trace("registry logo="+snapshot.get(logo)+" sun="+snapshot.get(WatchSlots.id(0))+
                " mountain="+snapshot.get(WatchSlots.id(1))+" count="+snapshot.size());
        WatchExtras.prefs(getContext()).edit().putInt("registry7",snapshot.size()).apply();
        readPhotoSlots();
        if (logoChecked || snapshot.size() >= WatchPhotoSlots.MAX_LIST) return;
        logoChecked = true;
        if(Boolean.TRUE.equals(snapshot.get(logo)) && WatchExtras.prefs(getContext()).getBoolean("v5Logo",false))return;
        waHandler.postDelayed(()->{
            if(!getDevice().isInitialized()||trial.busy()||busyPhoto||fileUpload.isRunning()||appIcons.isRunning()||quarantine)return;
            final int epoch=session;
            if(appIcons.special(name,null,ok->waHandler.post(()->{
                if(epoch!=session)return;
                if(ok){
                    WatchExtras.prefs(getContext()).edit().putBoolean("v5Logo",true).apply();
                    queryApps();
                }
            }))){
                WatchExtras.trace("logo requested");
                waHandler.postDelayed(()->{
                    if(epoch==session && appIcons.isRunning() && !fileUpload.isRunning() && !busyPhoto
                        && !WatchExtras.prefs(getContext()).getBoolean("v5Logo",false))appIcons.reset();
                },10000);
            }
        },1500);
    }

    private Set<Integer> protectedApps() {
        Set<Integer> ids = new HashSet<>();
        ids.add(appId(getContext().getPackageName()));
        ids.add(appId("com.whatsapp"));
        ids.add(appId("com.whatsapp.w4b"));
        for (String pkg : getDevicePrefs().getStringSet(DeviceSettingsPreferenceConst.PREF_UPLOAD_NOTIFICATIONS_APP_ICON,
                Collections.emptySet())) ids.add(appId(pkg));
        return ids;
    }

    private void readPhotoSlots() {
        String address = getDevice().getAddress();
        if (address == null || address.isEmpty()) return;
        String scope = "pins7." + address;
        SharedPreferences prefs = WatchExtras.prefs(getContext());
        if (photoSlots == null) {
            String saved = prefs.getString(scope + ".ready95", null);
            photoSlots = new WatchPhotoSlots(saved, prefs.getInt(scope + ".cursor", WatchSlots.FIRST),
                    prefs.getStringSet(scope, Collections.emptySet()), readyPhotoRegistry, protectedApps());
            if (saved == null || !saved.equals(photoSlots.save())) savePhotoSlots();
            WatchExtras.trace("photo pool owned=" + photoSlots.size() + " registered=" + photoRegistry.size());
        } else if (photoSlots.reconcile(photoRegistry, protectedApps())) {
            savePhotoSlots();
        }
        confirmedIcons.values().removeIf(id -> !readyPhotoRegistry.contains(id) || !photoSlots.owns(id));
    }

    // Commit before any notice is queued. An uncommitted upload can never be a live binding.
    private boolean savePhotoSlots() {
        String scope = "pins7." + getDevice().getAddress();
        boolean saved = WatchExtras.prefs(getContext()).edit()
                .putString(scope + ".ready95", photoSlots.save())
                .putInt(scope + ".cursor", photoSlots.cursor()).commit();
        if (!saved) {
            quarantine = true;
            WatchExtras.trace("photo pool storage error");
        }
        return saved;
    }

    private boolean touchPhoto(int icon) {
        return photoSlots != null && !quarantine && readyPhotoRegistry.contains(icon)
                && !protectedApps().contains(icon) && photoSlots.touch(icon) && savePhotoSlots();
    }

    private void drainPhotos(){
        if(busyPhoto || photoQueue.isEmpty())return;
        if(trial.busy()){waHandler.postDelayed(this::drainPhotos,500);return;}
        busyPhoto=true;
        WatchPhotoQueue.Job job = photoQueue.start();
        photo(job.spec(), job.fixture(), job.fallback(), job.media());
    }

    private void finishPhoto(int ticket, NotificationSpec spec,int slot) {
        finishPhoto(ticket, spec, slot, null);
    }

    private void finishPhoto(int ticket, NotificationSpec spec, int slot, android.graphics.Bitmap confirmed) {
        if(ticket!=operation || !busyPhoto)return;
        operation++;
        WatchPhotoQueue.Job job = photoQueue.finish();
        if (job != null && job.spec() == spec && getDevice().isInitialized()
                && (job.fixture() != 0 || confirmed == null || WatchExtras.prefs(getContext()).getBoolean("v5Photos", false))) {
            if("com.whatsapp".equals(spec.getSourceAppId()))
                WatchExtras.mediaStatus(WatchSlots.reserved(slot)?"Reloj · transferencia de miniatura confirmada":
                    "Reloj · se mantiene el logotipo, sin transferencia confirmada");
            boolean demo = "watch5_expand_demo".equals(spec.getChannelId())
                    && getContext().getPackageName().equals(spec.getSourceAppId());
            int wire = expand.register(spec, confirmed, demo, job.media().key, slot);
            if (wire != 0) {
                deliver(spec, slot, wire);
            } else if (demo) {
                WatchExtras.trialStatus("No se confirmó la miniatura de prueba. No hay una acción local disponible.");
            } else if (!job.localOnly()) {
                deliver(spec,slot);
            } else {
                WatchExtras.trace("expand skipped unconfirmed item");
            }
        }
        busyPhoto=false;
        waHandler.post(this::drainPhotos);
    }

    private void photo(final NotificationSpec spec,final int fixture,final int fallback,final WatchMedia media) {
        waitForRegistry(spec,fixture,fallback,media,session,2);
    }
    private void waitForRegistry(NotificationSpec spec,int fixture,int fallback,WatchMedia media,int epoch,int retries){
        if(epoch!=session)return;
        if (!photoQueue.live(spec) || (media.key != null && !expand.allowed(fixture == 9))) {
            finishPhoto(operation, spec, fallback);
            return;
        }
        if(!registrySeen && retries>0 && getDevice().isInitialized()){
            queryApps();
            waHandler.postDelayed(()->waitForRegistry(spec,fixture,fallback,media,epoch,retries-1),900);
            return;
        }
        final int ticket=++operation;
        waHandler.postDelayed(()->{
            if(epoch!=session || ticket!=operation || !busyPhoto)return;
            WatchExtras.trace("image timeout");
            if(appIcons.isRunning()){
                // No new assignment to the shared file channel while an ACK may still arrive.
                quarantine=true;
                if(!fileUpload.isRunning())appIcons.reset();
            }
            finishPhoto(ticket,spec,fallback);
        },13000);
        media.read(getContext().getApplicationContext(),bitmap->{
            if(epoch!=session || ticket!=operation || !busyPhoto)return;
            WatchExtras.trace("decoded test="+fixture+" ok="+(bitmap!=null));
            if(!photoQueue.live(spec) || (media.key != null && !expand.allowed(fixture == 9))
                    || bitmap==null || !getDevice().isInitialized() || fileUpload.isRunning() || appIcons.isRunning()){
                finishPhoto(ticket,spec,fallback);return;
            }
            if(fixture==0&&!WatchExtras.prefs(getContext()).getBoolean("v5Photos",false)){finishPhoto(ticket,spec,fallback);return;}
            Integer same = confirmedIcons.get(bitmap);
            if (same != null && touchPhoto(same)) {
                WatchExtras.trace("reused identical pixels");
                finishPhoto(ticket, spec, same, bitmap);
                return;
            }
            transferPhoto(ticket, epoch, spec, fixture, fallback, bitmap, false);
        });
    }

    private void transferPhoto(int ticket, int epoch, NotificationSpec spec, int fixture, int fallback,
                               android.graphics.Bitmap bitmap, boolean retry) {
        if (ticket != operation || epoch != session || !busyPhoto) return;
        if (photoSlots == null || quarantine || !photoQueue.live(spec) || !getDevice().isInitialized()
                || trial.busy() || fileUpload.isRunning() || appIcons.isRunning()
                || (fixture == 0 && !WatchExtras.prefs(getContext()).getBoolean("v5Photos", false))) {
            finishPhoto(ticket, spec, fallback);
            return;
        }
        WatchPhotoSlots.Choice choice = photoSlots.choose(photoRegistry, readyPhotoRegistry, protectedApps(),
                WatchPhotoHistory.protectedIcons(getDevice().getAddress()), retry);
        if (choice == null) {
            WatchExtras.trace("photo no safe slot count=" + photoRegistry.size());
            finishWithoutThumbnail(ticket, spec, fallback, bitmap);
            return;
        }
        int chosen = choice.id();
        // Invalidate both directions before the first byte. Even an interrupted write can change the icon.
        confirmedIcons.values().removeIf(id -> id == chosen);
        WatchExtras.trace("photo " + (choice.overwrite() ? "reuse" : "add") + " slot=" + chosen
                + " count=" + photoRegistry.size() + " retry=" + retry);
        boolean started = appIcons.photo(choice, bitmap, ok -> waHandler.post(() -> {
            if (ticket != operation || epoch != session || !busyPhoto) return;
            if (!ok || !getDevice().isInitialized()) {
                if (photoSlots != null) photoSlots.reject(choice);
                finishWithoutThumbnail(ticket, spec, fallback, bitmap);
                return;
            }
            // An old READY bit cannot confirm replacement. Require a complete CRC-valid
            // read received strictly after FILE_END, including across BLE/main thread handoff.
            long afterAck = registryReads.get();
            queryApps();
            confirmPhoto(ticket, epoch, spec, fixture, choice, fallback, bitmap, afterAck, 2);
        }));
        if (!started) finishPhoto(ticket, spec, fallback);
    }

    private void confirmPhoto(int ticket, int epoch, NotificationSpec spec, int fixture,
                              WatchPhotoSlots.Choice choice, int fallback, android.graphics.Bitmap bitmap,
                              long afterAck, int retries) {
        waHandler.postDelayed(() -> {
            if (ticket != operation || epoch != session || !busyPhoto) return;
            int chosen = choice.id();
            if (!getDevice().isInitialized() || photoSlots == null || quarantine) {
                finishPhoto(ticket, spec, fallback);
                return;
            }
            boolean fresh = appliedRegistry > afterAck;
            if ((!fresh || !readyPhotoRegistry.contains(chosen)) && retries > 0) {
                queryApps();
                confirmPhoto(ticket, epoch, spec, fixture, choice, fallback, bitmap, afterAck, retries - 1);
                return;
            }
            boolean seen = photoSlots.confirm(choice, afterAck, appliedRegistry, readyPhotoRegistry, protectedApps())
                    && savePhotoSlots();
            WatchExtras.trace("confirmed slot=" + chosen + " present=" + seen + " fresh=" + fresh);
            if (seen) {
                confirmedIcons.put(bitmap, chosen);
                finishPhoto(ticket, spec, chosen, bitmap);
            } else if (fresh && !choice.overwrite() && !photoRegistry.contains(chosen)) {
                photoSlots.refusedAddition(photoRegistry.size());
                transferPhoto(ticket, epoch, spec, fixture, fallback, bitmap, true);
            } else {
                photoSlots.reject(choice);
                finishWithoutThumbnail(ticket, spec, fallback, bitmap);
            }
        }, 900);
    }

    // When ownership cannot be established, a local expansion can still use the known
    // application logo. Never attach an unconfirmed photo icon or enable a WhatsApp reply.
    private void finishWithoutThumbnail(int ticket, NotificationSpec spec, int fallback, android.graphics.Bitmap bitmap) {
        int logo = appId(getContext().getPackageName());
        if (photoQueue.live(spec) && !quarantine && readyPhotoRegistry.contains(logo)
                && expand.allowed("watch5_expand_demo".equals(spec.getChannelId()))) {
            WatchExtras.trace("photo neutral logo");
            finishPhoto(ticket, spec, logo, bitmap);
        } else {
            finishPhoto(ticket, spec, fallback);
        }
    }

    void expandDemo() {
        if (!trialReady() || trial.busy() || !photoQueue.isEmpty()) {
            WatchExtras.trialStatus("Reloj ocupado. Repite la prueba cuando esté libre.");
            return;
        }
        try (java.io.InputStream in = getContext().getAssets().open("watch5/demo.png")) {
            android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeStream(in);
            if (bitmap == null) throw new IOException();
            NotificationSpec demo = new NotificationSpec();
            demo.setSourceAppId(getContext().getPackageName());
            demo.setChannelId("watch5_expand_demo");
            demo.setSourceName("Watch 5");
            demo.setTitle("Paisaje 8.3");
            demo.setBody("Prueba local · 15 s");
            photoQueue.add(new WatchPhotoQueue.Job(demo, WatchMedia.demo(bitmap), 9, appId(getContext().getPackageName()), true));
            drainPhotos();
        } catch (IOException e) {
            WatchExtras.trialStatus("No se pudo cargar el paisaje.");
        }
    }

    void expandGroupDemo() {
        if (!trialReady() || trial.busy() || !photoQueue.isEmpty()) {
            WatchExtras.trialStatus("Reloj ocupado. Espera a que termine la transferencia.");
            return;
        }
        WatchMedia.Batch group = WatchMedia.demoGroup(getContext());
        if (group == null || group.photos().size() != 3) {
            WatchExtras.trialStatus("No se pudo preparar el grupo sintético.");
            return;
        }
        NotificationSpec parent = new NotificationSpec();
        parent.setSourceAppId(getContext().getPackageName());
        parent.setSourceName("Watch 5");
        parent.setChannelId("watch5_expand_demo");
        photoQueue.group(parent, group, 9, appId(getContext().getPackageName()), expand::contains);
        drainPhotos();
    }

    boolean canRepostIcon(int icon) {
        if (!trialReady()) return false;
        if (icon == appId(getContext().getPackageName())) return readyPhotoRegistry.contains(icon);
        return touchPhoto(icon);
    }

    void repostPhoto(int icon, int wire, int fixture) {
        if (wire >= 0 || (!WatchSlots.reserved(icon) && icon != appId(getContext().getPackageName()))) return;
        NotificationSpec notice = new NotificationSpec();
        notice.setSourceAppId(getContext().getPackageName());
        notice.setSourceName("Watch 5");
        notice.setTitle("Volver a ver");
        notice.setBody(fixture > 0 ? "Fotografía " + fixture + "/3" : "Fotografía");
        deliver(notice, icon, wire);
    }

    void cancelPhotoQueue() {
        photoQueue.clear();
    }

    @Override
    public void onDeleteNotification(int id) {
        waHandler.post(() -> {
            photoQueue.forget(id);
            expand.forget(id);
        });
        super.onDeleteNotification(id);
    }

    @Override
    public void onNotification(final NotificationSpec spec) {
        if(!watch5()){deliver(spec,appId(spec.getSourceAppId()));return;}
        boolean own=getContext().getPackageName().equals(spec.getSourceAppId());
        String channel=spec.getChannelId();
        int test=own && channel!=null && channel.matches("watch5_fixture_[1-9]")?channel.charAt(channel.length()-1)-'0':0;
        boolean wa="com.whatsapp".equals(spec.getSourceAppId());
        boolean normal=wa && spec.getKey()!=null && !WatchExtras.prefs(getContext()).getBoolean("nativeWA",false);
        int base=appId(normal||test!=0?getContext().getPackageName():spec.getSourceAppId());
        final int fallback=WatchSlots.reserved(base)?appId(getContext().getPackageName()):base;
        final WatchMedia.Batch batch=WatchMedia.take(spec.getId(), spec.getKey());
        final int epoch=session;
        waHandler.post(()->{
            if(epoch!=session || !getDevice().isInitialized())return;
            if (wa) WatchVoice.forwarded(this, spec.getId(), spec.getKey(), spec.getConversationSender(), spec.getBody());
            boolean visible = spec.getBody()!=null && !spec.getBody().isEmpty();
            if (wa && batch != null && !batch.photos().isEmpty()) {
                if (visible && spec.getKey() != null && expand.allowed(false)) {
                    int count = photoQueue.group(spec, batch, 0, fallback, expand::skip);
                    WatchExtras.trace("expand attachments=" + batch.photos().size() + " queued=" + count);
                    drainPhotos();
                }
                // Preserve an unrelated final text or voice message. Never route a failed
                // grouped photo or a summary through the conventional reply handler.
                if (batch.summary() || (visible && batch.lastIsPhoto())) return;
            }
            WatchMedia media = batch == null ? null : batch.single();
            boolean picture=media!=null && (wa||test!=0) && visible;
            if(wa && spec.getKey()!=null){
                String key=String.valueOf(java.util.Objects.hash(spec.getKey(),spec.getWhen()));
                int hash=java.util.Objects.hash(spec.getTitle(),spec.getBody(),spec.getWhen(),picture);
                if(java.util.Objects.equals(recent.get(key),hash)){WatchExtras.trace("duplicate");return;}
                recent.put(key,hash);
                if(recent.size()>40)recent.remove(recent.keySet().iterator().next());
            }
            WatchExtras.trace("route test="+test+" wa="+wa+" picture="+picture);
            if(!picture){deliver(spec,fallback);return;}
            if (!photoQueue.add(new WatchPhotoQueue.Job(spec,media,test,fallback,false))) {
                if (!wa || !expand.allowed(false)) deliver(spec,fallback);
                return;
            }
            drainPhotos();
        });
    }

    private void deliver(final NotificationSpec notificationSpec, final int appId) {
        deliver(notificationSpec, appId, 0);
    }

    private void deliver(final NotificationSpec notificationSpec, final int appId, final int localId) {
        final boolean landscape = watch5() && WatchLandscape.CHANNEL.equals(notificationSpec.getChannelId());
        if (landscape && !getContext().getPackageName().equals(notificationSpec.getSourceAppId())) return;
        final int wireId = localId != 0 ? localId : landscape ?
                WatchLandscape.wireId(notificationSpec.getId()) : notificationSpec.getId();
        final String source = StringUtils.getFirstOf(notificationSpec.getSourceName(),
                notificationSpec.getType()!=null?notificationSpec.getType().name():"");
        boolean simple=watch5() && WatchExtras.prefs(getContext()).getBoolean("plainHearts",false);
        final String title = WatchSlots.display(StringUtils.getFirstOf(notificationSpec.getTitle(),notificationSpec.getSender())
                .replace(":sparkling_heart:","💖").replace(":heart_decoration:","💟"),simple);
        final String raw = StringUtils.ensureNotNull(notificationSpec.getBody());
        final boolean whatsapp="com.whatsapp".equals(notificationSpec.getSourceAppId());
        final String body=WatchSlots.display(whatsapp||"WhatsApp".equals(source)?WatchSlots.clean(raw):raw,simple);
        if(notificationSpec.getChannelId()!=null && notificationSpec.getChannelId().startsWith("watch5_fixture_"))
            WatchExtras.trace("fixture unicodeTitle="+(title.contains("❤")||title.contains("💖"))+" unicodeBody="+(body.contains("💟")||body.contains("😂")));
        WatchExtras.trace("deliver slot="+appId+" clean="+!raw.equals(body));
        if (!apps.containsKey(appId) && !(watch5() && WatchSlots.reserved(appId))) {
            apps.put(appId,true);
            sendFramed("veryfit app register", VeryFitConstants.FRAMED_APP_REGISTRY,
                    VeryFitProtocol.appRegistry(VeryFitConstants.REGISTRY_ADD, appId));
        }

        if (whatsapp && watch5()) {
            final android.content.SharedPreferences p = WatchExtras.prefs(getContext());
            long now = android.os.SystemClock.uptimeMillis();
            if(p.getBoolean("pages",false) && !body.isEmpty() && notificationSpec.getKey()!=null){
                if(body.codePointCount(0,body.length())>160 && nextPage>now+12000){android.util.Log.i("W5Check","queue full");return;}

                if (localId == 0) cannedReplies.remember(notificationSpec);
                if(body.codePointCount(0,body.length())<=160){
                    sendFramed("veryfit notification",VeryFitConstants.FRAMED_NOTIFICATION,
                        VeryFitProtocol.notification(wireId,appId,"WhatsApp",title,body));
                    return;
                }
                final java.util.ArrayList<String> pages=new java.util.ArrayList<>();
                int start=0;
                while(start<body.length() && pages.size()<8){
                    int end=body.offsetByCodePoints(start,Math.min(160,body.codePointCount(start,body.length())));
                    pages.add(body.substring(start,end));start=end;
                }
                if(start<body.length())pages.set(7,pages.get(7)+"…");
                int pageSession = session;
                for(int i=0;i<pages.size();i++){
                    final String part=pages.get(i);
                    final String heading=pages.size()==1?title:"("+(i+1)+"/"+pages.size()+") "+title;
                    nextPage=Math.max(now,nextPage);
                    waHandler.postAtTime(()->{
                        if(pageSession == session && getDevice().isInitialized())
                            sendFramed("WhatsApp",VeryFitConstants.FRAMED_NOTIFICATION,VeryFitProtocol.notification(wireId,appId,source,heading,part));
                    },nextPage);
                    nextPage+=850;
                }
                return;
            }
        }
        if (localId == 0) cannedReplies.remember(notificationSpec);
        send("veryfit notification", protocol.framed(VeryFitConstants.FRAMED_NOTIFICATION,
                VeryFitProtocol.notification(wireId, appId, source, title, body)));
    }

    /** The call itself is the watch's own business over classic Bluetooth; only the number is kept. */
    @Override
    public void onSetCallState(final CallSpec callSpec) {
        if (watch5() && callSpec.getCommand() != CallSpec.CALL_END && callSpec.getCommand() != CallSpec.CALL_REJECT)
            WatchVoice.interrupt(this);
        cannedReplies.onCallState(callSpec);
    }

    @Override
    public void onSetCannedMessages(final CannedMessagesSpec cannedMessagesSpec) {
        if (cannedMessagesSpec.getType() != CannedMessagesSpec.TYPE_GENERIC
                || !getCapabilities().supports(VeryFitFeature.FRAMED_PROTOCOL)) {
            return;
        }
        final List<String> replies = new java.util.ArrayList<>(Arrays.asList(cannedMessagesSpec.getCannedMessages()));
        if (watch5() && expand.reserved()) {
            expand.sync(replies, false);
            return;
        }
        if (watch5() && replies.stream().anyMatch(WatchLandscape::reservedLabel)) {
            WatchExtras.trialStatus("Configura Ampliar desde Watch 5 · WhatsApp para proteger su posición.");
            return;
        }
        if(watch5()){
            boolean plain=WatchExtras.prefs(getContext()).getBoolean("plainHearts",false);
            for(int i=0;i<replies.size();i++)replies.set(i,WatchSlots.display(replies.get(i),plain));
        }
        final int count = Math.min(replies.size(), VeryFitConstants.REPLY_SLOTS);
        if (watch5()) WatchExtras.trace("canned global requested=" + count);
        LOG.info("Sending {} canned replies", count);
        send("veryfit canned replies", protocol.framed(VeryFitConstants.FRAMED_CANNED_REPLIES,
                VeryFitProtocol.cannedReplies(VeryFitConstants.REPLIES_FOR_MESSAGES, replies.subList(0, count))));
    }

    boolean interceptExpand(int id, int slot, byte[] pick, int length) {
        if (length != VeryFitConstants.LINK_REPLY_LEN && expand.reserved()) {
            WatchExtras.trace("expand ignored length=" + length);
            return true;
        }
        return expand.intercept(id, slot, pick);
    }

    boolean writeExpandReplies(List<String> values) {
        if (!getCapabilities().supports(VeryFitFeature.FRAMED_PROTOCOL)) return false;
        boolean plain = WatchExtras.prefs(getContext()).getBoolean("plainHearts",false);
        List<String> replies = new ArrayList<>();
        for (String value : values) replies.add(WatchSlots.display(value, plain));
        try {
            TransactionBuilder builder = performInitialized("watch5 local replies");
            write(builder, protocol.framed(VeryFitConstants.FRAMED_CANNED_REPLIES,
                    VeryFitProtocol.cannedReplies(VeryFitConstants.REPLIES_FOR_MESSAGES, replies)));
            builder.queue();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    void sendReplyOutcome(final boolean sent, final byte[] pick) {
        send("veryfit reply outcome", VeryFitProtocol.replyOutcome(sent, pick));
    }

    /**
     * The list goes up ten at a time; each frame carries the total and how many the watch already
     * holds, and its answer repeats those counters so the next frame can follow.
     */
    @Override
    public void onSetContacts(final ArrayList<? extends Contact> contacts) {
        final int slots = getCapabilities().getContactSlots();
        if (slots == 0) {
            return;
        }
        final List<Contact> kept = new ArrayList<>();
        for (final Contact contact : contacts) {
            if (!StringUtils.isNullOrEmpty(contact.getNumber()) && kept.size() < slots) {
                kept.add(contact);
            }
        }
        LOG.info("Sending {} contacts", kept.size());
        pendingContacts = kept;
        sendContacts(0);
    }

    private void sendContacts(final int done) {
        final int count = Math.min(pendingContacts.size() - done, VeryFitConstants.CONTACTS_PER_FRAME);
        sendFramed("veryfit contacts", VeryFitConstants.FRAMED_CONTACTS, VeryFitProtocol.contacts(
                pendingContacts.size(), done, pendingContacts.subList(done, done + count)));
    }

    private void handleContacts(final byte[] payload) {
        if (payload.length < VeryFitConstants.CONTACTS_HEADER_LEN + 1 || pendingContacts == null) {
            return;
        }
        final int result = payload[1] & 0xff;
        final int done = payload[4] & 0xff;
        if (result != 0) {
            LOG.warn("Contacts refused with {} after {} of {}", result, done, pendingContacts.size());
            pendingContacts = null;
        } else if (done < pendingContacts.size()) {
            sendContacts(done);
        } else {
            LOG.debug("Contacts accepted");
            pendingContacts = null;
        }
    }

    @Override
    public void onReboot() {
        send("veryfit reboot", VeryFitProtocol.command(VeryFitConstants.GROUP_RESTART,
                VeryFitConstants.RESTART_REBOOT));
    }

    /**
     * The watch keys its per-app switch on an id the phone picks for itself; both vendor apps use
     * a different one for the same app, so the package name is folded into one of our own.
     */
    static int appId(final String packageName) {
        if (packageName == null) {
            return 1;
        }
        return Math.abs(packageName.hashCode() % 0x7ffe) + 1;
    }

    private VeryFitCapabilities getCapabilities() {
        if (features != null) {
            return new VeryFitCapabilities(features, featuresExtra, limits);
        }
        return VeryFitCapabilities.fromPreferences(getDevicePrefs());
    }

    String callAddress() {
        return getDevicePrefs().getString(VeryFitCapabilities.PREF_CALL_ADDRESS, null);
    }

    private int voiceId;
    boolean voiceNotice(String label, boolean offerFind) {
        int slot = appId(getContext().getPackageName());
        if (Boolean.FALSE.equals(apps.get(slot))) return false;
        if (!apps.containsKey(slot)) {
            apps.put(slot, true);
            sendFramed("voice app", VeryFitConstants.FRAMED_APP_REGISTRY,
                    VeryFitProtocol.appRegistry(VeryFitConstants.REGISTRY_ADD, slot));
        }
        // Negative ids never enter the actionable notification or reply maps.
        try {
            final TransactionBuilder builder = performInitialized("voice notice");
            write(builder, protocol.framed(VeryFitConstants.FRAMED_NOTIFICATION,
                    VeryFitProtocol.notification(--voiceId, slot, "Audio v9", label,
                            offerFind ? "Buscar teléfono · 60 s" : "Nota guardada")));
            builder.queue();
            return true;
        } catch (IOException e) {
            WatchExtras.trace("v9 aviso no enviado");
            return false;
        }
    }

    WatchHardwareProbe hardwareProbe() {
        return hardware;
    }

    boolean canReadHardware(final WatchHardwareProbe probe) {
        return probe != null && hardware == probe && WatchTrial.currentSupport() == this
                && isConnected() && trialReady() && !trial.busy() && !healthSync.isRunning()
                && !WatchVoice.usingOutput() && !trial.prefs().contains(trial.key);
    }

    private void closeHardware() {
        final WatchHardwareProbe probe = hardware;
        hardware = null;
        if (probe != null) probe.close();
    }

    @Override
    public boolean onCharacteristicRead(final BluetoothGatt gatt, final BluetoothGattCharacteristic characteristic,
                                        final byte[] value, final int status) {
        final WatchHardwareProbe probe = hardware;
        if (probe != null && probe.receive(gatt, characteristic, value, status)) return true;
        return super.onCharacteristicRead(gatt, characteristic, value, status);
    }

    @Override
    public void onConnectionStateChange(android.bluetooth.BluetoothGatt gatt, int status, int newState) {
        if (newState == android.bluetooth.BluetoothProfile.STATE_DISCONNECTED) {
            closeHardware();
            session++;
            expand.reset();
            WatchVoice.detach(this);
        }
        super.onConnectionStateChange(gatt, status, newState);
    }

    @Override
    public void dispose() {
        closeHardware();
        session++;
        operation++;
        WatchVoice.detach(this);
        expand.reset();
        trial.reset();
        cannedReplies.reset();
        waHandler.removeCallbacksAndMessages(null);
        photoQueue.clear();
        appIcons.reset();
        recent.clear();
        calls.dispose();
        super.dispose();
    }

    private void send(final String task, final byte[] command) {
        try {
            final TransactionBuilder builder = performInitialized(task);
            boolean notice="veryfit notification".equals(task)||"WhatsApp".equals(task);
            final int seq=notice?((command[10]&255)|((command[11]&255)<<8)):0;
            if(notice)WatchExtras.trace("enqueue sequence="+seq);
            write(builder, command);
            if(notice)builder.run((Runnable)()->WatchExtras.trace("written sequence="+seq));
            builder.queue();
        } catch (final IOException e) {
            WatchExtras.trace("queue-error");
            LOG.error("Failed to run {}", task, e);
        }
    }

    /** A frame too long for one write is split, and every piece carries the marker again. */
    private void write(final TransactionBuilder builder, final byte[] command) {
        final int max = Math.max(MIN_CHUNK_LEN, getMTU() - 3);
        if (command.length <= max) {
            builder.write(VeryFitConstants.UUID_CHARACTERISTIC_WRITE, command);
            return;
        }

        final int chunk = max - 1;
        for (int offset = 1; offset < command.length; offset += chunk) {
            final int size = Math.min(chunk, command.length - offset);
            final byte[] packet = new byte[size + 1];
            packet[0] = VeryFitConstants.FRAME_MARKER;
            System.arraycopy(command, offset, packet, 1, size);
            builder.write(VeryFitConstants.UUID_CHARACTERISTIC_WRITE, packet);
        }
    }

    private byte[] getStoredAuth() {
        final String hex = GBApplication.getDeviceSpecificSharedPrefs(getDevice().getAddress())
                .getString(PREF_BIND_AUTH, "");
        if (StringUtils.isNullOrEmpty(hex)) {
            return null;
        }
        try {
            return GB.hexStringToByteArray(hex);
        } catch (final Exception e) {
            return null;
        }
    }

    private void storeAuth(final byte[] auth) {
        GBApplication.getDeviceSpecificSharedPrefs(getDevice().getAddress()).edit()
                .putString(PREF_BIND_AUTH, GB.hexdump(auth))
                .apply();
    }

    private void clearAuth() {
        GBApplication.getDeviceSpecificSharedPrefs(getDevice().getAddress()).edit()
                .remove(PREF_BIND_AUTH)
                .apply();
    }
}






