package cn.bailong.suiting;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class Settings {
    private static final String ALIAS = "suiting_cloud_v1";
    private static volatile String transientKey;
    private final SharedPreferences p;
    Settings(Context c) { p = c.getSharedPreferences("app",Context.MODE_PRIVATE); }
    String workspace() { return p.getString("ws",""); }
    boolean saved() { return p.contains("encrypted"); }
    boolean ready() { return transientKey!=null || saved(); }
    private SecretKey deviceKey(boolean generate) throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if(!ks.containsAlias(ALIAS) && generate) {
            KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
            return gen.generateKey();
        }
        return (SecretKey)ks.getKey(ALIAS,null);
    }
    private String read() throws Exception {
        if(transientKey!=null) return transientKey;
        if(!saved()) throw new IllegalStateException();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,deviceKey(false),new GCMParameterSpec(128,Base64.decode(p.getString("iv",""),Base64.NO_WRAP)));
        cipher.updateAAD(workspace().getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(Base64.decode(p.getString("encrypted",""),Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    synchronized Cloud cloud() throws Exception { return new Cloud(workspace(),read()); }
    synchronized void save(String address,String key,boolean persist) throws Exception {
        String ws=Cloud.workspaceId(address);
        if(key.isEmpty()) {
            if(!ready()) throw new IllegalArgumentException("请填写 API Key");
            if(!ws.equals(workspace())) throw new IllegalArgumentException("已更换业务空间，请填写新空间的 API Key");
            key=read();
        }
        new Cloud(ws,key);
        SharedPreferences.Editor edit=p.edit().putString("ws",ws).remove("encrypted").remove("iv");
        if(persist) {
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,deviceKey(true));
            cipher.updateAAD(ws.getBytes(StandardCharsets.UTF_8));
            edit.putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP));
            edit.putString("encrypted",Base64.encodeToString(cipher.doFinal(key.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP));
        }
        if(!edit.commit()) throw new IllegalStateException();
        transientKey=persist?null:key;
    }
    synchronized void forget() {
        transientKey=null;
        p.edit().remove("encrypted").remove("iv").remove("ws").commit();
        try {
            KeyStore ks=KeyStore.getInstance("AndroidKeyStore");
            ks.load(null); ks.deleteEntry(ALIAS);
        } catch(Exception ignored) {}
    }
}
