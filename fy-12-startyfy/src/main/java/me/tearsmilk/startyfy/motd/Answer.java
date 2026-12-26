package me.tearsmilk.startyfy.motd;

import org.bukkit.Bukkit;
import org.bukkit.event.server.ServerListPingEvent;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** The parts of the answer that only Paper and its forks can change. */
final class Answer {

    private static Class<?> type;
    private static Method client;
    private static Method protocol;
    private static Method setOnline;
    private static Method setVersion;
    private static Method setProtocol;
    private static Method hide;
    private static Method sample;
    /** 1.20.6+: any text; before it a whole profile. */
    private static Constructor<?> listed;
    private static Method profile;

    static {
        try {
            type = Class.forName("com.destroystokyo.paper.event.server.PaperServerListPingEvent");
            client = type.getMethod("getClient");
            protocol = client.getReturnType().getMethod("getProtocolVersion");
            setOnline = type.getMethod("setNumPlayers", int.class);
            setVersion = type.getMethod("setVersion", String.class);
            setProtocol = type.getMethod("setProtocolVersion", int.class);
            hide = type.getMethod("setHidePlayers", boolean.class);
            try {
                sample = type.getMethod("getListedPlayers");
                listed = Class.forName(type.getName() + "$ListedPlayerInfo").getConstructor(String.class, UUID.class);
            } catch (ReflectiveOperationException e) {
                sample = type.getMethod("getPlayerSample");
                profile = Bukkit.class.getMethod("createProfile", UUID.class, String.class);
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            type = null; // Spigot
        }
    }

    private final ServerListPingEvent event;

    private Answer(ServerListPingEvent event) {
        this.event = event;
    }

    /** Null on Spigot. */
    static Answer of(ServerListPingEvent event) {
        return type != null && type.isInstance(event) ? new Answer(event) : null;
    }

    private static Object call(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(method.getName(), e.getCause() == null ? e : e.getCause());
        }
    }

    /** The version of the game that asks, not above 0 when it does not say. */
    int client() {
        return (Integer) call(protocol, call(client, event));
    }

    void online(int number) {
        call(setOnline, event, number);
    }

    void version(String text) {
        call(setVersion, event, text);
    }

    /** The game shows the text of the version only when it thinks that it is another one than its own. */
    void otherVersion() {
        call(setProtocol, event, -1);
    }

    void hidePlayers() {
        call(hide, event, true);
    }

    @SuppressWarnings("unchecked")
    void hover(List<String> lines) {
        List<Object> list = (List<Object>) call(sample, event);
        list.clear();
        for (int i = 0; i < lines.size(); i++) {
            UUID id = UUID.nameUUIDFromBytes(("line " + i).getBytes(StandardCharsets.UTF_8));
            try {
                list.add(listed != null ? listed.newInstance(lines.get(i), id) : profile.invoke(null, id, lines.get(i)));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("players.hover", e.getCause() == null ? e : e.getCause());
            }
        }
    }
}
