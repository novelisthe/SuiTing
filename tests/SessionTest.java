package cn.bailong.suiting;
import android.content.Intent;
import static android.os.Handler.advance;
import static cn.bailong.suiting.Cloud.json;
import java.util.*;
import java.io.IOException;
import okhttp3.*;
import okio.ByteString;
import org.json.*;

class Socket implements WebSocket {
    boolean closed;
    WebSocketListener events;
    List<String> sent=new ArrayList<>();
    Socket(WebSocketListener e){events=e;}
    public Request request(){return null;}
    public long queueSize(){return 0;}
    public boolean send(String s){sent.add(s);return true;}
    public boolean send(ByteString b){return false;}
    public boolean close(int code,String reason){closed=true;return true;}
    public void cancel(){}
    void emit(String type,Object... args){
        JSONObject e=json(args);e.put("type",type);events.onMessage(this,e.toString());advance(0);
    }
    void handshake(){
        emit("session.created");assert sent.get(0).contains("session.update");assert !Mic.on;
        emit("session.updated");assert Mic.on;
    }
    void say(String id,String text){
        emit("conversation.item.created","previous_item_id","s"+id,"item",json("role","assistant","id",id));
        emit("conversation.item.input_audio_transcription.completed","item_id","s"+id,"transcript","Original "+id);
        emit("response.text.done","item_id",id,"text",text);
    }
    void hear(String id,String text){
        emit("conversation.item.input_audio_transcription.completed","item_id",id,"transcript",text);
    }
}
class Gateway extends Cloud {
    Socket socket; Callback cb; String input;int requests;
    int answers;
    Call answer(String block,Callback c){
        answers++;cb=c;input=block;return null;
    }
    Gateway(){super("ws-fixture","dummy-secret");}
    WebSocket open(WebSocketListener events){return socket=new Socket(events);}
    Call digest(String block,boolean lecture,Callback c){
        requests++;cb=c;input=block;return null;
    }
    void result(String text)throws Exception{
        String data=json("choices",new JSONArray().put(json("message",json("content",text)))).toString();
        Response r=new Response.Builder().request(liveRequest()).code(200).protocol(Protocol.HTTP_1_1).message("ok")
            .body(ResponseBody.create(data,MediaType.get("application/json"))).build();
        cb.onResponse(null,r);advance(0);
    }
}
class Settings {
    static Gateway g;
    Settings(Listener l){}
    Cloud cloud(){return g=new Gateway();}
}
class Notes {
    static final List<String> saved=new ArrayList<>();
    static Notes get(Listener l){saved.clear();return new Notes();}
    void start(long id,String mode,String lang){}
    void pair(long id,String target,String source){}
    void save(long id,String type,String key,String ref,String text){saved.add(type+" "+text);}
    void finish(long id){}
}
class Wrist {
    void shutter(){}
    void remote(Remote r){}
    static int SERVICE=7;
    static List<String> sent=new ArrayList<>();
    Wrist(Listener l){sent.clear();}
    Object running(String t,boolean s){return t;}
    void status(String t,boolean s){}
    boolean allowed(){return true;}
    void send(String t,String text){sent.add(text);}
}
class Remote {
    static Remote instance;
    Runnable start,stop;
    boolean released;
    java.util.function.Consumer<String> key;
    Remote(Listener l,android.os.Handler h,java.util.function.Consumer<String> sender,boolean test){
        instance=this;key=sender;start=()->key.accept("下一首");stop=()->key.accept("上一首");
    }
    void update(String title){}
    void close(){released=true;}
}
class Mic {
    int level;
    static boolean on;
    static Runnable mismatch;
    Runnable live;
    Mic(Listener l,WebSocket ws,int device,String name,Runnable started,Runnable wrong,Runnable a,Runnable b){
        live=started; mismatch=wrong;
    }
    void start(){on=true;live.run();}
    void halt(){on=false;}
}
public class SessionTest {
    // The Activity delegates an unhandled key to Android. Only consumed presses reach Listener.press.
    static boolean dispatch(Listener s,int device,int code) {
        if(!s.accepts(device,code))return false;
        s.press(device,code);advance(0);return true;
    }
    static void shutterPair(int learned,int start,int stop) {
        Settings.g=null;
        Listener s=new Listener();s.onCreate();
        s.onStartCommand(new Intent("listen",false).shutter(learned),0,1);advance(0);
        assert s.isShutter() && !Mic.on && Settings.g==null;
        assert !dispatch(s,41,start) && !dispatch(s,41,stop);
        assert !dispatch(s,42,learned==27?24:27);
        assert !Mic.on && Settings.g==null;
        assert dispatch(s,42,start):"First shutter press forwarded to system, learned="+learned+" key="+start;
        assert Settings.g!=null;Settings.g.socket.handshake();assert Mic.on;
        advance(50);assert dispatch(s,42,stop) && Mic.on; // a bounce must not stop capture
        advance(1500);
        assert dispatch(s,42,stop) && !Mic.on;
        Settings.g.socket.emit("session.finished");assert s.stopped;s.onDestroy();
        System.out.println("Shutter: calibrated "+learned+", first press "+start+" starts, next "+stop+" stops. No volume fallback.");
    }
    static Listener arm()throws Exception{
        Settings.g=null;
        Listener s=new Listener();s.onCreate();
        s.onStartCommand(new Intent("listen",false).remote(),0,1);advance(0);
        assert !Mic.on && Settings.g==null && !s.stopped;
        assert new JSONObject(Listener.snapshot).getString("phase").equals("armed");
        return s;
    }
    static void wearable()throws Exception{
        Listener s=arm();
        Remote first=Remote.instance;
        first.key.accept("播放");advance(0);
        assert Settings.g==null && !Mic.on && s.types==3;
        advance(15*60*1000);assert !s.stopped && s.holdScreen() && Settings.g==null;
        assert new JSONObject(Listener.snapshot).getLong("standbyMs")==25*60*1000;
        advance(25*60*1000-1);assert !s.stopped && s.holdScreen() && !Mic.on;
        advance(1);assert s.stopped && !s.holdScreen() && first.released && !Mic.on && Settings.g==null;
        first.start.run();advance(0);assert Settings.g==null;s.onDestroy();
        s=arm();Remote.instance.stop.run();advance(0);
        assert s.stopped && Settings.g==null && !Mic.on && Remote.instance.released;s.onDestroy();
        s=arm();Remote r=Remote.instance;advance(60000);
        assert Settings.g==null && Notes.saved.isEmpty();
        r.start.run();advance(0);Socket socket=Settings.g.socket;
        r.start.run();advance(0);assert socket==Settings.g.socket && !Mic.on;
        socket.handshake();assert Mic.on && Wrist.sent.get(0).contains("上一首");
        socket.say("a","翻译结果");assert Wrist.sent.contains("翻译结果");
        r.stop.run();advance(0);assert !Mic.on && r.released;
        socket.emit("session.finished");assert s.stopped;
        r.start.run();advance(0);assert !Mic.on;s.onDestroy();
        s=arm();s.onStartCommand(new Intent("trigger",false),0,2);advance(0);
        Settings.g.socket.handshake();assert Mic.on;
        Mic.mismatch.run();advance(0);assert !Mic.on && s.stopped && Remote.instance.released;
        s.onDestroy();
        s=arm();Remote.instance.start.run();advance(0);Remote.instance.stop.run();advance(0);
        assert !Mic.on && s.stopped;s.onDestroy();
        s=arm();Remote.instance.key.accept("音频焦点已切换");advance(0);
        assert s.stopped && Settings.g==null && Remote.instance.released;s.onDestroy();
        s=arm();Remote.instance.key.accept("暂停");advance(0);
        assert s.stopped && Settings.g==null && Remote.instance.released;s.onDestroy();
        Remote.instance=null;
        s=new Listener();s.onCreate();
        s.onStartCommand(new Intent("listen",false).shutter(),0,1);advance(0);
        assert s.isShutter() && s.types==1 && Remote.instance==null && !Mic.on;
        s.press(42,27);s.press(41,24);s.press(41,25);advance(0);assert Settings.g==null;
        s.press(42,24);advance(0);Settings.g.socket.handshake();
        s.press(42,24);advance(1001);
        assert Mic.on && Wrist.sent.get(0).contains("快门");
        s.press(42,24);advance(0);assert !Mic.on;
        Settings.g.socket.emit("session.finished");assert s.stopped;s.onDestroy();
        System.out.println("Watch keys passed: play ignored, focus loss, pause, shutter only on tested key and device, debounce and stop.");
        System.out.println("Standby passed: timeout, no cloud or mic before start, duplicates, stop, phone fallback, mismatch and stale keys.");
    }
    static Listener start(boolean lecture){
        Listener s=new Listener();s.onCreate();s.onStartCommand(new Intent("listen",lecture),0,0);
        advance(0);Settings.g.socket.handshake();return s;
    }
    static void stop(Listener l){
        l.onStartCommand(new Intent("stop",false),0,2);advance(0);assert !Mic.on;
    }
    static Listener practice(int waitMs){
        Listener s=new Listener();s.onCreate();s.onStartCommand(new Intent("listen",waitMs),0,1);
        advance(0);Settings.g.socket.handshake();return s;
    }
    static void cutoff()throws Exception{
        List<Boolean> screen=new ArrayList<>();
        Listener.screenUpdate=()->screen.add(Listener.active!=null && Listener.active.holdScreen());
        Settings.g=null;
        Listener s=new Listener();s.onCreate();
        s.onStartCommand(new Intent("listen",1600).shutter(),0,1);advance(0);
        assert s.holdScreen() && screen.equals(Arrays.asList(true));
        advance(40*60*1000-1);assert !Mic.on && Settings.g==null;
        s.press(42,25);advance(0);Gateway g=Settings.g;Socket ws=g.socket;ws.handshake();
        advance(3000);assert s.holdScreen() && Mic.on;
        ws.emit("response.text.done","item_id","tr","text","听力考试结束。");
        ws.emit("conversation.item.input_audio_transcription.delta","item_id","a","delta","听力考试结束");
        assert Mic.on;
        ws.hear("a","听力考试结束后，请将答案转涂到答题卡上。");
        ws.hear("b","第一节到此结束。");assert Mic.on;
        String stem="Where will they meet?",material="They will meet at the park.";
        String reply=json("answers",new JSONArray().put(json("question",stem,"answer","The park","choice","","evidence","at the park"))).toString();
        ws.hear("c",material);
        ws.hear("d",stem+" 听力考试到此结束。无关内容不要收录。");
        assert !Mic.on && !s.holdScreen() && !screen.get(screen.size()-1) && ws.closed;
        assert ws.sent.get(ws.sent.size()-1).contains("session.finish");
        assert !s.stopped && g.answers==1 && g.input.contains(stem) && !g.input.contains("无关内容");
        assert new JSONObject(Listener.snapshot).getBoolean("automaticEnd");
        assert Wrist.sent.stream().anyMatch(t->t.contains("结束语"));
        ws.hear("late","New conversation");ws.emit("response.text.done","item_id","late2","text","无关译文");
        assert Notes.saved.stream().noneMatch(t->t.contains("New conversation") || t.contains("无关"));
        g.result(reply);assert s.stopped && Wrist.sent.contains("The park");s.onDestroy();
        s=practice(0);assert !s.holdScreen();g=Settings.g;ws=g.socket;
        ws.hear("1",material);ws.hear("2",stem);ws.hear("3","听力考试。");assert Mic.on;
        ws.hear("4","到此结束。");assert !Mic.on && g.answers==1 && !g.input.contains("听力考试");
        g.result(reply);assert s.stopped;s.onDestroy();
        s=practice(1600);g=Settings.g;ws=g.socket;
        ws.hear("1",material);ws.hear("2",stem);advance(1800);assert g.answers==1;
        ws.hear("3","This is the end of the listening test.");assert !Mic.on && !s.stopped;
        g.result(reply);assert s.stopped && g.answers==1 && Wrist.sent.contains("The park");s.onDestroy();
        s=practice(3600);g=Settings.g;g.socket.hear("1","英语听力考试结束！");
        assert !Mic.on && s.stopped && g.answers==0;s.onDestroy();
        for(boolean lecture:new boolean[]{false,true}){
            s=start(lecture);Settings.g.socket.hear("normal","听力考试结束。");assert Mic.on && !s.holdScreen();
            s.onDestroy();
        }
        s=arm();assert s.holdScreen();Remote.instance.stop.run();advance(0);
        assert !s.holdScreen() && !screen.get(screen.size()-1);s.onDestroy();
        Listener.screenUpdate=null;
        System.out.println("Cutoff passed: 40 minute standby, foreground screen, late events blocked, pending and final answers, other modes unaffected.");
    }
    static void listening() throws Exception {
        Listener s=practice(1600);Gateway g=Settings.g;
        String q="Where will they meet?",why="What time will they meet?";
        String dialogue="Let's meet outside the museum at noon.";
        JSONObject museum=json("question",q,"answer","The museum · 博物馆","evidence","outside the museum","choice","B");
        JSONObject noon=json("question",why,"answer","At noon · 正午","evidence","at noon","choice","");
        String one=json("answers",new JSONArray().put(museum)).toString();
        g.socket.hear("1","Would you like to see the exhibition?");
        advance(1700);assert g.answers==1;
        g.result("{\"answers\":[]}");assert Wrist.sent.isEmpty();
        g.socket.hear("2",dialogue);
        g.socket.emit("response.text.done","item_id","tr2","text","在博物馆外碰面。");
        advance(2100);assert g.requests==0 && g.answers==1 && Wrist.sent.isEmpty();
        g.socket.hear("3",q);advance(1100);assert g.answers==1;
        g.socket.hear("4","A. The park. B. The museum. C. The library.");
        advance(1599);assert g.answers==1;
        advance(161);assert g.answers==2 && g.input.contains(dialogue) && !g.input.contains("在博物馆");
        g.socket.hear("5",why);
        g.result(one);assert Wrist.sent.equals(Arrays.asList("B · The museum · 博物馆"));
        advance(1900);assert g.answers==3 && g.input.contains(why);
        g.result(json("answers",new JSONArray().put(museum).put(noon)).toString());
        assert Wrist.sent.size()==2 && Notes.saved.contains("evidence at noon");
        assert Notes.saved.contains("question "+why) && Notes.saved.contains("answer At noon · 正午");
        assert new JSONObject(Listener.snapshot).getString("mode").equals("listening");
        stop(s);g.socket.emit("session.finished");assert s.stopped;s.onDestroy();

        s=practice(0);g=Settings.g;g.socket.hear("1",dialogue);g.socket.hear("2",q);advance(5000);assert g.answers==0;
        s.onStartCommand(new Intent("digest",false),0,2);advance(0);assert g.answers==1;
        s.onStartCommand(new Intent("next",false),0,3);advance(0);
        g.result(one);assert Wrist.sent.isEmpty();
        g.socket.hear("3","The train leaves at ten.");
        stop(s);g.socket.hear("4","When does the train leave?");g.socket.emit("session.finished");
        assert !s.stopped && !g.input.contains(dialogue) && g.answers==2;
        g.cb.onFailure(null,new IOException("test"));advance(0);
        assert s.stopped && Wrist.sent.isEmpty();s.onDestroy();

        s=practice(3600);g=Settings.g;g.socket.hear("1",dialogue);g.socket.hear("2",q);advance(3200);
        assert g.answers==0;
        stop(s);g.socket.hear("3",why);g.socket.emit("session.finished");
        g.result(json("answers",new JSONArray().put(museum).put(noon)).toString());
        assert !s.stopped && Wrist.sent.size()==1 && !Wrist.sent.get(0).startsWith("B");
        advance(1620);assert s.stopped && Wrist.sent.size()==2;s.onDestroy();
        System.out.println("Listening service passed: original ASR only, mock Q&A, watch queue, multi-question history, cancellation, stop and network errors.");
    }
    public static void main(String[] args)throws Exception{
        shutterPair(24,25,24);shutterPair(25,24,25);
        shutterPair(24,24,24);shutterPair(25,25,25);shutterPair(27,27,27);
        Listener s=start(false);
        Gateway g=Settings.g;Socket first=g.socket;
        first.say("a","短句");assert Wrist.sent.equals(Arrays.asList("短句"));assert g.requests==0;
        first.events.onFailure(first,new IOException(),null);advance(0);assert !Mic.on;
        advance(500);assert g.socket!=first;g.socket.handshake();
        first.say("late","旧连接的回包");advance(1800);
        g.socket.say("a","新连接");assert Wrist.sent.size()==2;
        stop(s);assert g.socket.sent.get(1).contains("session.finish");assert !s.stopped;
        g.socket.emit("session.finished");assert s.stopped;s.onDestroy();

        s=start(true);g=Settings.g;g.socket.say("a","第一段");
        advance(19990);assert g.requests==0;
        advance(200);assert g.requests==1 && g.input.equals("第一段");
        g.socket.say("b","第二段");stop(s);
        g.socket.say("c","末句");g.socket.emit("session.finished");
        assert !s.stopped && g.requests==1;
        g.result("第一段摘要");assert g.requests==2 && g.input.equals("第二段\n末句");
        g.cb.onFailure(null,new IOException());advance(0);
        assert Wrist.sent.equals(Arrays.asList("第一段摘要","第二段 末句"));
        assert Notes.saved.contains("excerpt 第二段 末句");
        assert s.stopped;s.onDestroy();

        s=start(true);g=Settings.g;
        g.socket.emit("conversation.item.input_audio_transcription.completed","item_id","no_translation","transcript","中文原句");
        advance(7300);assert g.requests==1;g.result("原句摘要");stop(s);advance(9200);
        assert s.stopped && !Mic.on && Wrist.sent.size()==1; s.onDestroy();

        s=start(false);g=Settings.g;
        g.socket.events.onFailure(g.socket,new IOException(),null);advance(0);stop(s);advance(9000);
        assert !Mic.on && s.stopped;s.onDestroy();
        s=start(true);g=Settings.g;g.socket.say("a","网络异常前的内容");
        g.socket.emit("error","code","access_denied");
        assert !Mic.on && s.stopped && Notes.saved.contains("excerpt 网络异常前的内容");s.onDestroy();
        listening();
        wearable();
        cutoff();
        System.out.println("Session tests passed: mic gating, reconnect/stale replies, immediate delivery, 20s queue, pending stop, final phrase, excerpt fallback, timeout and cancel.");
    }
}
