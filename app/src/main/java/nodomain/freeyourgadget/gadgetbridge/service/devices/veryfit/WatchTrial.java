// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.os.*;
import android.content.SharedPreferences;
import java.util.*;
import java.io.*;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitPacker;

/** Only the embedded test card, on the verified original inventory. No external filenames. */
final class WatchTrial {
    String original;
    int card=-1,freeBefore,bytes;
    String copyName(){return COPY;}
    boolean viewing(){return state==State.SHOWING;}
    static void show(int index){
        WatchTrial trial=current.get();
        if(trial!=null && index>=0 && index<=3)trial.h.post(()->{
            if(!trial.busy()){trial.card=index;trial.begin(false);}
        });
    }
    static final String COPY="static_10.iwf";
    static final String KEY="landscapeTrial7";
    private static volatile java.lang.ref.WeakReference<WatchTrial> current=new java.lang.ref.WeakReference<>(null);
    final VeryFitSupport support;
    final Handler h=new Handler(Looper.getMainLooper());
    enum State {IDLE, READ, VERIFY, CHECK, SENDING, DISPLAY, SHOWING, RESTORE, CLEAN, REMOVING, DONE, RECOVER}
    volatile State state=State.IDLE;
    int polls;
    String key;
    WatchTrial(VeryFitSupport support){this.support=support;}
    static void start(boolean recover){
        WatchTrial trial=current.get();
        if(trial!=null)trial.h.post(()->{if(!trial.busy()){trial.card=-1;trial.begin(recover);}});
    }
    void connected(){
        current=new java.lang.ref.WeakReference<>(this);
        key=KEY+support.getDevice().getAddress();
        if(prefs().contains(key))h.postDelayed(()->begin(true),6000);
    }
    void reset(){
        h.removeCallbacksAndMessages(null);
        if(current.get()==this)current.clear();
        state=State.IDLE;
    }
    SharedPreferences prefs(){return WatchExtras.prefs(support.getContext());}
    boolean busy(){return state!=State.IDLE;}
    void log(String label){WatchExtras.trace("trial "+label);}
    void stop(String result){
        h.removeCallbacksAndMessages(null);
        state=State.IDLE;
        log(result);
    }
    void begin(boolean recover){
        WatchExtras.diagnostics();
        if(busy())return;
        if(!support.trialReady()){
            if(recover && prefs().contains(key))h.postDelayed(()->begin(true),5000);
            log("busy");return;
        }
        if(prefs().contains(key)){
            original=prefs().getString(key+"Original","");
            freeBefore=prefs().getInt(key+"Free",-1);
            bytes=prefs().getInt(key+"Bytes",-1);
            if(!original.matches("cw[1-9][.]iwf")||bytes<1||freeBefore<bytes){log("bad journal");return;}
            recover=true;
        }
        else if(recover){log("nothing pending");return;}
        state=recover?State.RECOVER:State.READ;
        polls=0;
        log("begin "+state);
        poll();
    }
    void poll(){
        if(!busy()||state==State.SHOWING)return;
        if(!support.getDevice().isInitialized() || ++polls>12){stop("stopped pending="+prefs().contains(key));return;}
        if(state!=State.SENDING)support.queryWatchfaces();
        h.postDelayed(this::poll,2500);
    }
    void result(byte[] payload){
        if(!busy() || payload.length<2)return;
        byte status=payload[0], action=payload[1];
        h.post(()->{
            if(!busy())return;
            log("operation="+action+" status="+status);
            if(status!=0){stop("refused");return;}
            if(state==State.VERIFY && action==VeryFitConstants.WATCHFACE_SELECT)state=State.CHECK;
            else if(state==State.RESTORE && action==VeryFitConstants.WATCHFACE_SELECT)state=State.CLEAN;
            else if(state==State.REMOVING && action==VeryFitConstants.WATCHFACE_DELETE)state=State.DONE;
        });
    }
    void sent(boolean ok){
        if(state!=State.SENDING)return;
        h.post(()->{
            if(state!=State.SENDING)return;
            if(!ok){log("transfer failed");state=State.RECOVER;polls=0;return;}
            log("ack");
            if(!prefs().edit().putString(key,"ack").commit()){stop("cannot save receipt");return;}
            state=State.DISPLAY;
            polls=0;
        });
    }
    void list(byte[] payload){
        if(!busy()||payload.length<63)return;
        final byte[] copy=payload.clone();
        h.post(()->handle(copy));
    }
    void handle(byte[] p){
        if(!busy() || state==State.SENDING)return;
        int n=p[62]&255;
        if(n<9||n>10||p.length<63+40*n){stop("inventory changed");return;}
        Set<String> names=new HashSet<>();
        for(int i=0;i<n;i++)names.add(name(p,73+40*i));
        String active=name(p,5);
        if(!WatchTrialGuard.expected(names,n,active)){stop("unknown inventory");return;}
        boolean added=names.contains(COPY);
        int free=java.nio.ByteBuffer.wrap(p).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(46);
        if(state==State.READ && !added){original=active;freeBefore=free;}
        if(original==null || !names.contains(original)){stop("original absent");return;}
        if(added && freeBefore-free!=bytes){stop("unexpected storage delta");return;}
        if(!added && free!=freeBefore){stop("space not recovered");return;}
        log("list state="+state+" count="+n+" original="+original.equals(active)+" test="+COPY.equals(active));
        switch(state){
            case READ:
                if(added || !original.equals(active)){stop("not initial");return;}
                state=State.VERIFY;
                support.trialSelect();
                break;
            case CHECK:
                if(added||!original.equals(active)||!support.trialReady()){stop("preflight stopped");return;}
                String file=card<0?"demo":"card"+(2*card+(prefs().getBoolean("crop7",false)?1:0));
                try(InputStream in=support.getContext().getAssets().open("watch5/"+file+".iwf")){
                    byte[] raw=in.readNBytes(65536);
                    byte[] packed=VeryFitPacker.pack(raw);
                    bytes=raw.length;
                    if(bytes<100 || bytes>=65536 || !Arrays.equals(raw,VeryFitPacker.unpack(packed)) ||
                       !support.trialRoom(raw.length)){stop("invalid card or no space");return;}
                    if(!prefs().edit().putString(key,"started").putInt(key+"Bytes",bytes).putInt(key+"Free",freeBefore).putString(key+"Original",original).commit()){stop("journal failed");return;}
                    state=State.SENDING;
                    log("upload");
                    support.trialSend(packed,raw.length);
                }catch(Exception e){stop("failed");}
                break;
            case DISPLAY:
                if(!added)return;
                if(!COPY.equals(active)){state=State.RECOVER;return;}
                String record=record(p,n);
                if(record.isEmpty()||!prefs().edit().putString(key+"Record",record).commit()){state=State.RECOVER;return;}
                state=State.SHOWING;
                h.removeCallbacksAndMessages(null);
                int sec=prefs().getInt("seconds7",15);
                if(sec!=5&&sec!=10&&sec!=15&&sec!=20&&sec!=30)sec=15;
                log("showing "+sec+"s");
                h.postDelayed(()->{state=State.RECOVER;polls=0;poll();},sec*1000L);
                break;
            case RECOVER:
                if(!added){
                    if(original.equals(active)){prefs().edit().remove(key).commit();stop("original alone");}
                    return;
                }
                if(!original.equals(active)&&!COPY.equals(active)){stop("external choice");return;}
                state=State.RESTORE;
                support.trialSelect();
                break;
            case CLEAN:
                if(WatchTrialGuard.canRemove(names,n,active,prefs().getString(key,""),original)
                        && record(p,n).equals(prefs().getString(key+"Record","missing"))){
                    state=State.REMOVING;
                    support.trialDelete();
                }else if(original.equals(active))stop("no verified copy");
                break;
            case DONE:
                if(!added && original.equals(active)){
                    prefs().edit().remove(key).commit();
                    stop("verified original restored and copy absent");
                }
                break;
            default: break;
        }
    }
    private static String record(byte[] p,int n){
        for(int i=0;i<n;i++)if(COPY.equals(name(p,73+i*40)))
            return android.util.Base64.encodeToString(p,63+40*i,40,android.util.Base64.NO_WRAP);
        return "";
    }
    private static String name(byte[] p,int offset){
        int end=offset;
        while(end<offset+30 && p[end]!=0)end++;
        return new String(p,offset,end-offset,java.nio.charset.StandardCharsets.US_ASCII);
    }
}

