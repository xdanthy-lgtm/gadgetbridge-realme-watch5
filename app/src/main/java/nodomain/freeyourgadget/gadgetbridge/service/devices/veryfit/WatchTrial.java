// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import android.os.*;
import android.content.SharedPreferences;
import java.util.*;
import java.io.*;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitConstants;
import java.util.function.BooleanSupplier;

/** One guarded temporary face, always on the verified original inventory. No external filenames. */
final class WatchTrial {
    private final WatchLandscape landscape = new WatchLandscape();
    private enum Mode { AUTO, RESTORE_ONLY, CLEAN_ONLY }
    private Mode mode = Mode.AUTO;
    private PhotoFace prepared;
    private BooleanSupplier allowed;
    private Runnable restored;
    private boolean displayed;

    static VeryFitSupport currentSupport() {
        WatchTrial trial = current.get();
        return trial == null ? null : trial.support;
    }

    void expand(PhotoFace face, BooleanSupplier allowed, Runnable restored) {
        if (current.get() != this || busy() || prefs().contains(key) || !allowed.getAsBoolean()) {
            WatchExtras.trialStatus("Reloj ocupado o restauración pendiente.");
            return;
        }
        this.prepared = face;
        this.allowed = allowed;
        this.restored = restored;
        state = State.WAITING;
        waitForChannel(24);
    }

    private void releaseImage() {
        prepared = null;
        allowed = null;
        restored = null;
    }

    private boolean removed;
    String original;
    int card=-1,freeBefore,bytes;
    String copyName(){return copy;}
    boolean viewing(){return state==State.SHOWING;}
    static void show(int index){
        WatchTrial trial=current.get();
        if(trial!=null && index>=0 && index<=3)trial.h.post(()->{
            if(!trial.busy()){trial.card=index;trial.begin(false, Mode.AUTO);}
        });
    }
    String copy;
    Set<String> baseline = Collections.emptySet();
    static final String KEY="landscapeTrial7";
    private static volatile java.lang.ref.WeakReference<WatchTrial> current=new java.lang.ref.WeakReference<>(null);
    final VeryFitSupport support;
    final Handler h=new Handler(Looper.getMainLooper());
    enum State {IDLE, WAITING, READ, VERIFY, CHECK, SENDING, DISPLAY, SHOWING, RESTORE, CLEAN, REMOVING, DONE, RECOVER}
    volatile State state=State.IDLE;
    int polls;
    String key;
    WatchTrial(VeryFitSupport support){this.support=support;}
    static void start(boolean recover){
        request(recover, Mode.AUTO);
    }
    static void restore(){request(true, Mode.RESTORE_ONLY);}
    static void clean(){request(true, Mode.CLEAN_ONLY);}
    private static void request(boolean recover, Mode mode){
        WatchTrial trial=current.get();
        if(trial==null){WatchExtras.trialStatus("Conecta el Watch 5 antes de empezar.");return;}
        trial.h.post(()->{
            if(current.get()!=trial)return;
            if(trial.viewing() && mode==Mode.RESTORE_ONLY){
                if(!trial.support.trialReady())return;
                trial.h.removeCallbacksAndMessages(null);
                trial.state=State.IDLE;
            }
            if(trial.busy()){WatchExtras.trialStatus("Prueba en curso. Espera a que termine.");return;}
            trial.card=-1;
            trial.begin(recover, mode);
        });
    }

    static boolean canUseFindPhone() {
        WatchTrial trial = current.get();
        return trial != null && trial.support.findPhoneEnabled();
    }

    static String invite(boolean fromWatch) {
        WatchTrial trial = current.get();
        if (trial == null || trial.busy() || !trial.support.trialReady() || trial.prefs().contains(trial.key)) {
            WatchExtras.trialStatus("Reloj desconectado, ocupado o con una restauración pendiente.");
            return null;
        }
        if (fromWatch && !trial.support.findPhoneEnabled()) {
            WatchExtras.trialStatus("Buscar teléfono no está habilitado. Prueba solo desde el Pixel.");
            return null;
        }
        String token = trial.landscape.arm(SystemClock.elapsedRealtime(), fromWatch);
        trial.h.postDelayed(() -> {
            if (trial.landscape.expire(token)) {
                WatchDemo.cancelLandscape(trial.support.getContext());
                WatchExtras.trialStatus("Aviso caducado. Buscar teléfono funciona con normalidad.");
            }
        }, WatchLandscape.TIMEOUT_MS);
        return token;
    }

    static void notificationAction(String token, boolean expand) {
        WatchTrial trial = current.get();
        if (trial == null || !trial.landscape.take(token, SystemClock.elapsedRealtime())) return;
        if (expand) trial.expandLandscape("phone");
        else WatchExtras.trialStatus("Aviso de prueba cerrado. El acceso desde el reloj ha caducado.");
    }

    boolean handleFind(byte[] payload) {
        if (current.get() != this || !support.findPhoneEnabled()) return false;
        WatchLandscape.Find action = landscape.find(payload, SystemClock.elapsedRealtime());
        if (action == WatchLandscape.Find.EXPAND) expandLandscape("find");
        return action != WatchLandscape.Find.NORMAL;
    }

    private void expandLandscape(String source) {
        final java.lang.ref.WeakReference<WatchTrial> connection = current;
        h.post(() -> {
            if (current != connection || current.get() != this) return;
            if (busy() || prefs().contains(key)) {
                WatchExtras.trialStatus("Prueba ocupada o pendiente de restauración.");
                return;
            }
            log("local action " + source);
            WatchDemo.cancelLandscape(support.getContext());
            // The notification thumbnail may still own the file channel when the user taps.
            state = State.WAITING;
            waitForChannel(24);
        });
    }

    private void waitForChannel(int attempts) {
        if (state != State.WAITING || current.get() != this) return;
        if (support.trialReady()) {
            state = State.IDLE;
            card = -1;
            begin(false, Mode.AUTO);
        } else if (attempts > 0 && support.getDevice().isInitialized()) {
            WatchExtras.trialStatus("Esperando a que termine la transferencia de la miniatura…");
            h.postDelayed(() -> waitForChannel(attempts - 1), 500);
        } else {
            finish("channel busy", "Reloj ocupado o desconectado. Repite la prueba al reconectar.");
        }
    }
    void connected(){
        key=KEY+support.getDevice().getAddress();
        current=new java.lang.ref.WeakReference<>(this);
        if(prefs().contains(key))h.postDelayed(()->begin(true, Mode.AUTO),6000);
    }
    void reset(){
        releaseImage();
        landscape.reset();
        h.removeCallbacksAndMessages(null);
        if(current.get()==this){
            current.clear();
            WatchDemo.cancelLandscape(support.getContext());
            if(prefs().contains(key))WatchExtras.trialStatus("Prueba pendiente. Se recuperará al reconectar.");
        }
        state=State.IDLE;
    }
    SharedPreferences prefs(){return WatchExtras.prefs(support.getContext());}
    boolean busy(){return state!=State.IDLE;}
    void log(String label){WatchExtras.trace("trial "+label);}
    void finish(String result, String message){
        releaseImage();
        h.removeCallbacksAndMessages(null);
        state=State.IDLE;
        log(result);
        WatchExtras.trialStatus(message);
    }
    void stop(String result){
        finish(result, prefs().contains(key) ? "Prueba interrumpida. Restauración o limpieza pendiente de verificar."
            : "Prueba detenida. Comprueba el inventario, el espacio y la conexión.");
    }
    void begin(boolean recover, Mode requested){
        WatchExtras.diagnostics();
        if(busy())return;
        if(!support.trialReady()){
            releaseImage();
            if(recover && requested==Mode.AUTO && prefs().contains(key))h.postDelayed(()->begin(true, Mode.AUTO),5000);
            WatchExtras.trialStatus("Reloj ocupado o sin conexión. Espera y vuelve a intentarlo.");
            log("busy");return;
        }
        mode=requested;
        displayed=removed=false;
        original=null;
        if(prefs().contains(key)){
            if(!recover){WatchExtras.trialStatus("Restaura la carátula anterior antes de iniciar otra prueba.");return;}
            original=prefs().getString(key+"Original","");
            freeBefore=prefs().getInt(key+"Free",-1);
            bytes=prefs().getInt(key+"Bytes",-1);
            // Legacy receipts were issued only for cw1..cw9.
            boolean legacy = !prefs().contains(key+"Base") && !prefs().contains(key+"Copy");
            baseline = new HashSet<>(prefs().getStringSet(key+"Base", Collections.emptySet()));
            if (legacy) for (int i=1; i<=9; i++) baseline.add("cw"+i+".iwf");
            copy = prefs().getString(key+"Copy", legacy ? "static_10.iwf" : "");
            if(!WatchTrialGuard.validBase(baseline,original) || !WatchTrialGuard.next(baseline).equals(copy)
                    || bytes<1 || freeBefore<bytes){stop("bad journal");return;}
        }
        else if(recover){finish("nothing pending","No hay una prueba pendiente para este reloj.");return;}
        landscape.cancel();
        WatchDemo.cancelLandscape(support.getContext());
        state=recover?State.RECOVER:State.READ;
        WatchExtras.trialStatus("Comprobando la carátula activa y el espacio disponible…");
        polls=0;
        log("begin "+state);
        poll();
    }
    void poll(){
        if(!busy()||state==State.SHOWING)return;
        if(!support.getDevice().isInitialized() || ++polls>(state==State.SENDING && allowed!=null ? 72 : 12)){stop("stopped pending="+prefs().contains(key));return;}
        if(state!=State.SENDING)support.queryWatchfaces();
        h.postDelayed(this::poll,2500);
    }
    void result(byte[] payload){
        if(!busy() || payload.length<2)return;
        byte status=payload[0], action=payload[1];
        h.post(()->{
            boolean selection = state==State.VERIFY || state==State.RESTORE;
            if(!(selection && action==VeryFitConstants.WATCHFACE_SELECT)
                    && !(state==State.REMOVING && action==VeryFitConstants.WATCHFACE_DELETE))return;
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
        if(!busy() || state==State.WAITING || state==State.SENDING || state==State.SHOWING)return;
        int n=p[62]&255;
        int slots=(p[1]&255)|((p[2]&255)<<8);
        if(n<1 || n>slots || (state==State.READ && n>=slots) || p.length<63+40*n){stop("inventory changed");return;}
        Set<String> names=new HashSet<>();
        for(int i=0;i<n;i++)names.add(name(p,73+40*i));
        String active=name(p,5);
        if(state==State.READ){
            if(!WatchTrialGuard.validBase(names,active)){stop("unknown baseline");return;}
            baseline = new HashSet<>(names);
            copy = WatchTrialGuard.next(baseline);
        }
        if(!WatchTrialGuard.expected(names,n,active,baseline,copy)){stop("unknown inventory");return;}
        boolean added=names.contains(copy);
        int free=java.nio.ByteBuffer.wrap(p).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(46);
        if(state==State.READ && !added){original=active;freeBefore=free;}
        if(original==null || !names.contains(original)){stop("original absent");return;}
        if(added && freeBefore-free!=bytes){stop("unexpected storage delta");return;}
        if(!added && free!=freeBefore){stop("space not recovered");return;}
        log("list state="+state+" count="+n+" original="+original.equals(active)+" test="+copy.equals(active)+" free="+free);
        switch(state){
            case READ:
                if(added || !original.equals(active)){stop("not initial");return;}
                state=State.VERIFY;
                support.trialSelect();
                break;
            case CHECK:
                if(added||!original.equals(active)||!support.trialReady()){stop("preflight stopped");return;}
                try {
                    PhotoFace face = prepared;
                    if (face == null) {
                        String file=card<0?"demo":"card"+(2*card+(prefs().getBoolean("crop7",false)?1:0));
                        try(InputStream in=support.getContext().getAssets().open("watch5/"+file+".iwf")){
                            byte[] raw=in.readNBytes(65536);
                            if(raw.length>=65536){stop("invalid card");return;}
                            face = new PhotoFace(raw);
                        }
                    } else if (allowed == null || !allowed.getAsBoolean()) {
                        stop("permission expired");
                        return;
                    }
                    bytes = face.size;
                    if(freeBefore<bytes || !support.trialRoom(bytes)){stop("invalid card or no space");return;}
                    if(!prefs().edit().remove(key+"Record").putStringSet(key+"Base",new HashSet<>(baseline)).putString(key+"Copy",copy).putString(key,"started").putInt(key+"Bytes",bytes).putInt(key+"Free",freeBefore).putString(key+"Original",original).commit()){stop("journal failed");return;}
                    state=State.SENDING;
                    polls=0;
                    prepared=null;
                    log("upload bytes="+bytes);
                    WatchExtras.trialStatus("Transfiriendo la carátula temporal. Mira el reloj.");
                    support.trialSend(face.packed,bytes);
                }catch(Exception e){stop("failed");}
                break;
            case DISPLAY:
                if(!added)return;
                if(!copy.equals(active)){state=State.RECOVER;return;}
                String record=record(p,n);
                if(record.isEmpty()||!prefs().edit().putString(key+"Record",record).commit()){state=State.RECOVER;return;}
                state=State.SHOWING;
                displayed=true;
                h.removeCallbacksAndMessages(null);
                int sec=allowed!=null ? 15 : card<0 ? 20 : prefs().getInt("seconds7",15);
                if(sec!=5&&sec!=10&&sec!=15&&sec!=20&&sec!=30)sec=15;
                log("showing "+sec+"s");
                WatchExtras.trialStatus("El reloj indica carátula temporal activa durante "+sec+" s. Comprueba la imagen.");
                h.postDelayed(()->{state=State.RECOVER;polls=0;poll();},sec*1000L);
                break;
            case RECOVER:
                if(!added){
                    if(original.equals(active))complete(free);
                    return;
                }
                if(mode==Mode.CLEAN_ONLY){
                    if(!original.equals(active)){
                        finish("not restored","Restaura primero la carátula original. No se ha eliminado nada.");
                        return;
                    }
                    removeVerified(p,n,names,active);
                    return;
                }
                if(!original.equals(active)&&!copy.equals(active)){stop("external choice");return;}
                state=State.RESTORE;
                WatchExtras.trialStatus("Restaurando la carátula anterior…");
                support.trialSelect();
                break;
            case CLEAN:
                if(!original.equals(active))return;
                if(!added){complete(free);return;}
                if(mode==Mode.RESTORE_ONLY){
                    finish("original active","Carátula original activa. Falta limpiar la copia temporal.");
                    return;
                }
                removeVerified(p,n,names,active);
                break;
            case DONE:
                if(!added && original.equals(active))complete(free);
                break;
            default: break;
        }
    }
    private void removeVerified(byte[] p,int n,Set<String> names,String active){
        String found=record(p,n);
        if(!WatchTrialGuard.canRemove(names,n,active,prefs().getString(key,""),original,baseline,copy)
                || found.isEmpty() || !found.equals(prefs().getString(key+"Record",""))){
            finish("no verified copy","Original activa. No se puede identificar la copia con seguridad. No se ha borrado.");
            return;
        }
        state=State.REMOVING;
        removed=true;
        WatchExtras.trialStatus("Original activa. Retirando solo la copia temporal verificada…");
        support.trialDelete();
    }
    private void complete(int free){
        if(!prefs().edit().remove(key).remove(key+"Record").remove(key+"Original")
                .remove(key+"Base").remove(key+"Copy").remove(key+"Free").remove(key+"Bytes").commit()){stop("journal not cleared");return;}
        Runnable confirmed = displayed && removed ? restored : null;
        String check=displayed ? "Pendiente de confirmación visual." : "Visualización sin confirmar.";
        finish("verified original restored and copy absent free="+free+" displayed="+displayed+" deleteRequested="+removed,
                "Original activa. Copia ausente. Espacio libre verificado: "+free+" bytes. "+check);
        if(confirmed!=null)confirmed.run();
    }
    private String record(byte[] p,int n){
        for(int i=0;i<n;i++)if(copy.equals(name(p,73+i*40)))
            return android.util.Base64.encodeToString(p,63+40*i,40,android.util.Base64.NO_WRAP);
        return "";
    }
    private static String name(byte[] p,int offset){
        int end=offset;
        while(end<offset+30 && p[end]!=0)end++;
        return new String(p,offset,end-offset,java.nio.charset.StandardCharsets.US_ASCII);
    }
}

