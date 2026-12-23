package me.tearsmilk.startyfy.net;

import io.netty.buffer.ByteBuf;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Teams and the sidebar as packets for one player: they work on Folia and beside scoreboards of other plugins.
 * Up to 26.1 written by ourselves; later by the classes of the server, which have readable names there.
 */
public final class TeamPackets {

    private static final String[] VISIBLE = {"always", "never"};
    private static Modern modern;
    private static final boolean RAW = Raw.knows(Raw.TEAM);

    static {
        if (!RAW) {
            try {
                modern = new Modern();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                modern = null;
            }
        }
    }

    private TeamPackets() {}

    /** Whether this server can do it at all. */
    public static boolean works() {
        return RAW || modern != null;
    }

    /**
     * @param fresh the player's game does not know the team yet
     * @param color 0-15 as in colour codes, 21 = none: colours the name itself
     */
    public static void team(Player to, String team, boolean fresh, String prefix, String suffix, int color, boolean nameVisible, boolean collide, Collection<String> who) {
        if (!RAW) {
            modern.team(to, team, fresh, prefix, suffix, color, nameVisible, collide, who);
            return;
        }
        ByteBuf b = Raw.packet(Raw.TEAM);
        Wire.text(b, team);
        b.writeByte(fresh ? 0 : 2);
        Raw.chat(b, team);
        b.writeByte(3);
        if (Raw.PROTOCOL >= 770) {
            Wire.varInt(b, nameVisible ? 0 : 1);
            Wire.varInt(b, collide ? 0 : 1);
        } else {
            Wire.text(b, VISIBLE[nameVisible ? 0 : 1]);
            Wire.text(b, VISIBLE[collide ? 0 : 1]);
        }
        Wire.varInt(b, color);
        Raw.chat(b, prefix);
        Raw.chat(b, suffix);
        if (fresh) {
            names(b, who);
        }
        Raw.send(to, b);
    }

    private static void names(ByteBuf b, Collection<String> who) {
        Wire.varInt(b, who.size());
        who.forEach(n -> Wire.text(b, n));
    }

    public static void members(Player to, String team, boolean add, Collection<String> who) {
        if (!RAW) {
            modern.members(to, team, add, who);
            return;
        }
        ByteBuf b = Raw.packet(Raw.TEAM);
        Wire.text(b, team);
        b.writeByte(add ? 3 : 4);
        names(b, who);
        Raw.send(to, b);
    }

    public static void remove(Player to, String team) {
        if (!RAW) {
            modern.remove(to, team);
            return;
        }
        ByteBuf b = Raw.packet(Raw.TEAM);
        Wire.text(b, team);
        b.writeByte(1);
        Raw.send(to, b);
    }

    /** @param mode 0 = new, 1 = remove, 2 = another title */
    public static void sidebar(Player to, String name, int mode, String title) {
        if (!RAW) {
            modern.sidebar(to, name, mode, title);
            return;
        }
        ByteBuf b = Raw.packet(Raw.OBJECTIVE);
        Wire.text(b, name);
        b.writeByte(mode);
        if (mode != 1) {
            Raw.chat(b, title);
            Wire.varInt(b, 0);
            if (Raw.PROTOCOL >= 765) {
                b.writeByte(1);
                Wire.varInt(b, 0); // numbers on the right are not shown
            }
        }
        if (mode != 0) {
            Raw.send(to, b);
            return;
        }
        ByteBuf d = Raw.packet(Raw.DISPLAY);
        if (Raw.PROTOCOL >= 764) {
            Wire.varInt(d, 1);
        } else {
            d.writeByte(1);
        }
        Wire.text(d, name);
        Raw.send(to, b, d);
    }

    /** Puts a line into the sidebar; its text is the prefix of a team with this one member. */
    public static void line(Player to, String sidebar, String member, int score) {
        if (!RAW) {
            modern.line(to, sidebar, member, score);
            return;
        }
        ByteBuf b = Raw.packet(Raw.SCORE);
        Wire.text(b, member);
        if (Raw.PROTOCOL < 765) {
            Wire.varInt(b, 0);
        }
        Wire.text(b, sidebar);
        Wire.varInt(b, score);
        if (Raw.PROTOCOL >= 765) {
            b.writeByte(0);
            b.writeByte(0);
        }
        Raw.send(to, b);
    }

    /** The same through net.minecraft classes of 26.x. */
    private static final class Modern {

        private static final String GAME = "net.minecraft.network.protocol.game.";
        private final Class<?> boardType = Class.forName("net.minecraft.world.scores.Scoreboard");
        private final Class<?> teamType = Class.forName("net.minecraft.world.scores.PlayerTeam");
        private final Class<?> componentType = Class.forName("net.minecraft.network.chat.Component");
        private final Class<?> objectiveType = Class.forName("net.minecraft.world.scores.Objective");
        private final Class<?> teamPacket = Class.forName(GAME + "ClientboundSetPlayerTeamPacket");
        private final Method toVanilla;
        private final Class<?> packetType = Class.forName("net.minecraft.network.protocol.Packet");

        Modern() throws ReflectiveOperationException {
            toVanilla = Class.forName(craft("util.CraftChatMessage")).getMethod("fromStringOrNull", String.class, boolean.class);
        }

        private static String craft(String name) {
            return org.bukkit.Bukkit.getServer().getClass().getPackage().getName() + "." + name;
        }

        private Object text(String legacy) throws ReflectiveOperationException {
            Object c = toVanilla.invoke(null, legacy, false);
            return c != null ? c : componentType.getMethod("literal", String.class).invoke(null, legacy);
        }

        private void send(Player to, Object packet) throws ReflectiveOperationException {
            Object handle = to.getClass().getMethod("getHandle").invoke(to);
            Object connection = handle.getClass().getField("connection").get(handle);
            connection.getClass().getMethod("send", packetType).invoke(connection, packet);
        }

        private Object make(String team, String prefix, String suffix, int color, boolean visible, boolean collide, Collection<String> who) throws ReflectiveOperationException {
            Object t = teamType.getConstructor(boardType, String.class).newInstance(boardType.getConstructor().newInstance(), team);
            teamType.getMethod("setPlayerPrefix", componentType).invoke(t, text(prefix));
            teamType.getMethod("setPlayerSuffix", componentType).invoke(t, text(suffix));
            for (Method m : teamType.getMethods()) {
                if (m.getParameterCount() != 1) {
                    continue;
                }
                Class<?> p = m.getParameterTypes()[0];
                if (m.getName().equals("setNameTagVisibility") || m.getName().equals("setCollisionRule")) {
                    boolean yes = m.getName().equals("setCollisionRule") ? collide : visible;
                    m.invoke(t, p.getEnumConstants()[yes ? 0 : 1]);
                } else if (m.getName().equals("setColor")) {
                    color(t, m, p, color);
                }
            }
            @SuppressWarnings("unchecked")
            Collection<String> players = (Collection<String>) teamType.getMethod("getPlayers").invoke(t);
            players.addAll(who);
            return t;
        }

        /** The colour is a ChatFormatting, in newer versions maybe an Optional of something. */
        private static void color(Object team, Method m, Class<?> p, int color) throws ReflectiveOperationException {
            if (color > 15) {
                return; // none, as a new team has
            }
            if (p.isEnum() && p.getEnumConstants().length > color) {
                m.invoke(team, p.getEnumConstants()[color]);
            } else if (p == Optional.class) {
                Class<?> named = (Class<?>) ((java.lang.reflect.ParameterizedType) m.getGenericParameterTypes()[0]).getActualTypeArguments()[0];
                if (named.isEnum() && named.getEnumConstants().length > color) {
                    m.invoke(team, Optional.of(named.getEnumConstants()[color]));
                }
            }
        }

        void team(Player to, String team, boolean fresh, String prefix, String suffix, int color, boolean visible, boolean collide, Collection<String> who) {
            run(() -> send(to, teamPacket.getMethod("createAddOrModifyPacket", teamType, boolean.class)
                    .invoke(null, make(team, prefix, suffix, color, visible, collide, who), fresh)));
        }

        void members(Player to, String team, boolean add, Collection<String> who) {
            run(() -> {
                Class<?> action = Class.forName(teamPacket.getName() + "$Action");
                Object t = make(team, "", "", 21, true, true, new ArrayList<>());
                for (String n : who) {
                    send(to, teamPacket.getMethod("createPlayerPacket", teamType, String.class, action).invoke(null, t, n, action.getEnumConstants()[add ? 0 : 1]));
                }
            });
        }

        void remove(Player to, String team) {
            run(() -> send(to, teamPacket.getMethod("createRemovePacket", teamType).invoke(null, make(team, "", "", 21, true, true, new ArrayList<>()))));
        }

        private Object blank() throws ReflectiveOperationException {
            return Class.forName("net.minecraft.network.chat.numbers.BlankFormat").getField("INSTANCE").get(null);
        }

        void sidebar(Player to, String name, int mode, String title) {
            run(() -> {
                Class<?> criteria = Class.forName("net.minecraft.world.scores.criteria.ObjectiveCriteria");
                Class<?> render = Class.forName(criteria.getName() + "$RenderType");
                Object o = null;
                for (Constructor<?> c : objectiveType.getConstructors()) {
                    if (c.getParameterCount() == 7) {
                        o = c.newInstance(boardType.getConstructor().newInstance(), name, criteria.getField("DUMMY").get(null), text(title), render.getEnumConstants()[0], false, blank());
                    }
                }
                send(to, Class.forName(GAME + "ClientboundSetObjectivePacket").getConstructor(objectiveType, int.class).newInstance(o, mode));
                if (mode == 0) {
                    Class<?> slot = Class.forName("net.minecraft.world.scores.DisplaySlot");
                    send(to, Class.forName(GAME + "ClientboundSetDisplayObjectivePacket").getConstructor(slot, objectiveType).newInstance(slot.getField("SIDEBAR").get(null), o));
                }
            });
        }

        void line(Player to, String sidebar, String member, int score) {
            run(() -> send(to, Class.forName(GAME + "ClientboundSetScorePacket").getConstructor(String.class, String.class, int.class, Optional.class, Optional.class)
                    .newInstance(member, sidebar, score, Optional.empty(), Optional.empty())));
        }

        private interface Code {
            void run() throws ReflectiveOperationException;
        }

        private static void run(Code c) {
            try {
                c.run();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Teams on this version of the server", e.getCause() != null ? e.getCause() : e);
            }
        }
    }

    /** A copy for callers that keep a list of their own. */
    public static List<String> list(String one) {
        List<String> out = new ArrayList<>();
        out.add(one);
        return out;
    }
}
