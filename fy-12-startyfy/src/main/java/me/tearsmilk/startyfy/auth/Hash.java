package me.tearsmilk.startyfy.auth;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** Passwords are kept as PBKDF2-HMAC-SHA256 with a salt of their own. Slow on purpose: never on a game thread. */
public final class Hash {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Hash() {}

    public static String make(String password, int rounds) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        Base64.Encoder b = Base64.getEncoder();
        return "pbkdf2$" + rounds + "$" + b.encodeToString(salt) + "$" + b.encodeToString(derive(password, salt, rounds));
    }

    public static boolean check(String password, String hash) {
        try {
            String[] p = hash.split("\\$");
            if (p.length == 4 && p[0].equals("pbkdf2")) {
                byte[] want = Base64.getDecoder().decode(p[3]);
                return want.length == 32 && MessageDigest.isEqual(want, derive(password, Base64.getDecoder().decode(p[2]), Integer.parseInt(p[1])));
            }
            if (p.length == 4 && p[0].isEmpty() && p[1].equals("SHA")) { // brought over from AuthMe: sha256(sha256(password) + salt)
                return p[3].length() == 64 && MessageDigest.isEqual(hex(sha(hex(sha(password)) + p[2])).getBytes(StandardCharsets.US_ASCII),
                        p[3].toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
            }
        } catch (IllegalArgumentException e) {
            return false; // a damaged record lets nobody in
        }
        return false;
    }

    /** Whether it should be made again with today's settings after a successful login. */
    public static boolean old(String hash, int rounds) {
        return !hash.startsWith("pbkdf2$" + rounds + "$");
    }

    private static byte[] derive(String password, byte[] salt, int rounds) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, rounds, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        } finally {
            spec.clearPassword();
        }
    }

    private static byte[] sha(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder b = new StringBuilder();
        for (byte x : bytes) {
            b.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        return b.toString();
    }
}
