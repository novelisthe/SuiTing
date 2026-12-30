package cn.bailong.suiting;

import android.content.Context;
import android.media.*;
import android.os.Process;
import android.os.SystemClock;
import android.util.Base64;
import okhttp3.WebSocket;

/** One producer, never queue more than about 1.5 seconds of delayed audio. */
final class Mic extends Thread {
    private final WebSocket ws;
    private final Context context;
    private final Runnable failed, congested, verified, wrongRoute;
    private final int device;
    private final String label;
    private volatile boolean running=true;
    volatile int level;
    Mic(Context c,WebSocket socket,int selected,String name,Runnable started,Runnable mismatch,Runnable error,Runnable backlog) {
        super("SuiTing.Audio");
        context=c; ws=socket; failed=error; congested=backlog;
        device=selected;label=name;verified=started;wrongRoute=mismatch;
    }
    synchronized void halt() { running=false; }
    public void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        AudioRecord rec=null;
        Inputs route=new Inputs(context,device,label);
        try {
            if(!running) return;
            if(!route.prepare()) {wrongRoute.run();return;}
            int min=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<0) throw new IllegalStateException();
            int source=device==0?MediaRecorder.AudioSource.VOICE_RECOGNITION:MediaRecorder.AudioSource.VOICE_COMMUNICATION;
            rec=new AudioRecord(source,16000,
                AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min*2,10240));
            route.prefer(rec);
            if(!running) return;
            rec.startRecording();
            if(rec.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING) throw new IllegalStateException();
            byte[] frame=new byte[2560]; // 80 ms, PCM signed little endian.
            long deadline=SystemClock.elapsedRealtime()+5000;
            boolean confirmed=false;
            while(running) {
                boolean before=route.matches(rec);
                int n=rec.read(frame,0,frame.length,AudioRecord.READ_BLOCKING);
                if(n<=0) throw new IllegalStateException();
                if(!running) break;
                // Drop all unverified audio, including frames spanning a route change.
                if(!before || !route.matches(rec)) {
                    if(!confirmed && SystemClock.elapsedRealtime()<deadline) continue;
                    wrongRoute.run();break;
                }
                if(!confirmed) { confirmed=true;verified.run(); }
                int peak=0;
                for(int i=0;i+1<n;i+=8) peak=Math.max(peak,Math.abs((frame[i]&255)|(frame[i+1]<<8)));
                level=Math.min(100,(int)Math.sqrt(peak)*2);
                String data=Base64.encodeToString(frame,0,n,Base64.NO_WRAP);
                synchronized(this) {
                    if(!running) break;
                    if(ws.queueSize()>65536 || !ws.send("{\"type\":\"input_audio_buffer.append\",\"audio\":\""+data+"\"}")) {
                        congested.run(); break;
                    }
                }
            }
        } catch(RuntimeException ex) { if(running) failed.run(); }
        finally {
            if(rec!=null) {
                try { rec.stop(); } catch(RuntimeException ignored) {}
                try { rec.release(); } catch(RuntimeException ignored) {}
            }
            route.release();
        }
    }
}
