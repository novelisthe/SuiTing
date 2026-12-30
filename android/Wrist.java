package cn.bailong.suiting;

import android.app.*;
import android.content.*;
import android.graphics.Color;

final class Wrist {
    static final String DIGEST="wrist_v1", STATUS="capture_v1";
    static final int SERVICE=7;
    private final Context c;
    private final NotificationManager manager;
    private Remote remote;
    private boolean shutter;
    void shutter(){shutter=true;}
    void remote(Remote r) {remote=r;}
    Wrist(Context ctx) {
        c=ctx;
        manager=c.getSystemService(NotificationManager.class);
        NotificationChannel live=new NotificationChannel(STATUS,"收音状态",NotificationManager.IMPORTANCE_LOW);
        live.setSound(null,null); live.setShowBadge(false);
        NotificationChannel watch=new NotificationChannel(DIGEST,"手表速记",NotificationManager.IMPORTANCE_DEFAULT);
        watch.setSound(null,null);
        watch.enableVibration(false);
        manager.createNotificationChannel(live);
        manager.createNotificationChannel(watch);
    }
    boolean allowed() {
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(DIGEST).getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    private Notification.Builder base(String channel) {
        PendingIntent home=PendingIntent.getActivity(c,1,new Intent(c,Home.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c,channel).setSmallIcon(R.drawable.status).setContentIntent(home)
            .setColor(Color.rgb(15,91,74)).setVisibility(Notification.VISIBILITY_PRIVATE);
    }
    Notification running(String status,boolean stopping) {
        boolean armed="等待手表".equals(status);
        Notification.Builder b=base(STATUS).setOngoing(true).setLocalOnly(remote==null).setOnlyAlertOnce(true)
            .setContentTitle("随听 · "+status).setContentText(armed?(shutter?"未收音 · 前台按快门开始":"未收音 · 下一首开始，上一首取消"):
                stopping?"正在整理最后一段":"语音由百炼在线处理");
        if(remote!=null && !stopping) {
            b.setCategory(Notification.CATEGORY_TRANSPORT).setStyle(new Notification.MediaStyle()
                .setMediaSession(remote.session.getSessionToken()).setShowActionsInCompactView(0));
        }
        if(!stopping) {
            PendingIntent stop=PendingIntent.getService(c,2,new Intent(c,Listener.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,armed?"取消待命":"停止收音",stop).build());
        }
        return b.build();
    }
    void trial(Remote r) {
        if(r==null){manager.cancel(8);return;}
        manager.notify(8,base(STATUS).setContentTitle("随听 · 试按下一首")
            .setContentText("按键测试 · 不收音").setCategory(Notification.CATEGORY_TRANSPORT)
            .setStyle(new Notification.MediaStyle().setMediaSession(r.session.getSessionToken()))
            .setTimeoutAfter(60000).build());
    }
    void send(String title,String text) {
        if(!allowed()) return;
        // Rotate IDs to avoid Android treating a new digest as a silent update.
        SharedPreferences p=c.getSharedPreferences("alerts",Context.MODE_PRIVATE);
        int next=(p.getInt("index",0)+1)%8;
        p.edit().putInt("index",next).apply();
        manager.notify(240+next,base(DIGEST).setContentTitle(title).setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
            .setGroup("suiting_note_"+next).setTimeoutAfter(3600000).build());
    }
    void status(String title,boolean stopping) {
        manager.notify(SERVICE,running(title,stopping));
    }
    void clear() { for(int i=0;i<8;i++) manager.cancel(240+i); }
}
