package cn.bailong.suiting;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import okhttp3.*;
import org.json.JSONObject;
import static cn.bailong.suiting.Cloud.json;

public final class Home extends Activity {
    private WebView web;
    private Wrist wrist;
    private cn.bailong.suiting.Settings config;
    private Notes db;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicBoolean probing=new AtomicBoolean();
    private volatile WebSocket probe;
    private volatile Call check;
    private volatile String info="";
    private Intent requested;
    private long exporting;
    private static final int START=101, TEST=102, WRITE=103;
    private boolean resumed;
    private volatile String trialText="";
    private volatile boolean trialReady;
    private Remote trialPlayer;
    private String trialMode="";
    private int trialDevice,trialCode,trialPrevious,trialCount;
    private long trialEnd;
    private final Runnable timeout=()->endTrial("试键已结束，未开启收音");
    private final Runnable screenObserver=()->runOnUiThread(()->{if(resumed)keepScreen();});

    private void endTrial(String text) {
        main.removeCallbacks(timeout);
        if(trialPlayer!=null){
            trialPlayer.close();trialPlayer=null;
            wrist.trial(null);
        }
        trialMode="";trialDevice=trialCode=trialPrevious=trialCount=0;trialReady=false;trialText=text;
        keepScreen();
    }
    private void keepScreen() {
        Listener l=Listener.active;
        web.setKeepScreenOn(resumed && (!trialMode.isEmpty() || (l!=null && l.holdScreen())));
    }
    private void trial(String mode) {
        endTrial("");
        if(!resumed || Listener.active!=null || probing.get() || !("music".equals(mode)||"shutter".equals(mode)))return;
        trialMode=mode;
        trialEnd=SystemClock.elapsedRealtime()+60000;
        main.postDelayed(timeout,60000);
        keepScreen();
        if("shutter".equals(mode)){
            trialText="等候快门按键 · 60 秒内试按一次";
            return;
        }
        try {
            trialPlayer=new Remote(this,main,key->{
                if("音频焦点已切换".equals(key)){
                    endTrial("音频被其他应用接管，请暂停其他播放器后再试");
                } else if("暂停".equals(key) || "停止".equals(key)){
                    endTrial("已收到「"+key+"」，试键结束。可重新测试下一首");
                } else {
                    trialReady="下一首".equals(key);
                    trialText="已收到「"+key+"」"+(trialReady?" · 未收音":"，请再试下一首");
                }
            },true);
            wrist.trial(trialPlayer);
            trialText="手机已启动无声播放 · 等待下一首按键";
        } catch(RuntimeException ex) {endTrial("手机无法启动媒体控制，请暂停其他播放器或改试快门");}
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if(resumed && hasWindowFocus() && Shutter.eligible(event)){
            int device=event.getDeviceId(),code=event.getKeyCode();
            Listener l=Listener.active;
            if(l!=null && l.accepts(device,code)){
                if(Shutter.firstDown(event))l.press(device,code);
                return true;
            }
            if(l==null && "shutter".equals(trialMode) && SystemClock.elapsedRealtime()<trialEnd){
                if(trialReady && (device!=trialDevice || !Shutter.matches(trialCode,code)))
                    return super.dispatchKeyEvent(event);
                if(Shutter.firstDown(event)){
                    if(!trialReady){trialDevice=device;trialCode=code;}
                    trialText=Shutter.feedback(++trialCount,trialPrevious,code);
                    trialPrevious=code;
                    trialReady=true;
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        wrist=new Wrist(this); db=Notes.get(this); config=new cn.bailong.suiting.Settings(this);
        if(b!=null) exporting=b.getLong("export");
        web=new WebView(this);
        web.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        web.setSaveEnabled(false);
        WebSettings opts=web.getSettings();
        opts.setJavaScriptEnabled(true);
        opts.setAllowFileAccess(false); opts.setAllowContentAccess(false);
        opts.setBlockNetworkLoads(true); opts.setDomStorageEnabled(false);
        opts.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.setWebViewClient(new WebViewClient(){
            public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request) { return true; }
            public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest req) {
                String u=req.getUrl().toString();
                if(u.matches("file:///android_asset/(index.html|app.js|style.css)")) return null;
                return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
            }
        });
        web.addJavascriptInterface(new Bridge(),"Phone");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }
    protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putLong("export",exporting); }
    protected void onResume() {
        super.onResume(); resumed=true;
        Listener.screenUpdate=screenObserver;
        keepScreen();
    }
    protected void onPause() {
        resumed=false;
        if(Listener.screenUpdate==screenObserver)Listener.screenUpdate=null;
        keepScreen();super.onPause();
    }
    protected void onStop() {
        if(!trialMode.isEmpty())endTrial("已离开随听，请重新试键");
        super.onStop();
    }
    protected void onDestroy() {
        endTrial("");
        probing.set(false);
        if(probe!=null) probe.cancel();
        if(check!=null) check.cancel();
        web.removeJavascriptInterface("Phone");
        web.destroy();
        super.onDestroy();
    }
    public void onBackPressed() {
        web.evaluateJavascript("typeof back==='function' && back()",v->{ if(!"true".equals(v)) moveTaskToBack(true); });
    }
    private void say(String s) { runOnUiThread(()->Toast.makeText(getApplicationContext(),s,Toast.LENGTH_LONG).show()); }
    private void ask(Intent intent,int what) {
        requested=intent;
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},what); return;
        }
        if(what==START && checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},START); return;
        }
        act(what);
    }
    public void onRequestPermissionsResult(int code,String[] permissions,int[] grants) {
        super.onRequestPermissionsResult(code,permissions,grants);
        if((code!=TEST && code!=START) || requested==null) return;
        if(grants.length==0 || grants[0]!=PackageManager.PERMISSION_GRANTED) {
            say("请在应用权限里允许"+(Manifest.permission.RECORD_AUDIO.equals(permissions[0])?"麦克风":"通知")+"后重试");
            requested=null; return;
        }
        ask(requested,code);
    }
    private void act(int what) {
        Intent i=requested; requested=null;
        if(!wrist.allowed()) { say("请先开启随听的「手表速记」通知"); return; }
        if(what==TEST) {
            say("5 秒后发出，请回到桌面或锁屏并查看手表");
            final Wrist sender=new Wrist(getApplicationContext());
            main.postDelayed(()->sender.send("随听 · 通知测试","收到这条消息，说明手表通知已接通。"),5000);
        } else if(i!=null && Listener.active==null) {
            try { startForegroundService(i); }
            catch(RuntimeException ex) { say("启动失败，请在前台重试并检查录音权限"); }
        }
    }
    private void probeDone(String text) {
        if(probing.compareAndSet(true,false)) info=text;
    }
    private void testCloud() {
        if(!probing.compareAndSet(false,true)) return;
        info="正在检查实时翻译…";
        final Cloud cloud;
        try { cloud=config.cloud(); } catch(Exception ex) { probeDone("请先重新保存密钥"); return; }
        probe=Cloud.WS.newWebSocket(cloud.liveRequest(),new WebSocketListener(){
            boolean accepted=false;
            public void onMessage(WebSocket ws,String data) {
                if(!probing.get() || ws!=probe) return;
                try {
                    JSONObject o=new JSONObject(data);
                    switch(o.optString("type")) {
                        case "session.created": ws.send(Cloud.session("zh",false)); break;
                        case "session.updated":
                            if(accepted) return;
                            accepted=true; ws.send("{\"type\":\"session.finish\"}");
                            info="实时通道已连接，正在检查摘要…";
                            check=Cloud.HTTP.newCall(cloud.summaryRequest("明天九点到图书馆。",false));
                            check.enqueue(new Callback(){
                                public void onFailure(Call call,IOException ex) { if(call==check) probeDone("实时连接正常，摘要网络异常"); }
                                public void onResponse(Call call,Response response) {
                                    try(Response r=response) {
                                        if(call!=check) return;
                                        Cloud.readSummary(r); probeDone("已通过实时握手和示例摘要测试，尚未测试收音");
                                    } catch(IOException err) { probeDone("实时连接正常，"+err.getMessage()); }
                                }
                            });
                            break;
                        case "session.finished": ws.close(1000,null); break;
                        case "error": ws.cancel(); probeDone("请检查实时翻译模型权限、地域及参数"); break;
                    }
                } catch(Exception ex) { ws.cancel(); probeDone("服务响应异常"); }
            }
            public void onFailure(WebSocket ws,Throwable ex,Response res) {
                if(ws==probe && !accepted) probeDone(Cloud.message(res==null?0:res.code()));
            }
        });
        final WebSocket current=probe;
        main.postDelayed(()->{
            if(probe==current) { probeDone("测试超时，请检查网络与北京业务空间"); current.cancel(); }
        },24000);
    }

    public final class Bridge {
        @JavascriptInterface public void prefs(String mode,String lang,int seconds,boolean quick,int waitMs) {
            getSharedPreferences("ui",MODE_PRIVATE).edit().putString("mode",mode).putInt("waitMs",waitMs).putString("lang",lang)
                .putInt("seconds",seconds).putBoolean("quick",quick).apply();
        }
        @JavascriptInterface public String settings() {
            android.content.SharedPreferences p=getSharedPreferences("ui",MODE_PRIVATE);
            return json("ws",config.workspace(),"ready",config.ready(),"remember",config.saved(),"alerts",wrist.allowed(),
                "mode",p.getString("mode",p.getBoolean("lecture",false)?"class":"talk"),"waitMs",p.getInt("waitMs",1600),
                "lang",p.getString("lang","zh"),
                "seconds",p.getInt("seconds",20),"quick",p.getBoolean("quick",true)).toString();
        }
        @JavascriptInterface public String state() {
            return json("active",Listener.active!=null,"snapshot",Listener.snapshot,"probe",info,"checking",probing.get(),
                "trialText",trialText,"trialReady",trialReady).toString();
        }
        @JavascriptInterface public void testRemote(String type) {runOnUiThread(()->trial(type));}
        @JavascriptInterface public String workspaceInfo(String address) {
            try { return json("id",Cloud.workspaceId(address)).toString(); }
            catch(IllegalArgumentException ex) { return json("error",ex.getMessage()).toString(); }
        }
        @JavascriptInterface public String save(String space,String key,boolean remember) {
            if(Listener.active!=null || probing.get()) return "请先结束听写或测试";
            try { config.save(space,key.trim(),remember); info=""; return ""; }
            catch(IllegalArgumentException ex) { return ex.getMessage(); }
            catch(Exception ex) { return "保存失败，请重新填写密钥，或关闭记住密钥重试"; }
        }
        @JavascriptInterface public void forget() {
            if(Listener.active==null && !probing.get()) { config.forget(); info=""; }
        }
        @JavascriptInterface public void probeCloud() {
            if(Listener.active==null) testCloud();
        }
        @JavascriptInterface public void notifyTest() { runOnUiThread(()->ask(new Intent(),TEST)); }
        @JavascriptInterface public void options(boolean alerts) {
            runOnUiThread(()->{
                Intent i=alerts?new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()):
                    new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()));
                try { startActivity(i); } catch(RuntimeException e) { say("请在系统设置里打开随听的应用信息"); }
            });
        }
        @JavascriptInterface public String inputs() {return Inputs.available(Home.this);}
        @JavascriptInterface public void start(String mode,String lang,int seconds,boolean quick,int waitMs,
                                                boolean remote,int device,String deviceName,boolean shutter) {
            runOnUiThread(()->{
                if(!resumed || !config.ready() || probing.get() || Listener.active!=null) return;
                if(shutter && (!remote || !"shutter".equals(trialMode) || !trialReady || trialDevice<=0 ||
                    SystemClock.elapsedRealtime()>=trialEnd || InputDevice.getDevice(trialDevice)==null)){
                    endTrial("");say("快门试键已失效，请重新试按");return;
                }
                Intent i=new Intent(Home.this,Listener.class).setAction("listen").putExtra("lecture","class".equals(mode))
                    .putExtra("shutter",shutter).putExtra("keyDevice",trialDevice).putExtra("keyCode",trialCode)
                    .putExtra("remote",remote).putExtra("device",device).putExtra("deviceName",deviceName)
                    .putExtra("listening","listening".equals(mode)).putExtra("waitMs",waitMs)
                    .putExtra("lang",lang).putExtra("seconds",seconds).putExtra("quick",quick);
                endTrial("");ask(i,START);
            });
        }
        @JavascriptInterface public void standby() {
            runOnUiThread(()->{
                if(resumed && Listener.active!=null) startService(new Intent(Home.this,Listener.class).setAction("trigger"));
            });
        }
        @JavascriptInterface public void nextPassage() {
            runOnUiThread(()->{
                if(Listener.active!=null) startService(new Intent(Home.this,Listener.class).setAction("next"));
            });
        }
        @JavascriptInterface public void control(boolean stop) {
            runOnUiThread(()->{
                if(Listener.active!=null) startService(new Intent(Home.this,Listener.class).setAction(stop?"stop":"digest"));
            });
        }
        @JavascriptInterface public String sessions() { return db.list().toString(); }
        @JavascriptInterface public String lines(String id) {
            try { return db.lines(Long.parseLong(id),false).toString(); }
            catch(Exception ex) { return "[]"; }
        }
        @JavascriptInterface public void delete(String id) {
            if(Listener.active==null && id.matches("[0-9]{10,16}")) {
                db.delete(Long.parseLong(id)); wrist.clear();
                try { if(new JSONObject(Listener.snapshot).optLong("id")==Long.parseLong(id)) Listener.snapshot="{}"; }
                catch(Exception ignored) {}
            }
        }
        @JavascriptInterface public void exportNotes(String id) {
            if(Listener.active!=null || !id.matches("[0-9]{10,16}")) return;
            runOnUiThread(()->{
                exporting=Long.parseLong(id);
                Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json").putExtra(Intent.EXTRA_TITLE,"SuiTing-"+id+".json");
                try { startActivityForResult(save,WRITE); } catch(RuntimeException ex) { say("没有可用的文件管理器"); }
            });
        }
    }
    protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if(code!=WRITE || result!=RESULT_OK || data==null || data.getData()==null || exporting==0) return;
        long id=exporting; exporting=0;
        Uri uri=data.getData();
        new Thread(()->{
            try {
                byte[] bytes=db.export(id).getBytes(StandardCharsets.UTF_8);
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")) { out.write(bytes); }
                say("已导出所选速记，不含录音和完整听写");
            } catch(Exception ex) { say("无法导出，请检查速记和存储位置"); }
        },"SuiTing.Export").start();
    }
}
