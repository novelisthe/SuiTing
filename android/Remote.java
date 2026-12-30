package cn.bailong.suiting;

import android.content.Context;
import android.media.*;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import java.util.function.Consumer;

/** Explicitly selected music remote. Its local track contains only digital silence. */
final class Remote {
    final MediaSession session;
    private final AudioManager audio;
    private final Consumer<String> receiver;
    private AudioFocusRequest focus;
    private AudioTrack track;
    private volatile boolean released;

    Remote(Context context,Handler worker,Consumer<String> keys,boolean test) {
        receiver=keys;
        audio=context.getSystemService(AudioManager.class);
        session=new MediaSession(context,"SuiTing.Wrist");
        try {
            session.setMediaButtonReceiver(null);
            session.setCallback(new MediaSession.Callback() {
                @Override public void onSkipToNext() { key("下一首"); }
                @Override public void onSkipToPrevious() { key("上一首"); }
                @Override public void onPause() { key("暂停"); }
                @Override public void onPlay() { key("播放"); }
                @Override public void onStop() { key("停止"); }
            },worker);
            AudioAttributes attr=new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
            session.setPlaybackToLocal(attr);
            AudioFocusRequest request=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attr).setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(change->{
                    if(change<0 && !released) {
                        close();
                        receiver.accept("音频焦点已切换");
                    }
                },worker).build();
            if(audio.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                throw new IllegalStateException("Audio focus unavailable");
            focus=request;
            int frames=16000;
            track=new AudioTrack.Builder().setAudioAttributes(attr)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(frames)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(frames*2).build();
            if(track.write(new short[frames],0,frames)!=frames ||
               track.setLoopPoints(0,frames,-1)!=AudioTrack.SUCCESS)
                throw new IllegalStateException("Cannot initialize track");
            // A controller may read the title as soon as the session becomes active.
            update(test?"试按下一首":"下一首开始");
            session.setActive(true);
            track.play();
            if(track.getPlayState()!=AudioTrack.PLAYSTATE_PLAYING)
                throw new IllegalStateException("Playback did not start");
        } catch(RuntimeException ex) { close();throw ex; }
    }
    private void key(String name) {if(!released) receiver.accept(name);}
    synchronized void update(String text) {
        if(released) return;
        String title="随听 · "+text;
        session.setMetadata(new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE,title)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE,title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST,"随听")
            .putString(MediaMetadata.METADATA_KEY_ALBUM,"手表遥控").build());
        long actions=PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS|
            PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_STOP;
        session.setPlaybackState(new PlaybackState.Builder().setActions(actions)
            .setState(PlaybackState.STATE_PLAYING,0,1f).build());
    }
    synchronized void close() {
        if(released) return;
        released=true;
        if(track!=null) {
            try {track.stop();} catch(RuntimeException ignored) {}
            track.release();track=null;
        }
        if(focus!=null) {
            try {audio.abandonAudioFocusRequest(focus);} catch(RuntimeException ignored) {}
            focus=null;
        }
        session.release();
    }
}
