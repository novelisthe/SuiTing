package cn.bailong.suiting;

import android.content.Context;
import android.os.Handler;
import android.media.*;
import okhttp3.WebSocket;
import java.lang.reflect.Proxy;
import java.util.*;

public class AudioTest {
    static final AudioDeviceInfo builtIn=new AudioDeviceInfo(1,15,true,"K80",""),
        sink=new AudioDeviceInfo(4,7,false,"Watch 6","w6"),
        watch=new AudioDeviceInfo(5,7,true,"Watch 6","w6"),
        other=new AudioDeviceInfo(6,7,true,"Earbuds","buds");
    final Context context=new Context();
    List<String> events=new ArrayList<>();
    // Compatibility fixture: a controller opened after the phone only lists currently playing sessions.
    // It cannot dispatch NEXT to a session it never selected. It is not the Mi Fitness implementation.
    void controller(boolean test){
        events.clear();
        Handler handler=new Handler();
        Remote r=new Remote(context,handler,events::add,test);
        handler.advance(3000);
        boolean visible=r.session.active && r.session.metadata!=null && r.session.state==3;
        if(visible)r.session.callback.onSkipToNext();
        r.close();
        assert events.equals(Arrays.asList("下一首")):
            "3s after standby, playing-only picker: SuiTing missing, NEXT not delivered";
        assert AudioTrack.instances==0 && context.audio.focus==null;
        System.out.println("3s after "+(test?"test":"standby")+", playing-only picker: SuiTing selected, NEXT delivered");
    }
    final WebSocket socket=(WebSocket)Proxy.newProxyInstance(WebSocket.class.getClassLoader(),new Class<?>[]{WebSocket.class},(obj,m,a)->{
        if(m.getName().equals("send")) {events.add((String)a[0]);return true;}
        if(m.getName().equals("queueSize"))return 0L;
        throw new AssertionError(m.getName());
    });
    void input(int id,AudioDeviceInfo... routes){
        events.clear();AudioRecord.routes=routes;
        new Mic(context,socket,id,"Watch 6",()->events.add("live"),()->events.add("mismatch"),
            ()->events.add("failed"),()->events.add("overload")).run();
        assert context.audio.chosen==null;
    }
    void run(){
        android.view.KeyEvent event=new android.view.KeyEvent();
        assert Shutter.matches(24,25) && Shutter.matches(25,24);
        assert !Shutter.matches(27,25) && !Shutter.matches(24,27);
        assert Shutter.feedback(1,0,24).equals("已收到 1 次 · 音量加");
        assert Shutter.feedback(2,24,25).equals("已收到 2 次 · 音量加 → 音量减（均可用）");
        assert Shutter.eligible(event) && Shutter.firstDown(event);
        event.device.external=false;assert !Shutter.eligible(event);
        event.device.external=true;event.device.virtual=true;assert !Shutter.eligible(event);
        event.device.virtual=false;event.key=30;assert !Shutter.eligible(event);
        event.key=27;event.action=1;assert Shutter.eligible(event) && !Shutter.firstDown(event);
        event.action=0;event.repeat=1;assert !Shutter.firstDown(event);
        event.repeat=0;event.canceled=true;assert !Shutter.firstDown(event);
        event.device=null;assert !Shutter.eligible(event);
        AudioManager manager=context.audio;
        manager.outputs.add(sink);manager.inputs=new AudioDeviceInfo[]{builtIn,watch,other};
        assert Inputs.available(context).contains("Watch 6");
        input(0,builtIn,builtIn,watch);
        assert events.size()==3 && events.get(1).contains("sample1") && events.get(2).equals("mismatch");
        input(4,builtIn,watch,watch,builtIn);
        assert events.size()==3 && events.get(1).contains("sample2") && events.get(2).equals("mismatch");
        assert AudioRecord.closed && manager.cleared==1;
        input(4,builtIn);assert events.equals(Arrays.asList("mismatch")) && manager.cleared==2;
        input(4,other);assert events.equals(Arrays.asList("mismatch"));
        manager.deny=true;input(4,watch);assert events.equals(Arrays.asList("mismatch"));
        manager.deny=false;manager.mode=2;input(4,watch);assert events.equals(Arrays.asList("mismatch"));
        manager.mode=0;manager.outputs.clear();input(4,watch);assert events.equals(Arrays.asList("mismatch"));
        android.os.Build.VERSION.SDK_INT=30;assert !Inputs.available(context).contains("Watch 6");
        events.clear();
        Handler handler=new Handler();
        Remote r=new Remote(context,handler,events::add,false);
        assert r.session.active && r.session.state==3 && AudioTrack.playing && AudioTrack.loop && manager.focus!=null;
        r.session.callback.onPlay();r.session.callback.onSkipToNext();
        r.update("正在听写");
        assert r.session.state==3 && AudioTrack.playing;
        r.session.callback.onSkipToPrevious();r.session.callback.onPause();
        manager.focus.listener.accept(-1);
        r.close();r.session.callback.onSkipToNext();assert !r.session.active;
        assert events.equals(Arrays.asList("播放","下一首","上一首","暂停","音频焦点已切换"));
        assert !AudioTrack.playing && manager.focus==null && AudioTrack.instances==0;
        for(boolean denied:new boolean[]{true,false}){
            manager.denyFocus=denied;AudioTrack.failWrite=!denied;
            try{new Remote(context,handler,events::add,false);throw new AssertionError("should refuse");}
            catch(IllegalStateException expected){}
            assert !AudioTrack.playing && manager.focus==null && AudioTrack.instances==0;
        }
    }
    public static void main(String[] args){
        if(args.length>0) {new AudioTest().controller(args[0].equals("test"));return;}
        new AudioTest().controller(false);new AudioTest().controller(true);
        new AudioTest().run();
        System.out.println("Mic, Inputs, Remote passed: device verification before and after every frame, no fallback, route cleanup, media callbacks and release.");
    }
}
