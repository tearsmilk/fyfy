package me.tearsmilk.startyfy.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.tearsmilk.startyfy.util.Skin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Questions to the official services. Blocking: never on a game or network thread. The addresses can be replaced only on
 * the command line of the server (for tests), not by a file or a command: whoever answers here decides who gets in.
 */
public final class Profiles {

    private static final String SESSION = System.getProperty("startyfy.session-server", "https://sessionserver.mojang.com");
    private static final String API = System.getProperty("startyfy.profile-server", "https://api.mojang.com");

    /** A licence. */
    public static final class Profile {
        public final UUID id;
        public final String name;
        /** null when the answer had none */
        public final Skin skin;

        public Profile(UUID id, String name, Skin skin) {
            this.id = id;
            this.name = name;
            this.skin = skin;
        }
    }

    /** The service did not answer, or not with yes or no. */
    public static class Down extends IOException {
        /** 429: too many questions */
        public final boolean busy;

        Down(String what, boolean busy) {
            super(what);
            this.busy = busy;
        }
    }

    private Profiles() {}

    /** It works, but does not want this question: that is no reason to do without the check. */
    public static final class Refused extends Down {
        Refused(String text, boolean busy) {
            super(text, busy);
        }
    }

    public static boolean official() {
        return SESSION.equals("https://sessionserver.mojang.com");
    }

    /** Who has just joined with this name and this secret; null = nobody. */
    public static Profile joined(String name, String serverId, String ip) throws IOException {
        String url = SESSION + "/session/minecraft/hasJoined?username=" + enc(name) + "&serverId=" + enc(serverId) + (ip == null ? "" : "&ip=" + enc(ip));
        return profile(get(url, false));
    }

    /** The licence that has this name now, without a skin; null = none. */
    public static Profile byName(String name) throws IOException {
        return profile(get(API + "/users/profiles/minecraft/" + enc(name), true));
    }

    /** With its signed skin; null = no such licence. */
    public static Profile byId(UUID id) throws IOException {
        return profile(get(SESSION + "/session/minecraft/profile/" + id.toString().replace("-", "") + "?unsigned=false", true));
    }

    private static String enc(String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8");
    }

    static Profile profile(String json) throws IOException {
        if (json == null) {
            return null;
        }
        try {
            @SuppressWarnings("deprecation")
            JsonObject o = new JsonParser().parse(json).getAsJsonObject();
            Skin skin = null;
            if (o.has("properties")) {
                for (JsonElement e : o.getAsJsonArray("properties")) {
                    JsonObject p = e.getAsJsonObject();
                    if (p.get("name").getAsString().equals("textures") && p.has("signature")) {
                        skin = new Skin(p.get("value").getAsString(), p.get("signature").getAsString());
                    }
                }
            }
            return new Profile(uuid(o.get("id").getAsString()), o.get("name").getAsString(), skin);
        } catch (RuntimeException e) {
            throw new Down("the answer makes no sense", false);
        }
    }

    static UUID uuid(String hex) {
        if (!hex.matches("[0-9a-fA-F]{32}")) {
            throw new IllegalArgumentException("uuid");
        }
        return UUID.fromString(hex.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"));
    }

    /** @return the text, or null for "there is no such thing" */
    private static String get(String url, boolean mayMiss) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(5000);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "StartyFy");
        try {
            int code;
            try {
                code = c.getResponseCode();
            } catch (IOException e) {
                throw new Down(e.toString(), false);
            }
            if (code == 204 || mayMiss && code == 404) {
                return null;
            }
            if (code != 200) {
                throw code >= 500 ? new Down("answer " + code, false) : new Refused("answer " + code, code == 429);
            }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[4096];
                for (int n; (n = in.read(b)) > 0;) {
                    out.write(b, 0, n);
                    if (out.size() > 200_000) {
                        throw new Down("the answer is too long", false);
                    }
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            c.disconnect();
        }
    }
}
