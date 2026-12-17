package fr.medilink.auth;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class Tokens {
    private final String issuer;
    private final String audience;
    private final RSAKey key;
    private final SecureRandom random = new SecureRandom();

    Tokens(@Value("${medilink.jwt.issuer}") String issuer, @Value("${medilink.jwt.audience}") String audience,
           @Value("${JWT_KEY_FILE:./signing.pk8}") Path keyFile,
           @Value("${JWT_GENERATE_KEY:false}") boolean generate) throws Exception {
        this.issuer = issuer;
        this.audience = audience;
        if (generate && !Files.exists(keyFile)) {
            Path parent = keyFile.toAbsolutePath().getParent();
            Files.createDirectories(parent);
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(3072);
            Path temporary = Files.createTempFile(parent, ".signing-", ".pk8");
            try {
                Files.write(temporary, generator.generateKeyPair().getPrivate().getEncoded());
                Files.move(temporary, keyFile, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
        var factory = KeyFactory.getInstance("RSA");
        byte[] privateBytes = Files.readAllBytes(keyFile);
        var secret = (RSAPrivateCrtKey) factory.generatePrivate(new PKCS8EncodedKeySpec(privateBytes));
        var publicKey = (RSAPublicKey) factory.generatePublic(new RSAPublicKeySpec(secret.getModulus(), secret.getPublicExponent()));
        key = new RSAKey.Builder(publicKey).privateKey(secret).algorithm(JWSAlgorithm.RS256).keyUse(KeyUse.SIGNATURE)
                .keyID(new RSAKey.Builder(publicKey).build().computeThumbprint().toString()).build();
    }

    Map<String, Object> jwks() {
        return new JWKSet(key.toPublicJWK()).toJSONObject();
    }

    String access(Account account) {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject(account.id)
                .claim("role", account.role).issueTime(Date.from(now)).notBeforeTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300))).jwtID(UUID.randomUUID().toString()).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT)
                .keyID(key.getKeyID()).build(), claims);
        try {
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (com.nimbusds.jose.JOSEException ex) {
            throw new IllegalStateException("JWT signature failed", ex);
        }
    }

    String opaque() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
