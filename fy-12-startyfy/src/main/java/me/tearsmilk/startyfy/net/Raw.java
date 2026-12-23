package me.tearsmilk.startyfy.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Packets written byte by byte in the protocol of this server, for things its API cannot do: teams on Folia, players that
 * are not there. A number of a packet is known from a table; without it nothing is sent.
 */
public final class Raw {

    public static final int INFO = 0;
    public static final int INFO_REMOVE = 1;
    public static final int SPAWN_PLAYER = 2;
    public static final int SPAWN = 3;
    public static final int DATA = 4;
    /** A place for an entity: "teleport" before 1.21.2, "position sync" after. */
    public static final int PLACE = 5;
    public static final int HEAD = 6;
    public static final int LOOK = 7;
    public static final int REMOVE = 8;
    public static final int TEAM = 9;
    public static final int OBJECTIVE = 10;
    public static final int DISPLAY = 11;
    public static final int SCORE = 12;

    /** protocol, the version it came with, the packets above in this order, the number of the entity type "player" */
    private static final String[] TABLE = {
            "754 1.16.5 32 - 04 00 44 56 3a 29 36 4c 4a 43 4d 106",
            "755 1.17 36 - 04 00 4d 61 3e 2b 3a 55 53 4c 56 111",
            "756 1.17.1 36 - 04 00 4d 61 3e 2b 3a 55 53 4c 56 111",
            "757 1.18 36 - 04 00 4d 62 3e 2b 3a 55 53 4c 56 111",
            "758 1.18.2 36 - 04 00 4d 62 3e 2b 3a 55 53 4c 56 111",
            "759 1.19 34 - 02 00 4d 63 3c 28 38 55 53 4c 56 116",
            "760 1.19.2 37 - 02 00 50 66 3f 2a 3b 58 56 4f 59 116",
            "761 1.19.3 36 35 02 00 4e 64 3e 29 3a 56 54 4d 57 117",
            "762 1.19.4 3a 39 03 01 52 68 42 2d 3e 5a 58 51 5b 122",
            "763 1.20 3a 39 03 01 52 68 42 2d 3e 5a 58 51 5b 122",
            "764 1.20.2 3c 3b - 01 54 6b 44 2e 40 5c 5a 53 5d 122",
            "765 1.20.3 3c 3b - 01 56 6d 46 2e 40 5e 5c 55 5f 124",
            "766 1.20.5 3e 3d - 01 58 70 48 30 42 60 5e 57 61 128",
            "767 1.21.1 3e 3d - 01 58 70 48 30 42 60 5e 57 61 128",
            "768 1.21.3 40 3f - 01 5d 20 4d 32 47 67 64 5c 68 148",
            "769 1.21.4 40 3f - 01 5d 20 4d 32 47 67 64 5c 68 147",
            "770 1.21.5 3f 3e - 01 5c 1f 4c 31 46 66 63 5b 67 148",
            "771 1.21.6 3f 3e - 01 5c 1f 4c 31 46 66 63 5b 67 149",
            "772 1.21.8 3f 3e - 01 5c 1f 4c 31 46 66 63 5b 67 149",
            "773 1.21.9 44 43 - 01 61 23 51 36 4b 6b 68 60 6c 151",
            "774 1.21.11 44 43 - 01 61 23 51 36 4b 6b 68 60 6c 155",
            "775 26.1 46 45 - 01 63 23 53 38 4d 6d 6a 62 6e 155"
    };

    /** The protocol this server speaks itself, or -1 when we do not know it. */
    public static final int PROTOCOL = protocol();
    public static final int PLAYER_TYPE;
    private static final int[] IDS;

    static {
        int[] ids = null;
        int type = -1;
        for (String line : TABLE) {
            String[] p = line.split(" ");
            if (Integer.parseInt(p[0]) == PROTOCOL) {
                ids = new int[13];
                for (int i = 0; i < ids.length; i++) {
                    ids[i] = p[i + 2].equals("-") ? -1 : Integer.parseInt(p[i + 2], 16);
                }
                type = Integer.parseInt(p[15]);
            }
        }
        IDS = ids;
        PLAYER_TYPE = type;
    }

    private Raw() {}

    private static int protocol() {
        if (Bukkit.getServer() == null) {
            return -1; // unit tests
        }
        try {
            return (Integer) Bukkit.getUnsafe().getClass().getMethod("getProtocolVersion").invoke(Bukkit.getUnsafe());
        } catch (ReflectiveOperationException | RuntimeException e) {
            // Spigot
        }
        Map<String, Integer> known = new HashMap<>();
        String[] all = {"1.16.5=754", "1.16.4=754", "1.17=755", "1.17.1=756", "1.18=757", "1.18.1=757", "1.18.2=758", "1.19=759", "1.19.1=760", "1.19.2=760", "1.19.3=761",
                "1.19.4=762", "1.20=763", "1.20.1=763", "1.20.2=764", "1.20.3=765", "1.20.4=765", "1.20.5=766", "1.20.6=766", "1.21=767", "1.21.1=767", "1.21.2=768",
                "1.21.3=768", "1.21.4=769", "1.21.5=770", "1.21.6=771", "1.21.7=772", "1.21.8=772", "1.21.9=773", "1.21.10=773", "1.21.11=774", "26.1=775", "26.1.1=775", "26.1.2=775"};
        for (String s : all) {
            known.put(s.substring(0, s.indexOf('=')), Integer.parseInt(s.substring(s.indexOf('=') + 1)));
        }
        return known.getOrDefault(Bukkit.getBukkitVersion().split("-")[0], -1);
    }

    public static boolean knows(int packet) {
        return IDS != null && IDS[packet] >= 0;
    }

    /** A new packet with its number in front. */
    public static ByteBuf packet(int packet) {
        ByteBuf out = Unpooled.buffer();
        Wire.varInt(out, IDS[packet]);
        return out;
    }

    /** Takes the packets; from any thread, in the order of the calls. */
    public static void send(Player to, ByteBuf... packets) {
        Channel c = Channels.of(to);
        ChannelHandlerContext at = c == null || !c.isActive() ? null : c.pipeline().context("encoder");
        for (ByteBuf b : packets) {
            if (at == null) {
                b.release();
            }
        }
        if (at != null) {
            c.eventLoop().execute(() -> {
                boolean gone = c.pipeline().context("encoder") != at || !c.isActive();
                for (ByteBuf b : packets) {
                    if (gone) {
                        b.release();
                    } else {
                        at.write(b, at.voidPromise());
                    }
                }
                if (!gone) {
                    at.flush();
                }
            });
        }
    }

    public static void uuid(ByteBuf out, UUID id) {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    public static void angle(ByteBuf out, double degrees) {
        out.writeByte((int) Math.floor(degrees * 256 / 360));
    }

    // ---------------------------------------------------------------- texts

    /** A text with colour codes, the way this protocol writes texts. */
    public static void chat(ByteBuf out, String legacy) {
        String json = json(legacy);
        if (PROTOCOL < 765) {
            Wire.text(out, json);
        } else {
            nbt(out, new JsonParser().parse(json), PROTOCOL);
        }
    }

    static String json(String legacy) {
        return ComponentSerializer.toString(new TextComponent(TextComponent.fromLegacyText(legacy)));
    }

    /** Text components as nameless NBT. */
    static void nbt(ByteBuf out, JsonElement e, int protocol) {
        out.writeByte(type(e));
        body(out, e);
    }

    private static int type(JsonElement e) {
        if (e.isJsonObject()) {
            return 10;
        }
        if (e.isJsonArray()) {
            return 9;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        return p.isBoolean() ? 1 : p.isNumber() ? 3 : 8;
    }

    private static void body(ByteBuf out, JsonElement e) {
        switch (type(e)) {
            case 1: out.writeByte(e.getAsBoolean() ? 1 : 0); return;
            case 3: out.writeInt(e.getAsInt()); return;
            case 8: utf(out, e.getAsString()); return;
            case 9: {
                JsonArray a = e.getAsJsonArray();
                JsonArray same = new JsonArray(); // a list holds one kind only: texts become objects
                for (JsonElement x : a) {
                    if (x.isJsonObject()) {
                        same.add(x);
                    } else {
                        JsonObject o = new JsonObject();
                        o.add("text", x);
                        same.add(o);
                    }
                }
                out.writeByte(same.size() == 0 ? 0 : 10);
                out.writeInt(same.size());
                same.forEach(x -> body(out, x));
                return;
            }
            default:
                for (Map.Entry<String, JsonElement> x : e.getAsJsonObject().entrySet()) {
                    if (x.getValue().isJsonNull()) {
                        continue;
                    }
                    out.writeByte(type(x.getValue()));
                    utf(out, x.getKey());
                    body(out, x.getValue());
                }
                out.writeByte(0);
        }
    }

    /** The way Java writes texts: zeros and characters beyond the first 65536 are different from UTF-8. */
    private static void utf(ByteBuf out, String s) {
        String t = s.length() > 10000 ? s.substring(0, 10000) : s;
        try {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            new java.io.DataOutputStream(b).writeUTF(t);
            out.writeBytes(b.toByteArray());
        } catch (java.io.IOException e) {
            byte[] plain = t.replaceAll("[^\\x20-\\x7E]", "?").getBytes(StandardCharsets.US_ASCII);
            out.writeShort(plain.length);
            out.writeBytes(plain);
        }
    }
}
