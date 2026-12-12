package io.github.ive52.jingyu;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.HttpsURLConnection;

final class PhoneBrain {
    static final String DEEPSEEK = "https://api.deepseek.com/v1";
    static final String OPENAI = "https://api.openai.com/v1";
    private static final String VAULT = "jingyu-phone-brain-v1";

    static String endpoint(String value) {
        String base = value.trim().replaceAll("/+$", "");
        try {
            URI uri = new URI(base);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null &&
                    uri.getRawUserInfo() == null && uri.getRawQuery() == null && uri.getRawFragment() == null) return base;
        } catch (Exception ignored) { }
        throw new IllegalArgumentException("请输入 HTTPS API 根地址，例如 https://api.deepseek.com/v1");
    }

    private static synchronized SecretKey storageKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(VAULT)) return (SecretKey) store.getKey(VAULT, null);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(VAULT, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    static String seal(String key) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, storageKey());
        return Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + "." +
                Base64.encodeToString(cipher.doFinal(key.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
    }

    static String unseal(String sealed) throws Exception {
        String[] parts = sealed.split("\\.", 2);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, storageKey(), new GCMParameterSpec(128, Base64.decode(parts[0], Base64.DEFAULT)));
        return new String(cipher.doFinal(Base64.decode(parts[1], Base64.DEFAULT)), StandardCharsets.UTF_8);
    }

    private static JSONObject request(String base, String path, String key, JSONObject data) throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(endpoint(base) + path).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(90000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Authorization", "Bearer " + key);
            connection.setRequestProperty("Accept", "application/json");
            if (data != null) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                try (OutputStream out = connection.getOutputStream()) { out.write(data.toString().getBytes(StandardCharsets.UTF_8)); }
            }
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                String hint = code == 401 || code == 403 ? "请检查密钥和模型权限。" : code == 429 ? "请检查余额或稍后重试。" : "请检查服务地址、模型和上下文长度。";
                throw new IOException("模型服务返回 HTTP " + code + "，" + hint);
            }
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                for (int length; (length = in.read(buffer)) != -1;) {
                    if (bytes.size() + length > 4 * 1024 * 1024) throw new IOException("模型服务返回的数据过大。");
                    bytes.write(buffer, 0, length);
                }
                return new JSONObject(bytes.toString("UTF-8"));
            }
        } finally { connection.disconnect(); }
    }

    static String[] models(String base, String key) throws Exception {
        JSONArray data = request(base, "/models", key, null).getJSONArray("data");
        ArrayList<String> result = new ArrayList<>();
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            if (item != null && !item.optString("id").isEmpty()) result.add(item.getString("id"));
        }
        if (result.isEmpty()) throw new IOException("没有可选择的模型，可手动填写模型 ID。");
        return result.toArray(new String[0]);
    }

    static JSONObject message(String role, String content) throws Exception {
        return new JSONObject().put("role", role).put("content", content);
    }

    static String complete(android.content.Context context, long profile, String base, String key, String model, JSONArray messages) throws Exception {
        JSONObject data = new JSONObject().put("model", model).put("messages", messages);
        JSONObject response = request(base, "/chat/completions", key, data);
        WhaleCompanion.record(context,"phone:"+profile,response.optJSONObject("usage"));
        String content = response.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content", "");
        if (content.trim().isEmpty()) throw new IOException("模型未返回文字，可重试或更换文字聊天模型。");
        return content;
    }
}
