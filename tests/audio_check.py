"""Run Inputs, Mic and Remote against deterministic Android audio/session doubles, no hardware."""
from pathlib import Path
import os
import sys
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
import build
out = Path("build/audio-test")
out.mkdir(parents=True,exist_ok=True)
stubs = {
"android/content/Context":"""public class Context {
 public final android.media.AudioManager audio=new android.media.AudioManager();
 public <T> T getSystemService(Class<T> c){return c.cast(audio);}
}""",
"android/os/Build":"""public class Build{public static class VERSION{public static int SDK_INT=35;}}""",
"android/view/InputDevice":"""public class InputDevice{
 public boolean external=true,virtual=false;
 public boolean isExternal(){return external;}public boolean isVirtual(){return virtual;}
}""",
"android/view/KeyEvent":"""public class KeyEvent{
 public static final int KEYCODE_VOLUME_UP=24,KEYCODE_VOLUME_DOWN=25,KEYCODE_CAMERA=27,KEYCODE_ENTER=66,KEYCODE_DPAD_CENTER=23,ACTION_DOWN=0;
 public InputDevice device=new InputDevice();
 public int id=42,key=24,action=0,repeat=0;
 public boolean canceled;
 public InputDevice getDevice(){return device;} public int getDeviceId(){return id;}
 public int getKeyCode(){return key;} public int getAction(){return action;}
 public int getRepeatCount(){return repeat;} public boolean isCanceled(){return canceled;}
}""",
"android/os/Handler":"""public class Handler{
 public Runnable task;long due;
 public void postDelayed(Runnable r,long ms){task=r;due=ms;}
 public void advance(long ms){if(task!=null && due<=ms){Runnable r=task;task=null;r.run();}}
}""",
"android/os/Process":"""public class Process{public static int THREAD_PRIORITY_AUDIO=1; public static void setThreadPriority(int p){}}""",
"android/os/SystemClock":"""public class SystemClock{static long time;public static long elapsedRealtime(){return time+=1000;}}""",
"android/util/Base64":"""public class Base64{public static int NO_WRAP=0;
 public static String encodeToString(byte[] buffer,int start,int n,int flags){return "sample"+buffer[0];}
}""",
"android/media/AudioManager":"""import java.util.*;
public class AudioManager{
 public static int AUDIOFOCUS_GAIN=1,AUDIOFOCUS_REQUEST_GRANTED=1;
 public boolean denyFocus;
 public AudioFocusRequest focus;
 public int requestAudioFocus(AudioFocusRequest req){if(denyFocus)return 0;focus=req;return 1;}
 public void abandonAudioFocusRequest(AudioFocusRequest req){if(req==focus)focus=null;}
 public static int MODE_NORMAL=0,GET_DEVICES_INPUTS=1,STREAM_MUSIC=3;
 public AudioDeviceInfo chosen; public boolean deny=false;public int mode=0,cleared=0;
 public List<AudioDeviceInfo> outputs=new ArrayList<>();
 public AudioDeviceInfo[] inputs={};
 public int getMode(){return mode;}
 public List<AudioDeviceInfo> getAvailableCommunicationDevices(){return outputs;}
 public AudioDeviceInfo getCommunicationDevice(){return chosen;}
 public boolean setCommunicationDevice(AudioDeviceInfo d){if(deny)return false;chosen=d;return true;}
 public void clearCommunicationDevice(){cleared++;chosen=null;}
 public AudioDeviceInfo[] getDevices(int flags){return inputs;}
}""",
"android/media/AudioDeviceInfo":"""public class AudioDeviceInfo{
 public static final int TYPE_BLUETOOTH_SCO=7,TYPE_BLE_HEADSET=26,TYPE_BUILTIN_MIC=15;
 int id,type;boolean source;String name,address;
 public AudioDeviceInfo(int i,int t,boolean s,String n,String a){id=i;type=t;source=s;name=n;address=a;}
 public int getId(){return id;}public int getType(){return type;}
 public String getProductName(){return name;} public String getAddress(){return address;}
 public boolean isSource(){return source;} public boolean isSink(){return !source;}
}""",
"android/media/AudioFormat":"""public class AudioFormat {
 public static int CHANNEL_IN_MONO=16,CHANNEL_OUT_MONO=4,ENCODING_PCM_16BIT=2;
 public static class Builder {
 public Builder setSampleRate(int n){return this;} public Builder setChannelMask(int n){return this;}
 public Builder setEncoding(int n){return this;} public AudioFormat build(){return new AudioFormat();}
 }}""",
"android/media/AudioAttributes":"""public class AudioAttributes{
 public static int USAGE_MEDIA=1,CONTENT_TYPE_MUSIC=2;
 public static class Builder{
 public Builder setUsage(int n){assert n==USAGE_MEDIA;return this;}
 public Builder setContentType(int n){assert n==CONTENT_TYPE_MUSIC;return this;}
 public AudioAttributes build(){return new AudioAttributes();}
 }}""",
"android/media/AudioFocusRequest":"""public class AudioFocusRequest{
 public java.util.function.IntConsumer listener;
 public static class Builder{
 AudioFocusRequest req=new AudioFocusRequest();
 public Builder(int n){} public Builder setAudioAttributes(AudioAttributes a){return this;}
 public Builder setWillPauseWhenDucked(boolean b){return this;}
 public Builder setOnAudioFocusChangeListener(java.util.function.IntConsumer cb,android.os.Handler h){
 req.listener=cb;return this;}
 public AudioFocusRequest build(){return req;}
 }}""",
"android/media/AudioTrack":"""public class AudioTrack{
 public static final int MODE_STATIC=0,SUCCESS=0,PLAYSTATE_PLAYING=3;
 public static boolean playing,failWrite,loop;public static int instances;
 public static class Builder{
 public Builder setAudioAttributes(AudioAttributes a){return this;}
 public Builder setAudioFormat(AudioFormat a){return this;}
 public Builder setTransferMode(int n){assert n==MODE_STATIC;return this;}
 public Builder setBufferSizeInBytes(int n){return this;}
 public AudioTrack build(){instances++;return new AudioTrack();}
 }
 public int write(short[] frame,int offset,int frames){
 for(short s:frame)assert s==0;return failWrite?-1:frames;}
 public int setLoopPoints(int a,int b,int n){loop=n==-1&&b>a;return 0;}
 public void play(){playing=true;}public int getPlayState(){return playing?3:0;}
 public void stop(){playing=false;}public void release(){instances--;loop=false;}
}""",
"android/media/MediaRecorder":"""public class MediaRecorder {public static class AudioSource {public static int VOICE_COMMUNICATION=7,VOICE_RECOGNITION=6;}}""",
"android/media/AudioRecord":"""public class AudioRecord{
 public static final int READ_BLOCKING=0,RECORDSTATE_RECORDING=3;
 public static AudioDeviceInfo[] routes; public static int position; public static boolean closed;
 public AudioRecord(int source,int r,int c,int f,int n){position=0;closed=false;}
 public static int getMinBufferSize(int a,int b,int c){return 1024;}
 public void setPreferredDevice(AudioDeviceInfo d){}
 public void startRecording(){} public int getRecordingState(){return 3;}
 public AudioDeviceInfo getRoutedDevice(){return routes[Math.min(position,routes.length-1)];}
 public int read(byte[] frame,int from,int n,int flags){
   if(++position>18)throw new AssertionError("mic not stopped");
   frame[0]=(byte)position;return n;
 }
 public void stop(){}public void release(){closed=true;}
}""",
"android/media/MediaMetadata":"""public class MediaMetadata{
 public static final String METADATA_KEY_TITLE="t",METADATA_KEY_DISPLAY_TITLE="d",METADATA_KEY_ARTIST="a",METADATA_KEY_ALBUM="al";
 public static class Builder {public Builder putString(String a,String b){return this;}
 public MediaMetadata build(){return new MediaMetadata();}}
}""",
"android/media/session/PlaybackState":"""public class PlaybackState{
 public static final int ACTION_PLAY=8,ACTION_PLAY_PAUSE=16,ACTION_PAUSE=32;
 public static final int STATE_PLAYING=3,STATE_PAUSED=2,ACTION_SKIP_TO_NEXT=1,ACTION_SKIP_TO_PREVIOUS=2,ACTION_STOP=4;
 public int state;
 public static class Builder {
 PlaybackState p=new PlaybackState();public Builder setActions(long a){return this;}
 public Builder setState(int state,long s,float f){p.state=state;return this;}
 public PlaybackState build(){return p;}}
}""",
"android/media/session/MediaSession":"""public class MediaSession{
 public Callback callback; public boolean active;public int state;
 public MediaSession(android.content.Context c,String name){}
 public void setPlaybackToLocal(android.media.AudioAttributes a){}
 public void setCallback(Callback k,android.os.Handler h){callback=k;}
 public void setActive(boolean b){assert !b || (metadata!=null && state==3);active=b;} public void release(){active=false;}
 public void setMediaButtonReceiver(Object o){} public void setMetadata(android.media.MediaMetadata m){metadata=m;}
 public android.media.MediaMetadata metadata;
 public void setPlaybackState(PlaybackState info){state=info.state;}
 public static class Callback {public void onSkipToNext(){}public void onSkipToPrevious(){}public void onStop(){}public void onPlay(){}public void onPause(){}}
}"""
}
sources=[]
for key,code in stubs.items():
    file=out/(key+".java")
    file.parent.mkdir(parents=True,exist_ok=True)
    file.write_text("package "+key.rsplit("/",1)[0].replace("/",".")+";\n"+code,encoding="utf-8")
    sources.append(file)
cp=os.pathsep.join(map(str,[out,*build.dependencies()]))
build.run(build.BIN/"javac.exe","-encoding","UTF-8","--release","8","-Xlint:-options","-cp",cp,"-d",out,*sources,
    *["android/"+x+".java" for x in ("Cloud","Stream","Listening","Inputs","Mic","Remote","Shutter")],"tests/AudioTest.java")
build.run(build.BIN/"java.exe","-ea","-cp",cp,"cn.bailong.suiting.AudioTest",*sys.argv[1:])
