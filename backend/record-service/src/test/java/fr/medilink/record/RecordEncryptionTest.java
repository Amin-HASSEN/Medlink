package fr.medilink.record;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RecordEncryptionTest {
    @Test
    void randomizedAuthenticatedCiphertextIsBoundToItsRecordAndPatient() {
        String key = Base64.getEncoder().encodeToString(new byte[32]);
        var encryption = new RecordEncryption("test:" + key, "test", new ObjectMapper());
        var contents = new RecordEncryption.Contents("Test", "Données fictives", null, null, null);
        var kind = MedicalRecord.Kind.ALLERGY;
        String id = UUID.randomUUID().toString();
        String patient = UUID.randomUUID().toString();
        var encrypted = encryption.encrypt(id, patient, kind, contents);
        assertThat(encrypted.ciphertext()).isNotEqualTo(encryption.encrypt(id, patient, kind, contents).ciphertext());
        var record = new MedicalRecord(id, patient, patient, kind, encrypted);
        assertThat(encryption.decrypt(record)).isEqualTo(contents);
        record.patientId = UUID.randomUUID().toString();
        assertThatThrownBy(() -> encryption.decrypt(record)).isInstanceOf(IllegalStateException.class);
    }
}
