package cn.bailong.suiting;

import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.io.IOException;
import java.util.*;
import okhttp3.*;
import org.json.JSONObject;
import static cn.bailong.suiting.Cloud.json;

public final class Listener extends Service implements Stream.Output {
    static volatile Listener active;
    static volatile String snapshot="{}";
    static volatile Runnable screenUpdate;
    private final HandlerThread worker=new HandlerThread("SuiTing.Session");
    private Handler h;
    private Wrist wrist;
    private Notes db;
    private PowerManager.WakeLock lock;
    private Cloud cloud;
    private volatile WebSocket socket;
    private volatile Mic mic;
    private volatile Remote remote;
    private static final long ARM_MS=40*60*1000L;
    private long expires;
    private boolean armed, remoteMode, recordingStarted, sessionExists;
    private boolean shutter;
    private int keyDevice,keyCode;
    private long lastPress=-2000;
    private int device;
    private String deviceName;
    private volatile boolean destroyed;
    private Stream stream;
    private Stream.Batch batch;
    private Listening listening;
    private Listening.Window request;
    private final Deque<Listening.Answer> outgoing=new ArrayDeque<>();
    private String question="", evidence="";
    private int waitMs;
    private String lang, phase="connect", mode, status="正在连接", hint="", last="", kind="", src="", target="", prefix;
    private String latestSrc="",latestTr="";
    private long id, nextPush, connectedAt, lastSummaryMs, lastStart, seq;
    private int failures, epoch, count, seconds;
    private boolean lecture, ready, ended, busy, force, quick, automaticEnd;
    private volatile boolean stopping, closed;
    private final Map<String,String> untranslated = new LinkedHashMap<>();
    private final Set<String> linked = new HashSet<>();
    private final Set<String> translatedIds = new HashSet<>();
    private final Map<String,String> parentIds = new HashMap<>();
    private volatile Call pending;
    private String summarizing="";

    public IBinder onBind(Intent intent) { return null; }
    public void onCreate() {
        super.onCreate();
        wrist=new Wrist(this);
        worker.start(); h=new Handler(worker.getLooper());
        db=Notes.get(this);
        lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"suiting:record");
    }
    public int onStartCommand(Intent i,int flags,int startId) {
        String action=i==null?null:i.getAction();
        if("trigger".equals(action)) {
            if(active!=this) stopSelf();else run(this::trigger);
            return START_NOT_STICKY;
        }
        if("stop".equals(action) || "digest".equals(action) || "next".equals(action)) {
            if(active!=this) stopSelf();
            else if(!"stop".equals(action) && armed) return START_NOT_STICKY;
            else if("next".equals(action)) run(this::nextPassage);
            else run("stop".equals(action)?this::stopAudio:this::summarizeNow);
            return START_NOT_STICKY;
        }
        if(active!=null) return START_NOT_STICKY;
        if(!"listen".equals(action)) { stopSelf(); return START_NOT_STICKY; }
        remoteMode=armed=i.getBooleanExtra("remote",false);
        shutter=armed && i.getBooleanExtra("shutter",false);
        if(shutter) {
            keyDevice=i.getIntExtra("keyDevice",-1);keyCode=i.getIntExtra("keyCode",-1);
            if(keyDevice<=0 || keyCode<=0){stopSelf();return START_NOT_STICKY;}
            wrist.shutter();
        }
        device=i.getIntExtra("device",0);
        deviceName=device==0?"手机内置麦克风":i.getStringExtra("deviceName");
        if(armed) {
            status="等待手表";phase="armed";
            expires=SystemClock.elapsedRealtime()+ARM_MS;
        }
        int types=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        if(armed && !shutter) types|=ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
        try { startForeground(Wrist.SERVICE,wrist.running(status,false),types); }
        catch(RuntimeException ex) { snapshot=json("error","无法启动前台服务，请回到随听并检查录音权限").toString(); stopSelf(); return START_NOT_STICKY; }
        active=this;
        updateScreen();
        if(i.getBooleanExtra("listening",false)) {
            int pause=i.getIntExtra("waitMs",1600);
            waitMs=pause==0 || pause==3600?pause:1600;
            listening=new Listening(waitMs);
        }
        lecture=listening==null && i.getBooleanExtra("lecture",false);
        mode=listening!=null?"listening":lecture?"class":"talk";
        lang=listening==null && "en".equals(i.getStringExtra("lang"))?"en":"zh";
        seconds=lecture?Math.min(60,Math.max(10,i.getIntExtra("seconds",20))):0;
        quick=!lecture && i.getBooleanExtra("quick",true);
        batch=new Stream.Batch(seconds,quick);
        publish();
        run(armed?this::arm:this::begin);
        return START_NOT_STICKY;
    }
    private synchronized void arm() {
        if(destroyed || closed || !armed) return;
        try {
            if(!shutter) {
                remote=new Remote(this,h,key->run(()->mediaKey(key)),false);
                wrist.remote(remote);
            }
            status("armed","等待手表");
            delay(this::checkStandby,1000);
        } catch(RuntimeException ex) {fail("未能启动媒体播放，请暂停其他播放器后试键，或改用快门遥控");}
    }
    private void mediaKey(String key) {
        if(stopping) return;
        switch(key){
            case "下一首":trigger();break;
            case "暂停":case "停止":case "上一首":stopAudio();break;
            case "音频焦点已切换":
                if(armed) fail("其他应用接管了音频，已退出待命。可改用快门遥控");
                else {hint="其他应用接管了音频，已停止收音";stopAudio();}
                break;
        }
    }
    boolean isShutter(){return shutter;}
    boolean holdScreen(){return remoteMode && !stopping && !closed && !destroyed;}
    private static void updateScreen(){
        Runnable update=screenUpdate;
        if(update!=null)update.run();
    }
    boolean accepts(int deviceId,int code) {
        return shutter && deviceId==keyDevice && Shutter.matches(keyCode,code);
    }
    void press(int deviceId,int code) {
        if(!accepts(deviceId,code))return;
        long now=SystemClock.elapsedRealtime();
        run(()->{
            if(stopping || now-lastPress<1000)return;
            lastPress=now;
            if(armed)trigger();else stopAudio();
        });
    }
    private void checkStandby() {
        if(!armed || expired()) return;
        publish();
        delay(this::checkStandby,1000);
    }
    private boolean expired() {
        if(!armed || SystemClock.elapsedRealtime()<expires) return false;
        hint="遥控待命已到期，未收音";
        finish();
        return true;
    }
    private void trigger() {
        if(!armed || stopping || expired()) return;
        armed=false;
        status("connect","正在连接");
        begin();
    }
    private void begin() {
        if(destroyed || closed || stopping) return;
        try { cloud=new Settings(this).cloud(); }
        catch(Exception ex) { fail("读取密钥失败，请在设置里重新填写"); return; }
        synchronized(this) {
            if(destroyed) return;
            lock.acquire(123*60*1000L);
        }
        id=System.currentTimeMillis();
        lastStart=SystemClock.elapsedRealtime();
        db.start(id,mode,lang);
        sessionExists=true;
        connect();
        tick();
    }
    private synchronized void releaseRemote() {
        Remote old=remote;remote=null;
        wrist.remote(null);
        if(old!=null) old.close();
    }
    private void run(Runnable r) { delay(r,0); }
    private void delay(Runnable r,long ms) {
        h.postDelayed(()->{
            if(destroyed || closed) return;
            try { r.run(); }
            catch(Exception ex) { fail("本次听写发生错误，请检查手机存储及网络"); }
        },ms);
    }
    private void publish() {
        if(destroyed) return;
        snapshot=json("id",id,"phase",phase,"status",status,"hint",hint,"mode",mode,"lang",lang,
            "remote",remoteMode,"shutter",shutter,"automaticEnd",automaticEnd,
            "deviceName",deviceName,"standbyMs",armed?Math.max(0,expires-SystemClock.elapsedRealtime()):0,
            "source",src,"target",target,"note",last,"kind",kind,"count",count,"busy",busy,
            "level",mic==null?0:mic.level,"seconds",seconds,"latency",lastSummaryMs,
            "question",question,"evidence",evidence,"waitMs",waitMs,
            "passage",listening==null?0:listening.passage,
            "listeningStatus",listening==null?"":listening.status,
            "trimmed",listening!=null && listening.trimmed).toString();
    }
    private void status(String stage,String title) {
        phase=stage; status=title;
        Remote r=remote;
        if(r!=null) r.update(armed?"下一首开始":title+" · 上一首停止");
        wrist.status(title,stopping);
        publish();
    }
    private synchronized void connect() {
        final int version=++epoch;
        prefix=version+"/";
        ready=false;
        stream=new Stream(this);
        if(listening!=null)listening.resetBoundary();
        latestSrc=latestTr="";
        if(destroyed || stopping) return;
        socket=cloud.open(new WebSocketListener(){
            public void onMessage(WebSocket ws,String data) {
                run(()->{
                    if(ws!=socket || version!=epoch) return;
                    try { receive(ws,new JSONObject(data)); }
                    catch(org.json.JSONException e) { fail("服务返回的事件格式异常"); }
                });
            }
            public void onClosing(WebSocket ws,int code,String reason) {
                ws.close(1000,null);
                run(()->{ if(ws==socket) lost(0); });
            }
            public void onFailure(WebSocket ws,Throwable err,Response response) {
                run(()->{ if(ws==socket) lost(response==null?0:response.code()); });
            }
        });
        delay(()->{ if(!ready && epoch==version && !stopping) lost(0); },12000);
    }
    private void receive(WebSocket ws,JSONObject event) {
        String type=event.optString("type");
        if(listening!=null) {
            if(type.equals("input_audio_buffer.speech_started") || type.equals("conversation.item.input_audio_transcription.delta"))
                listening.speech(true,SystemClock.elapsedRealtime());
            else if(type.equals("input_audio_buffer.speech_stopped")) listening.speech(false,SystemClock.elapsedRealtime());
        }
        if(!event.isNull("code") && !event.optString("code").isEmpty() && !"200".equals(event.optString("code"))) {
            fail("百炼返回错误 "+Stream.clip(event.optString("code").replaceAll("[^A-Za-z0-9_.-]",""),45)+"，请检查模型权限与配置");
            return;
        }
        switch(type) {
            case "session.created":
                if(!stopping) ws.send(Cloud.session(lang,lecture)); break;
            case "session.updated":
                if(stopping || ready || destroyed) break;
                ready=true;
                connectedAt=SystemClock.elapsedRealtime();
                synchronized(this) {
                    if(destroyed) return;
                    status("routing","正在确认麦克风");
                    mic=new Mic(this,ws,device,deviceName,()->run(()->{
                        if(ws!=socket || stopping) return;
                        status("live","正在听写");
                        if(remoteMode && !recordingStarted) wrist.send("随听 · 已开始收音",deviceName+(shutter?" · 前台再按快门停止":" · 上一首停止"));
                        recordingStarted=true;
                    }),()->run(()->{
                        if(ws==socket && !stopping) fail(device==0?"未确认手机麦克风，请检查通话和录音占用":
                            "未确认所选蓝牙麦克风，已停止。请检查通话连接或改选手机");
                    }),()->run(()->{
                        if(ws==socket && !stopping) fail("无法收音，请检查录音权限、收音设备和麦克风占用");
                    }),()->run(()->{ if(ws==socket && !stopping) lost(0); }));
                    mic.start();
                    delay(()->{if(ws==socket && !stopping && "routing".equals(phase)) fail("麦克风连接超时，请检查收音设备");},8000);
                }
                break;
            case "session.finished":
                stream.event(event);
                ready=false; socket=null; ws.close(1000,null);
                if(stopping) drain(); else lost(0);
                break;
            case "error":
                JSONObject error=event.optJSONObject("error");
                String code=error==null?"":error.optString("code").replaceAll("[^A-Za-z0-9_.-]","");
                if(code.toLowerCase(Locale.ROOT).contains("timeout") || code.contains("ServerError")) lost(0);
                else fail("百炼拒绝请求 "+Stream.clip(code,45)+"，请检查空间、额度和模型权限");
                break;
            case "conversation.item.input_audio_transcription.failed":
                hint="有一段原文识别失败"; publish(); break;
            default:
                stream.event(event);
                JSONObject resp=event.optJSONObject("response");
                if("response.done".equals(type) && resp!=null && "failed".equals(resp.optString("status"))) {
                    hint="有一段未能翻译"; publish();
                }
        }
    }
    private void mute() {
        Mic m=mic;
        if(m!=null) { m.halt(); mic=null; }
    }
    private synchronized void disconnect() {
        mute(); ready=false; epoch++;
        WebSocket ws=socket; socket=null;
        if(ws!=null) ws.cancel();
    }
    private void lost(int code) {
        disconnect();
        if(stopping) { hint="连接中断，末句可能不完整"; drain(); return; }
        if((code>=400 && code<500) || ++failures>4) { fail(Cloud.message(code)+"，听写已停止"); return; }
        hint="断网期间不录音，部分内容可能缺失";
        status("connect","正在重连 · "+failures+"/4");
        delay(()->{ if(!stopping) connect(); },500L<<(failures-1));
    }
    private void tick() {
        long now=SystemClock.elapsedRealtime();
        if(ready && now-connectedAt>15000) failures=0;
        if(!stopping && now-lastStart>=120*60*1000L) { hint="已到单次 120 分钟上限"; stopAudio(); }
        flush();
        publish();
        delay(this::tick,160);
    }

    public void pair(String t,String s) {
        String source=prefix+s, tr=prefix+t;
        db.pair(id,tr,source);
        if(listening!=null) return;
        parentIds.put(tr,source);
        if(translatedIds.contains(tr)) mark(source);
    }
    private void mark(String source) {
        linked.add(source); untranslated.remove(source);
    }
    public void text(String type,String item,String source,String text,boolean done) {
        if(automaticEnd || closed)return;
        boolean tr="translation".equals(type);
        if(listening!=null && !stopping && done && !tr) {
            int cut=listening.endOffset(text,SystemClock.elapsedRealtime());
            if(cut>=0){
                mute();
                automaticEnd=true;
                hint="已识别听力结束语，收音和翻译已停止";
                text=text.substring(0,cut).trim();
                if(text.isEmpty()){
                    if(latestSrc.equals(prefix+item))src=latestSrc="";
                    stopAudio();return;
                }
            }
        }
        String key=prefix+item, ref=source.isEmpty()?"":prefix+source;
        if(tr) {
            if(!done || latestTr.isEmpty() || latestTr.equals(key)) target=text;
            if(!done) latestTr=key;
            if(done && latestTr.equals(key)) latestTr="";
        } else {
            if(!done || latestSrc.isEmpty() || latestSrc.equals(key)) src=text;
            if(!done) latestSrc=key;
            if(done && latestSrc.equals(key)) latestSrc="";
        }
        if(done) {
            db.save(id,type,key,ref,text);
            if(listening!=null) {
                if(!tr) listening.add(text,SystemClock.elapsedRealtime());
            } else if(tr) {
                translatedIds.add(key);
                String match=parentIds.getOrDefault(key,ref);
                if(!match.isEmpty()) mark(match);
                batch.add(text,SystemClock.elapsedRealtime());
                flush();
            } else if(!linked.contains(key)) {
                untranslated.put(key,text);
                delay(()->fallback(key),7000);
            }
        }
        if(automaticEnd)stopAudio();else publish();
    }
    private void fallback(String key) {
        String line=untranslated.remove(key);
        if(line==null) return;
        hint="个别句子没有译文，已用原文整理";
        batch.add(line,SystemClock.elapsedRealtime());
        force=true;
    }
    private void summarizeNow() {
        if(listening!=null) {
            if(!busy && !stopping) {listening.ask();flush();publish();}
            return;
        }
        if(batch.empty()) { hint=busy?"正在生成速记":"还没有新的完整句子"; publish(); return; }
        force=true; flush();
    }
    private void flush() {
        long now=SystemClock.elapsedRealtime();
        if(busy || closed) return;
        if(listening!=null) {flushListening(now);return;}
        if(batch.empty()) { if(ended) finish(); return; }
        if(!ended && !force && (!batch.ready(now) || now<nextPush)) return;
        String block=batch.take();
        boolean direct=batch.straight(block) && !force;
        force=false;
        if(direct) { post("quick",block,0); if(ended) finish(); return; }
        busy=true; summarizing=block; publish();
        pending=cloud.digest(block,lecture,new Callback(){
            public void onFailure(Call call,IOException ex) { result(null,"摘要网络超时"); }
            public void onResponse(Call call,Response response) {
                try(Response r=response) { result(Cloud.readSummary(r),""); }
                catch(IOException ex) { result(null,response.isSuccessful()?"摘要不可用":Cloud.message(response.code())); }
            }
            private void result(String note,String reason) {
                run(()->{
                    pending=null; busy=false; summarizing="";
                    if(note==null) hint=reason+"，本条改发原文或译文摘录";
                    post(note==null?"excerpt":"summary", note==null?Stream.clip(block.replace('\n',' '),64):note,
                        SystemClock.elapsedRealtime()-now);
                    flush();
                });
            }
        });
    }
    private void nextPassage() {
        if(listening==null || stopping) return;
        request=null;
        if(pending!=null) pending.cancel();
        pending=null;busy=false;
        listening.next();
        while(!outgoing.isEmpty()) displayAnswer(outgoing.removeFirst());
        question=evidence=src=target=last=kind="";
        hint="";lastSummaryMs=0;
        publish();
    }
    private void flushListening(long now) {
        if(!outgoing.isEmpty()) {
            if(now>=nextPush) displayAnswer(outgoing.removeFirst());
            if(!outgoing.isEmpty()) return;
        }
        if(!ended && (!ready || stopping)) return;
        if(!listening.ready(now,ended)) {
            if(ended) {
                if(count==0 && hint.isEmpty()) hint="本次没有可确认的听力答案。"+listening.status;
                finish();
            }
            return;
        }
        final Listening.Window w=listening.begin();
        request=w;busy=true;publish();
        pending=cloud.answer(w.input(),new Callback(){
            public void onFailure(Call call,IOException ex) { result(null,"答题网络异常"); }
            public void onResponse(Call call,Response response) {
                try(Response r=response) {result(Cloud.readCompletion(r),"");}
                catch(IOException ex) {result(null,ex.getMessage());}
            }
            private void result(String raw,String message) {
                run(()->{
                    if(request!=w) return;
                    request=null;pending=null;busy=false;
                    lastSummaryMs=SystemClock.elapsedRealtime()-now;
                    if(raw==null) listening.failed(w,message);
                    else {
                        try {outgoing.addAll(listening.complete(w,raw));}
                        catch(IOException ex) {listening.failed(w,ex.getMessage());}
                    }
                    flush();publish();
                });
            }
        });
    }
    private void displayAnswer(Listening.Answer a) {
        nextPush=SystemClock.elapsedRealtime()+1500;
        String ref="answer/"+(++seq);
        question=a.question;evidence=a.evidence;last=a.brief();kind="answer";count++;
        db.save(id,"answer",ref,ref,last);
        db.save(id,"question",ref,ref,question);
        db.save(id,"evidence",ref,ref,evidence);
        if(wrist.allowed()) wrist.send("听力参考 · "+count,last);
        else hint="通知已关闭，听力答案仅保存在手机";
        publish();
    }
    private void post(String type,String note,long elapsed) {
        nextPush=SystemClock.elapsedRealtime()+1800;
        if(note.equals(last)) return;
        last=note; kind=type; count++; lastSummaryMs=elapsed;
        db.save(id,type,"note/"+(++seq),"",note);
        String title=type.equals("quick")?"即时译文":type.equals("excerpt")?"片段摘录":lecture?"课堂重点":"交流摘要";
        if(wrist.allowed()) wrist.send(title+" · "+count,note);
        else hint="通知已关闭，速记仅保存在手机";
        publish();
    }
    private void stopAudio() {
        if(stopping) return;
        if(armed) {hint="已取消遥控待命，未收音";finish();return;}
        stopping=true; mute();updateScreen();
        if(remoteMode) {
            releaseRemote();
        }
        if(automaticEnd) wrist.send("随听 · 听力结束","已识别结束语，收音和翻译已停止");
        else if(remoteMode) wrist.send("随听 · 已停止",recordingStarted?"收音结束，遥控已退出":"已取消连接，未收音");
        status("ending","已停止收音");
        if(automaticEnd){
            // The closing announcement is the boundary. Ignore later ASR and translation events,
            // but let the independent answer queue finish the last question.
            WebSocket ws=socket;
            socket=null;ready=false;epoch++;
            if(ws!=null){
                ws.send("{\"type\":\"session.finish\"}");
                if(!ws.close(1000,null))ws.cancel();
            }
            drain();
            return;
        }
        if(ready && socket!=null && socket.send("{\"type\":\"session.finish\"}")) {
            delay(()->{ if(!ended) { hint="末句等待超时，可能不完整"; disconnect(); drain(); } },9000);
        } else { disconnect(); drain(); }
    }
    private void drain() {
        if(ended) return;
        ended=true;
        for(String s:new ArrayList<>(untranslated.keySet())) fallback(s);
        flush();
    }
    private void fail(String reason) {
        mute();
        if(remoteMode || device!=0) {
            try {wrist.send("随听 · 未在收音",reason);} catch(RuntimeException ignored) {}
        }
        // A terminal network error must not erase the last classroom window.
        if(batch!=null && (!batch.empty() || !summarizing.isEmpty())) {
            String rest=(summarizing+" "+batch.take()).trim().replace('\n',' ');
            try { post("excerpt",Stream.clip(rest,64),0); } catch(RuntimeException ignored) {}
        }
        hint=reason; status="听写中断"; finish();
    }
    private void finish() {
        if(closed) return;
        closed=true;armed=false;disconnect();releaseRemote();updateScreen();
        if(pending!=null) pending.cancel();
        try { if(sessionExists) db.finish(id); } catch(Exception ex) { hint="本机存储异常，请检查记录"; }
        phase="done";
        if(stopping) status="听写结束";
        busy=false; publish();
        stopSelf();
    }
    public synchronized void onDestroy() {
        destroyed=true;
        if(active==this) active=null;
        updateScreen();
        h.removeCallbacksAndMessages(null);
        releaseRemote();
        disconnect();
        if(pending!=null) pending.cancel();
        worker.quitSafely();
        if(lock.isHeld()) lock.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
