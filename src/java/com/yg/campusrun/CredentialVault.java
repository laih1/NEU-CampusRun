package com.yg.campusrun;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * 本机密钥库（Android Keystore AES-256-GCM）加密存储校园网登录凭据。
 * 凭据仅保存在本机应用私有目录，绝不上传任何服务器，支持随时一键清除。
 */
public final class CredentialVault {

    private static final String PREFS = "campusrun_vault";
    private static final String KEY_ALIAS = "campusrun_neu_login_aes_v1";
    private static final String K_USER = "enc_user";
    private static final String K_PASS = "enc_pass";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private CredentialVault() {
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            KeyStore.Entry entry = ks.getEntry(KEY_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
        kg.init(spec);
        return kg.generateKey();
    }

    private static String encrypt(String plain) throws Exception {
        Cipher c = Cipher.getInstance(TRANSFORMATION);
        c.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        byte[] iv = c.getIV();
        byte[] ct = c.doFinal(plain.getBytes("UTF-8"));
        byte[] out = new byte[1 + iv.length + ct.length];
        out[0] = (byte) iv.length;
        System.arraycopy(iv, 0, out, 1, iv.length);
        System.arraycopy(ct, 0, out, 1 + iv.length, ct.length);
        return Base64.encodeToString(out, Base64.NO_WRAP);
    }

    private static String decrypt(String encoded) throws Exception {
        if (encoded == null || encoded.length() == 0) return null;
        byte[] raw = Base64.decode(encoded, Base64.NO_WRAP);
        if (raw.length < 14) return null;
        int ivLen = raw[0] & 0xFF;
        if (raw.length <= 1 + ivLen) return null;
        byte[] iv = new byte[ivLen];
        byte[] ct = new byte[raw.length - 1 - ivLen];
        System.arraycopy(raw, 1, iv, 0, ivLen);
        System.arraycopy(raw, 1 + ivLen, ct, 0, ct.length);
        Cipher c = Cipher.getInstance(TRANSFORMATION);
        c.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));
        return new String(c.doFinal(ct), "UTF-8");
    }

    public static boolean save(Context ctx, String username, String password) {
        if (ctx == null || username == null || password == null) return false;
        String u = username.trim();
        if (u.length() == 0 || password.length() == 0) return false;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            sp.edit()
                    .putString(K_USER, encrypt(u))
                    .putString(K_PASS, encrypt(password))
                    .apply();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 返回 {username, password}，若未保存或解密失败则返回 null。 */
    public static String[] load(Context ctx) {
        if (ctx == null) return null;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String eu = sp.getString(K_USER, null);
            String ep = sp.getString(K_PASS, null);
            if (eu == null || ep == null) return null;
            String u = decrypt(eu);
            String p = decrypt(ep);
            if (u == null || p == null || u.length() == 0 || p.length() == 0) return null;
            return new String[]{u, p};
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean hasSaved(Context ctx) {
        return load(ctx) != null;
    }

    public static void clear(Context ctx) {
        if (ctx == null) return;
        try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply();
        } catch (Throwable ignored) {
        }
    }
}
