package com.aiosnova.mainaios.auth;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("database")
@ConditionalOnProperty(name = "app.mail.provider", havingValue = "resend")
public class AuthSecretService {

    private static final String OTP_ALGORITHM = "HmacSHA256";
    private static final String TOTP_CIPHER = "AES/GCM/NoPadding";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec otpKey;
    private final SecretKeySpec totpKey;

    public AuthSecretService(
            @Value("${MAIN_AUTH_STORAGE_KEY}") String storageKeyBase64
    ) {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(storageKeyBase64);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("MAIN_AUTH_STORAGE_KEY must be valid Base64");
        }

        if (key.length != 32) {
            throw new IllegalArgumentException(
                    "MAIN_AUTH_STORAGE_KEY must contain 32 bytes after Base64 decoding"
            );
        }

        this.otpKey = new SecretKeySpec(key, OTP_ALGORITHM);
        this.totpKey = new SecretKeySpec(key, "AES");
    }

    public String otpHash(String id, String code) {
        try {
            Mac mac = Mac.getInstance(OTP_ALGORITHM);
            mac.init(otpKey);

            String message = "otp:" + id + ":" + code;
            byte[] digest = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Failed to compute Email OTP hash", exception);
        }
    }

    public byte[] encryptTotpSecret(long adminUserId, byte[] secret) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);

        try {
            Cipher cipher = totpCipher(Cipher.ENCRYPT_MODE, adminUserId, nonce);
            byte[] ciphertext = cipher.doFinal(secret);

            return ByteBuffer.allocate(nonce.length + ciphertext.length)
                    .put(nonce)
                    .put(ciphertext)
                    .array();
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Failed to encrypt TOTP secret", exception);
        }
    }

    public byte[] decryptTotpSecret(long adminUserId, byte[] encrypted) {
        if (encrypted == null || encrypted.length < NONCE_BYTES + TAG_BITS / Byte.SIZE) {
            throw new IllegalArgumentException("Invalid encrypted TOTP secret");
        }

        ByteBuffer buffer = ByteBuffer.wrap(encrypted);
        byte[] nonce = new byte[NONCE_BYTES];
        buffer.get(nonce);

        byte[] ciphertext = new byte[buffer.remaining()];
        buffer.get(ciphertext);

        try {
            Cipher cipher = totpCipher(Cipher.DECRYPT_MODE, adminUserId, nonce);
            return cipher.doFinal(ciphertext);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Failed to decrypt TOTP secret", exception);
        }
    }

    private Cipher totpCipher(int mode, long adminUserId, byte[] nonce)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(TOTP_CIPHER);
        cipher.init(mode, totpKey, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(("mfa:" + adminUserId).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }
}