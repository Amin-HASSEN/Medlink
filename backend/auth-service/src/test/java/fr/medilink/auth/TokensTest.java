package fr.medilink.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.SignedJWT;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TokensTest {
    @TempDir Path dir;

    @Test
    void signsFiveMinuteRoleBoundTokensWithPersistedKey() throws Exception {
        Path file = dir.resolve("key.pk8");
        var tokens = new Tokens("urn:test", "test-api", file, true);
        var account = new Account("patient@example.test", "Patient", "", "PATIENT", "ACTIVE", null);
        SignedJWT jwt = SignedJWT.parse(tokens.access(account));
        var reloaded = new Tokens("urn:test", "test-api", file, false);
        var publicKey = (RSAKey) JWKSet.parse(reloaded.jwks()).getKeyByKeyId(jwt.getHeader().getKeyID());
        assertThat(publicKey.isPrivate()).isFalse();
        assertThat(jwt.verify(new RSASSAVerifier(publicKey))).isTrue();
        assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.RS256);
        var claims = jwt.getJWTClaimsSet();
        assertThat(claims.getSubject()).isEqualTo(account.id);
        assertThat(claims.getStringClaim("role")).isEqualTo("PATIENT");
        assertThat(claims.getAudience()).containsExactly("test-api");
        assertThat(claims.getExpirationTime().getTime() - claims.getIssueTime().getTime()).isEqualTo(300_000);
    }
}
