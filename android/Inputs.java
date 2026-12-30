package cn.bailong.suiting;

import android.content.Context;
import android.media.*;
import android.os.Build;
import org.json.JSONArray;

/** An explicit device choice lasts for one service instance. Do not persist Android port IDs. */
final class Inputs {
    static final String PHONE="手机内置麦克风";
    private final AudioManager manager;
    private final int id;
    private final String name;
    private AudioDeviceInfo output;
    private boolean requested;

    Inputs(Context c,int selected,String label) {
        manager=c.getSystemService(AudioManager.class);
        id=selected;
        name=label;
    }
    private static boolean bluetooth(AudioDeviceInfo d) {
        return d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO || d.getType()==AudioDeviceInfo.TYPE_BLE_HEADSET;
    }
    private static String label(AudioDeviceInfo d) {
        String name=String.valueOf(d.getProductName()).trim();
        return name.isEmpty()?"蓝牙通话设备 "+d.getId():Stream.clip(name,60);
    }
    static String available(Context c) {
        JSONArray list=new JSONArray();
        if(Build.VERSION.SDK_INT<31) return Cloud.json("devices",list,"error","蓝牙输入需要 Android 12 或以上版本").toString();
        try {
            for(AudioDeviceInfo d:c.getSystemService(AudioManager.class).getAvailableCommunicationDevices()) {
                if(bluetooth(d) && d.isSink() && d.getId()>0)
                    list.put(Cloud.json("id",d.getId(),"name",label(d)));
            }
        } catch(RuntimeException ex) {
            return Cloud.json("devices",new JSONArray(),"error","系统未允许查询蓝牙通话设备").toString();
        }
        return Cloud.json("devices",list).toString();
    }
    boolean prepare() {
        if(id==0) return true;
        if(Build.VERSION.SDK_INT<31 || manager.getMode()!=AudioManager.MODE_NORMAL) return false;
        for(AudioDeviceInfo d:manager.getAvailableCommunicationDevices()) {
            if(bluetooth(d) && d.isSink() && d.getId()==id && label(d).equals(name)) {
                output=d;
                requested=manager.setCommunicationDevice(d);
                return requested;
            }
        }
        return false;
    }
    void prefer(AudioRecord rec) {
        for(AudioDeviceInfo d:manager.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            if(id==0 && d.getType()==AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                rec.setPreferredDevice(d);return;
            }
            if(id!=0 && d.getType()==output.getType() && !output.getAddress().isEmpty()
                    && output.getAddress().equals(d.getAddress())) {
                rec.setPreferredDevice(d);return;
            }
        }
    }
    boolean matches(AudioRecord rec) {
        AudioDeviceInfo actual=rec.getRoutedDevice();
        if(actual==null || !actual.isSource()) return false;
        if(id==0) return actual.getType()==AudioDeviceInfo.TYPE_BUILTIN_MIC;
        if(!requested || Build.VERSION.SDK_INT<31 || actual.getType()!=output.getType()) return false;
        AudioDeviceInfo selected=manager.getCommunicationDevice();
        if(selected==null || selected.getId()!=id || !label(selected).equals(name)) return false;
        String address=output.getAddress(), sourceAddress=actual.getAddress();
        if(!address.isEmpty() && !sourceAddress.isEmpty()) return address.equals(sourceAddress);
        return label(actual).equals(name);
    }
    void release() {
        if(requested && Build.VERSION.SDK_INT>=31) {
            requested=false;
            try { manager.clearCommunicationDevice(); } catch(RuntimeException ignored) {}
        }
    }
}
