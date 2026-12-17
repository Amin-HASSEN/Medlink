package fr.medilink.record;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class RecordEncryption {
    private final SecureRandom random = new SecureRandom();
    private final Map<String, SecretKeySpec> keys;
    private final String active;
    private final ObjectMapper json;

    RecordEncryption(@Value("${RECORD_KEYS}") String configured, @Value("${RECORD_ACTIVE_KEY}") String active,
                     ObjectMapper json) {
        this.active = active;
        this.json = json;
        var parsed = new HashMap<String, SecretKeySpec>();
        for (String value : configured.split(",")) {
            String[] item = value.split(":", 2);
            if (item.length != 2 || !item[0].matches("[A-Za-z0-9_-]{1,32}")) {
                throw new IllegalArgumentException("Invalid record encryption key configuration");
            }
            byte[] raw = Base64.getDecoder().decode(item[1]);
            if (raw.length != 32 || parsed.putIfAbsent(item[0], new SecretKeySpec(raw, "AES")) != null) {
                throw new IllegalArgumentException("Record encryption requires unique 256-bit keys");
            }
        }
        if (!parsed.containsKey(active)) throw new IllegalArgumentException("Active record encryption key missing");
        this.keys = Map.copyOf(parsed);
    }

    Encrypted encrypt(String id, String patient, MedicalRecord.Kind kind, Contents contents) {
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        try {
            var cipher = cipher(Cipher.ENCRYPT_MODE, active, nonce, id, patient, kind);
            byte[] data = cipher.doFinal(json.writeValueAsBytes(contents));
            return new Encrypted(active, ByteBuffer.allocate(nonce.length + data.length).put(nonce).put(data).array());
        } catch (Exception ex) {
            throw new IllegalStateException("Record encryption failed");
        }
    }

    Contents decrypt(MedicalRecord record) {
        try {
            var buffer = ByteBuffer.wrap(record.ciphertext);
            byte[] nonce = new byte[12];
            buffer.get(nonce);
            byte[] data = new byte[buffer.remaining()];
            buffer.get(data);
            var cipher = cipher(Cipher.DECRYPT_MODE, record.keyId, nonce, record.id, record.patientId, record.kind);
            return json.readValue(cipher.doFinal(data), Contents.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Record decryption failed");
        }
    }

    private Cipher cipher(int mode, String key, byte[] nonce, String id, String patient, MedicalRecord.Kind kind)
            throws java.security.GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, keys.get(key), new GCMParameterSpec(128, nonce));
        cipher.updateAAD((key + ":" + id + ":" + patient + ":" + kind.name()).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    record Encrypted(String keyId, byte[] ciphertext) {}
    record Contents(String title, String text, String filename, String mediaType, String base64) {}
}
