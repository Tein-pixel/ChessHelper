package com.opencheps.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.ByteBuffer;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class AiKeyVault {
    private static final String PREFS="chesshelper_ai_secrets", ALIAS="ChessHelper.AI.Keys.v1", STORE="AndroidKeyStore";
    private AiKeyVault(){}
    public static void saveKey(Context c,String provider,String value)throws Exception{
        SharedPreferences p=c.getSharedPreferences(PREFS,0);String key=value==null?"":value.trim();
        if(key.isEmpty()){p.edit().remove(provider).apply();return;}
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,getKey());
        byte[] enc=cipher.doFinal(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)),iv=cipher.getIV();
        ByteBuffer b=ByteBuffer.allocate(1+iv.length+enc.length);b.put((byte)iv.length).put(iv).put(enc);
        p.edit().putString(provider,Base64.encodeToString(b.array(),Base64.NO_WRAP)).apply();
    }
    public static String getKey(Context c,String provider){
        try{String s=c.getSharedPreferences(PREFS,0).getString(provider,null);if(s==null)return "";
            ByteBuffer b=ByteBuffer.wrap(Base64.decode(s,Base64.NO_WRAP));int n=b.get()&255;byte[] iv=new byte[n];b.get(iv);
            byte[] enc=new byte[b.remaining()];b.get(enc);Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,getKey(),new GCMParameterSpec(128,iv));
            return new String(cipher.doFinal(enc),java.nio.charset.StandardCharsets.UTF_8);
        }catch(Exception e){return "";}
    }
    public static void saveModel(Context c,String id,String model){c.getSharedPreferences(PREFS,0).edit().putString(id+"_model",model.trim()).apply();}
    public static String getModel(Context c,String id,String fallback){return c.getSharedPreferences(PREFS,0).getString(id+"_model",fallback);}
    private static SecretKey getKey()throws Exception{
        KeyStore s=KeyStore.getInstance(STORE);s.load(null);java.security.Key old=s.getKey(ALIAS,null);if(old instanceof SecretKey)return(SecretKey)old;
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,STORE);
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
          .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
          .setRandomizedEncryptionRequired(true).setUserAuthenticationRequired(false).build());return g.generateKey();
    }
}
