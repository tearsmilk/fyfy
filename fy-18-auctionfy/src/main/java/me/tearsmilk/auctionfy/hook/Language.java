package me.tearsmilk.auctionfy.hook;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.tearsmilk.auctionfy.util.SafeFile;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;

/**
 * What the things of the game are called in the language of the players. A server only knows the English names, so the file
 * of the game with the others is fetched once from the makers of the game and kept in data/.
 */
public final class Language {

    private static final String LIST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final String FILES = "https://resources.download.minecraft.net/";

    private volatile Map<String, String> names = Map.of();

    /** Null when it is not known. */
    public String get(String key) {
        return names.get(key);
    }

    public boolean here() {
        return !names.isEmpty();
    }

    /** Not on the main thread. @param fetch whether it may be fetched @param version of the game */
    public void load(File file, String language, String version, boolean fetch, Logger logger) {
        try {
            byte[] text = SafeFile.read(file);
            if (text == null && fetch) {
                String json = fetch(language, version);
                SafeFile.write(file, json);
                text = json.getBytes(StandardCharsets.UTF_8);
                logger.info("The names of things in " + language + " are here, /ah search knows them now");
            }
            if (text != null) {
                names = read(new String(text, StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException e) {
            logger.warning("The names of things in " + language + " could not be fetched, /ah search only knows the English ones and the own names of things. "
                    + "Put the file " + language + ".json of the game to " + file + " if this server has no way out: " + e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Only the names of things, blocks and enchantments. */
    static Map<String, String> read(String json) {
        Map<String, String> out = new HashMap<>();
        JsonParser.parseString(json).getAsJsonObject().entrySet().forEach(e -> {
            if (e.getKey().matches("(item|block|trim_pattern|trim_material|upgrade|filled_map|container)\\..*") && e.getValue().isJsonPrimitive()) {
                out.put(e.getKey(), e.getValue().getAsString());
            }
        });
        return out;
    }

    private static String fetch(String language, String version) throws IOException, InterruptedException {
        JsonObject game = null;
        for (var v : json(LIST).getAsJsonArray("versions")) {
            if (v.getAsJsonObject().get("id").getAsString().equals(version)) {
                game = json(v.getAsJsonObject().get("url").getAsString());
            }
        }
        if (game == null) {
            throw new IOException("there is no version " + version);
        }
        JsonObject all = json(game.getAsJsonObject("assetIndex").get("url").getAsString()).getAsJsonObject("objects");
        JsonObject file = all.getAsJsonObject("minecraft/lang/" + language + ".json");
        if (file == null) {
            throw new IOException("the game has no language " + language);
        }
        String hash = file.get("hash").getAsString();
        return download(FILES + hash.substring(0, 2) + "/" + hash);
    }

    private static JsonObject json(String url) throws IOException, InterruptedException {
        return JsonParser.parseString(download(url)).getAsJsonObject();
    }

    private static String download(String url) throws IOException, InterruptedException {
        try (HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build()) {
            HttpResponse<String> r = c.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (r.statusCode() != 200) {
                throw new IOException(url + " answers " + r.statusCode());
            }
            return r.body();
        }
    }
}
