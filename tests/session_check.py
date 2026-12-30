"""Drive the real Listener with a virtual clock and synthetic callbacks. No hardware or network."""
from pathlib import Path
import os
import sys
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
import build

stub = Path("build/test-stubs")
classes = Path("build/test-service")
classes.mkdir(parents=True,exist_ok=True)
src = {
"android/app/Service": """public class Service {
 public static int START_NOT_STICKY=2, STOP_FOREGROUND_REMOVE=1; public boolean stopped;
 public void onCreate(){} public void onDestroy(){}
 public int types;
 public void stopSelf(){stopped=true;} public void startForeground(int i,Object n,int t){types=t;} public void stopForeground(int v){}
 public <T> T getSystemService(Class<T> c){try{return c.getConstructor().newInstance();}catch(Exception e){throw new Error(e);}}
}""",
"android/content/pm/ServiceInfo":"""public class ServiceInfo{
 public static final int FOREGROUND_SERVICE_TYPE_MICROPHONE=1,FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK=2;
}""",
"android/content/Intent": """public class Intent {
 boolean remote=false,shutter=false;
 int keyCode=24;
 public Intent shutter(){shutter=true;return remote();}
 public Intent shutter(int key){keyCode=key;return shutter();}
 public Intent remote(){remote=true;return this;}
 String action; boolean lecture; public Intent(String a,boolean l){action=a;lecture=l;}
 int listening=-1;
 public Intent(String a,int ms){action=a;listening=ms;}
 public String getAction(){return action;} public String getStringExtra(String k){return "zh";}
 public boolean getBooleanExtra(String key,boolean d){return key.equals("shutter")?shutter:key.equals("remote")?remote:key.equals("listening")?listening>=0:key.equals("lecture")?lecture:d;}
 public int getIntExtra(String key,int d){return key.equals("keyDevice")?42:key.equals("keyCode")?keyCode:key.equals("waitMs")?listening:d;}
}""",
"android/os/IBinder":"public interface IBinder {}",
"android/os/PowerManager":"""public class PowerManager {
 public static int PARTIAL_WAKE_LOCK=1; public WakeLock newWakeLock(int a,String b){return new WakeLock();}
 public static class WakeLock { public void acquire(long t){} public void release(){} public boolean isHeld(){return true;} }
}""",
"android/os/HandlerThread":"""public class HandlerThread { public HandlerThread(String s){} public void start(){}
 public int getLooper(){return 0;} public void quitSafely(){} }""",
"android/os/SystemClock":"""public class SystemClock {static long now=100; public static long elapsedRealtime(){return now;} }""",
"android/os/Handler":"""import java.util.*;
public class Handler {
 static final TreeMap<Long,Queue<Runnable>> jobs=new TreeMap<>();
 public Handler(int i){}
 public void removeCallbacksAndMessages(Object all){jobs.clear();}
 public void postDelayed(Runnable r,long ms){jobs.computeIfAbsent(SystemClock.now+ms,k->new ArrayDeque<>()).add(r);}
 public static void advance(long ms){
  long finish=SystemClock.now+ms;
  while(!jobs.isEmpty() && jobs.firstKey()<=finish){
   SystemClock.now=jobs.firstKey(); Queue<Runnable> q=jobs.pollFirstEntry().getValue(); while(!q.isEmpty())q.remove().run();
  }
  SystemClock.now=finish;
 }
}"""}
files=[]
for path, code in src.items():
    f=stub/(path+".java")
    f.parent.mkdir(exist_ok=True,parents=True)
    f.write_text("package "+path.rsplit("/",1)[0].replace("/",".")+";\n"+code,encoding="utf-8")
    files.append(f)
cp=os.pathsep.join(map(str,[classes,*build.dependencies(),build.ANDROID]))
build.run(build.BIN/"javac.exe","-encoding","UTF-8","--release","8","-Xlint:-options","-cp",cp,"-d",classes,*files,
          "android/Stream.java","android/Cloud.java","android/Listening.java","android/Shutter.java","android/Listener.java","tests/SessionTest.java")
build.run(build.BIN/"java.exe","-ea","-cp",cp,"cn.bailong.suiting.SessionTest")
