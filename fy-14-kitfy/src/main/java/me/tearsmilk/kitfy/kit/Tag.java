package me.tearsmilk.kitfy.kit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.UUID;

/**
 * What is written into a bundle: kit|id|owner|expires|signature. The signature needs the secret of this server, so a
 * bundle cannot be made up, and the id is used up once, so a copy is worth nothing. No Bukkit.
 */
public final class Tag {

    /** The kit, or "?name" for a list of kits one of which comes by chance. */
    public final String kit;
    public final String id;
    /** Null = anybody. */
    public final UUID owner;
    /** 0 = never. */
    public final long expires;
    private final String text;

    private Tag(String kit, String id, UUID owner, long expires, String text) {
        this.kit = kit;
        this.id = id;
        this.owner = owner;
        this.expires = expires;
        this.text = text;
    }

    public static Tag make(byte[] secret, String kit, String id, UUID owner, long expires) {
        String body = kit + "|" + id + "|" + (owner == null ? "" : owner) + "|" + expires;
        return new Tag(kit, id, owner, expires, body + "|" + sign(secret, body));
    }

    /** Null when it is not from this server or was changed. */
    public static Tag read(byte[] secret, String text) {
        int split = text == null ? -1 : text.lastIndexOf('|');
        if (split < 0) {
            return null;
        }
        String body = text.substring(0, split);
        if (!MessageDigest.isEqual(sign(secret, body).getBytes(StandardCharsets.UTF_8), text.substring(split + 1).getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        return parse(text);
    }

    /** Without a look at the signature: for tags out of our own files. Null when it is damaged. */
    static Tag parse(String text) {
        String[] f = text.split("\\|", -1);
        try {
            return new Tag(f[0], f[1], f[2].isEmpty() ? null : UUID.fromString(f[2]), Long.parseLong(f[3]), text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String sign(byte[] secret, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            byte[] sum = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                out.append(String.format("%02x", sum[i]));
            }
            return out.toString();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** From 0 to 1, fixed when the bundle was made, and nobody can work it out without the secret. */
    double chance(byte[] secret) {
        return Long.parseLong(sign(secret, "chance|" + id).substring(0, 13), 16) / (double) (1L << 52);
    }

    public boolean mystery() {
        return kit.startsWith("?");
    }

    @Override
    public String toString() {
        return text;
    }
}
