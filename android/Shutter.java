package cn.bailong.suiting;

import android.view.InputDevice;
import android.view.KeyEvent;

/** Recognize only shutter-like keys from external hardware, while our window has focus. */
final class Shutter {
    private static boolean volume(int key) {
        return key==KeyEvent.KEYCODE_VOLUME_UP || key==KeyEvent.KEYCODE_VOLUME_DOWN;
    }
    // A remote shutter can alternate volume directions across successive clicks.
    // Callers must still check the external device that was tested.
    static boolean matches(int learned,int key) {
        return learned==key || (volume(learned) && volume(key));
    }
    static String label(int key) {
        if(key==KeyEvent.KEYCODE_VOLUME_UP)return "音量加";
        if(key==KeyEvent.KEYCODE_VOLUME_DOWN)return "音量减";
        return "按键 "+key;
    }
    static String feedback(int count,int previous,int key) {
        String recent=(count>1?label(previous)+" → ":"")+label(key);
        return "已收到 "+count+" 次 · "+recent+(count>1 && previous!=key?"（均可用）":"");
    }
    static boolean eligible(KeyEvent event) {
        switch(event.getKeyCode()) {
            case KeyEvent.KEYCODE_VOLUME_UP: case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_CAMERA: case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER: break;
            default: return false;
        }
        InputDevice d=event.getDevice();
        return event.getDeviceId()>0 && d!=null && d.isExternal() && !d.isVirtual();
    }
    static boolean firstDown(KeyEvent event) {
        return event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0 && !event.isCanceled();
    }
}
