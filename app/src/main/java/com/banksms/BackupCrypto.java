package com.banksms;

import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Versioned, authenticated backup encryption. */
public final class BackupCrypto {
    private static final byte[] MAGIC = { 'H', 'N', 'B', 1 };
    private static final int SALT_SIZE = 16;
    private static final int NONCE_SIZE = 12;
    private static final int ITERATIONS = 210000;

    private static SecretKeySpec key(char[] password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, 256);
        try { return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(), "AES"); }
        finally { spec.clearPassword(); }
    }
    public static boolean isEncrypted(byte[] data) {
        return data.length >= MAGIC.length && Arrays.equals(MAGIC, Arrays.copyOf(data, MAGIC.length));
    }
    public static byte[] encrypt(byte[] plaintext, char[] password) throws Exception {
        byte[] salt = new byte[SALT_SIZE]; byte[] nonce = new byte[NONCE_SIZE];
        SecureRandom random = new SecureRandom(); random.nextBytes(salt); random.nextBytes(nonce);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(MAGIC); byte[] ciphertext = cipher.doFinal(plaintext);
        return ByteBuffer.allocate(MAGIC.length + SALT_SIZE + NONCE_SIZE + ciphertext.length).put(MAGIC).put(salt).put(nonce).put(ciphertext).array();
    }
    public static byte[] decrypt(byte[] data, char[] password) throws Exception {
        if (!isEncrypted(data) || data.length < MAGIC.length + SALT_SIZE + NONCE_SIZE + 16) throw new IllegalArgumentException("Invalid backup");
        ByteBuffer buffer = ByteBuffer.wrap(data); buffer.position(MAGIC.length);
        byte[] salt = new byte[SALT_SIZE]; byte[] nonce = new byte[NONCE_SIZE]; buffer.get(salt); buffer.get(nonce);
        byte[] ciphertext = new byte[buffer.remaining()]; buffer.get(ciphertext);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(MAGIC); return cipher.doFinal(ciphertext);
    }
}
