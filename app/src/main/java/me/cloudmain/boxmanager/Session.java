package me.cloudmain.boxmanager;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.IOException;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Session {
    private static final String NAME = "box-session";
    private final SharedPreferences prefs;

    Session(SharedPreferences prefs) { this.prefs = prefs; }

    private KeyStore store() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        return ks;
    }

    void save(JSONObject tokens) throws Exception {
        JSONObject pair = new JSONObject().put("accessToken", tokens.getString("accessToken"))
                .put("refreshToken", tokens.getString("refreshToken"));
        SecretKey key = (SecretKey) store().getKey(NAME, null);
        if (key == null) {
            KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(NAME,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
            key = generator.generateKey();
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] encrypted = cipher.doFinal(pair.toString().getBytes(UTF_8));
        if (!prefs.edit().putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .putString("data", Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit())
            throw new IOException("Session storage failed");
    }

    JSONObject load() throws Exception {
        if (!prefs.contains("data")) return null;
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, store().getKey(NAME, null),
                    new GCMParameterSpec(128, Base64.decode(prefs.getString("iv", ""), Base64.NO_WRAP)));
            return new JSONObject(new String(cipher.doFinal(
                    Base64.decode(prefs.getString("data", ""), Base64.NO_WRAP)), UTF_8));
        } catch (Exception failure) {
            clear();
            return null;
        }
    }

    void clear() throws Exception {
        prefs.edit().clear().commit();
        store().deleteEntry(NAME);
    }
}
