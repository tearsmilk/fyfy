package me.tearsmilk.startyfy.auth;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import me.tearsmilk.startyfy.net.Channels;
import me.tearsmilk.startyfy.net.Trim;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Between the network and the server for everybody who has not logged in. He may be a stranger who typed the name of an
 * admin, and some packets ask only whether that name is an operator, without any event a plugin could stop. So only what
 * the waiting place needs comes through, everything else is dropped; and the things of the owner are not sent to him.
 * It sits in every new connection from its first moment and goes away when the player has logged in.
 */
final class Curtain extends ChannelDuplexHandler {

    private static final String NAME = "startyfy_curtain";
    /** Packets by the names of their classes, old and new. */
    private static final Set<String> HIDDEN = set("PacketPlayOutWindowItems", "PacketPlayOutSetSlot", "ClientboundContainerSetContentPacket",
            "ClientboundContainerSetSlotPacket", "ClientboundSetPlayerInventoryPacket", "ClientboundTagQueryPacket", "PacketPlayOutNBTQuery");
    /** Where he sits is not told while he is taken off the animal he left the server on. */
    private static final Set<String> SEAT = set("ClientboundPlayerPositionPacket", "PacketPlayOutPosition", "ClientboundSetPassengersPacket",
            "PacketPlayOutMount", "ClientboundMoveVehiclePacket", "PacketPlayOutVehicleMove");
    private static final Set<String> ALLOWED = set(
            "ServerboundKeepAlivePacket", "PacketPlayInKeepAlive", "ServerboundPongPacket", "PacketPlayInTransaction", "ServerboundPingRequestPacket",
            "ServerboundAcceptTeleportationPacket", "PacketPlayInTeleportAccept", "ServerboundMovePlayerPacket", "PacketPlayInFlying",
            "ServerboundChatPacket", "PacketPlayInChat", "ServerboundChatCommandPacket", "ServerboundChatCommandSignedPacket",
            "ServerboundChatAckPacket", "ServerboundChatSessionUpdatePacket", "ServerboundClientInformationPacket", "PacketPlayInSettings",
            "ServerboundResourcePackPacket", "PacketPlayInResourcePackStatus", "ServerboundConfigurationAcknowledgedPacket",
            "ServerboundPlayerLoadedPacket", "ServerboundClientTickEndPacket", "ServerboundChunkBatchReceivedPacket", "ServerboundCookieResponsePacket");
    private static final Set<String> CHUNKS = set("ClientboundLevelChunkWithLightPacket", "ClientboundSetChunkCacheCenterPacket", "ClientboundForgetLevelChunkPacket",
            "PacketPlayOutViewCentre", "PacketPlayOutUnloadChunk", "PacketPlayOutMapChunk");
    private static final Set<String> ENTITIES = set("ClientboundAddEntityPacket", "PacketPlayOutSpawnEntity");
    /** While he is brought from the real place to the waiting place only what cannot tell a place goes to him. */
    private static final java.util.regex.Pattern PLACELESS = java.util.regex.Pattern.compile("(Clientbound|PacketPlayOut)(\\w*(Login|Respawn|Chat|Title|Text|ActionBar"
            + "|KeepAlive|Ping|Pong|Transaction|Abilities|HeldItem|HeldSlot|SetCarried|Health|Experience|Time|Tags|Commands|PlayerInfo|Recipe|Advancements|AwardStats|Statistic"
            + "|Scoreboard|Objective|Score|PlayerTeam|Boss|ChangeDifficulty|ServerDifficulty|Border|ServerData|CustomPayload|TabList|PlayerListHeader|GameEvent|GameStateChange"
            + "|Attributes|ResourcePack|Cookie|ChunkBatch|CacheRadius|ViewDistance|SimulationDistance|Ticking|Cooldown|DefaultSpawnPosition"
            + "|RemoveEntities|EntityDestroy|StartConfiguration)\\w*|SpawnPosition|WindowItems|SetSlot|ContainerSet\\w+|SetPlayerInventoryPacket|EntityStatus|EntityEventPacket)");
    private static final Set<String> WORLD = set("ClientboundLoginPacket", "ClientboundRespawnPacket", "PacketPlayOutLogin", "PacketPlayOutRespawn");
    private static final int MAX_HELD = 32;
    private static final int MAX_HELD_BYTES = 64 * 1024;
    private static final Map<Class<?>, Boolean> KNOWN = new ConcurrentHashMap<>();

    private final AuthModule auth;
    /** A visitor is behind it: it stays even when the module is switched off. */
    private volatile boolean kept;
    // from here on event loop only
    private boolean seatHidden;
    /** The game has begun, before that the client and the server only agree on settings. */
    private boolean playing;
    private boolean settingsAsked;
    /** The server tells at the join whether this name is an operator. A guest learns it after the login. */
    private Object level;
    /** What client mods have said meanwhile. They say it once, so it is handed on after the login. */
    private final List<Object> held = new ArrayList<>();
    private int heldBytes;
    /** Folia, the owner left dead: the chunk of the waiting place, only what is around it may be told after the respawn. */
    private int[] respawnTo;
    /** the number of the player himself in the game */
    private int self = -2;

    /**
     * Old Folia asks nobody before it sends the place of the player. From the login packet until the join event has
     * decided who he is nothing is sent: pairs of packet and promise, null = nothing is kept back.
     */
    private List<Object[]> waiting;
    private boolean decided;

    Curtain(AuthModule auth) {
        this.auth = auth;
    }

    private static Set<String> set(String... names) {
        return new HashSet<>(Arrays.asList(names));
    }

    /** "net.minecraft...ServerboundMovePlayerPacket$Pos" -> "ServerboundMovePlayerPacket" */
    private static String name(Class<?> type) {
        String n = type.getName();
        n = n.substring(n.lastIndexOf('.') + 1);
        return n.indexOf('$') > 0 ? n.substring(0, n.indexOf('$')) : n;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object message) {
        if (!kept && !auth.on() || passes(message, playing)) {
            String name = name(message.getClass());
            if (name.equals("ServerboundConfigurationAcknowledgedPacket") && !settingsAsked) {
                release(message, 0); // nobody has asked for it
                return;
            }
            if (name.equals("ServerboundFinishConfigurationPacket")) {
                playing = true;
            } else if (name.equals("ServerboundConfigurationAcknowledgedPacket")) {
                playing = false;
                settingsAsked = false;
            } else if (respawnTo != null && (name.equals("ServerboundClientCommandPacket") || name.equals("PacketPlayInClientCommand"))) {
                seatHidden = true;
            }
            ctx.fireChannelRead(message);
        } else if (isPayload(message) && held.size() < MAX_HELD && heldBytes + size(message, 0) <= MAX_HELD_BYTES) {
            heldBytes += size(message, 0);
            held.add(message);
        } else {
            release(message, 0);
        }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        held.forEach(m -> release(m, 0));
        held.clear();
        forgetWaiting();
        ctx.fireChannelInactive();
    }

    private void forgetWaiting() {
        if (waiting != null) {
            waiting.forEach(w -> {
                ReferenceCountUtil.release(w[0]);
                ((ChannelPromise) w[1]).tryFailure(new java.nio.channels.ClosedChannelException());
            });
            waiting = null;
        }
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) {
        send(ctx);
    }

    /** Now it is known what he may see. */
    private void send(ChannelHandlerContext ctx) {
        if (waiting != null) {
            List<Object[]> all = waiting;
            waiting = null;
            decided = true;
            all.forEach(w -> write(ctx, w[0], (ChannelPromise) w[1]));
            ctx.flush();
        }
    }

    private static boolean isPayload(Object message) {
        String name = name(message.getClass());
        return name.equals("ServerboundCustomPayloadPacket") || name.equals("PacketPlayInCustomPayload");
    }

    /** @param playing false while client and server agree on the settings: answers to dialogs and the like belong there */
    static boolean passes(Object message, boolean playing) {
        Class<?> type = message.getClass();
        if (!playing && type.getName().contains(".protocol.common.")) {
            return true;
        }
        if (KNOWN.computeIfAbsent(type, t -> harmless(t.getName()))) {
            return true;
        }
        String name = name(type);
        if (name.equals("ServerboundClientCommandPacket") || name.equals("PacketPlayInClientCommand")) {
            return respawn(message);
        }
        return isPayload(message) && channelNote(message, 0);
    }

    /** @param type the full name of the class of a packet */
    static boolean harmless(String type) {
        if (!type.startsWith("net.minecraft.")) {
            return true; // not a packet
        }
        String n = type.substring(type.lastIndexOf('.') + 1);
        n = n.indexOf('$') > 0 ? n.substring(0, n.indexOf('$')) : n;
        return ALLOWED.contains(n) || n.startsWith("PacketLogin") || n.startsWith("PacketHandshaking") || n.startsWith("PacketStatus")
                || type.matches(".*\\.protocol\\.(handshake|login|status|configuration|cookie|ping)\\..*");
    }

    /** The same packet asks for the statistics and more; only the respawn is needed. */
    private static boolean respawn(Object message) {
        for (Field f : message.getClass().getDeclaredFields()) {
            if (f.getType().isEnum() && !Modifier.isStatic(f.getModifiers())) {
                try {
                    f.setAccessible(true);
                    return ((Enum<?>) f.get(message)).ordinal() == 0;
                } catch (ReflectiveOperationException | RuntimeException e) {
                    return false;
                }
            }
        }
        return false;
    }

    /** Only what kind of client it is and which channels it knows; the messages of client mods wait for the login. */
    private static boolean channelNote(Object o, int depth) {
        for (Field f : o.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) {
                continue;
            }
            try {
                f.setAccessible(true);
                Object v = f.get(o);
                if (v == null || v instanceof ByteBuf) {
                    continue;
                }
                String type = v.getClass().getSimpleName();
                if (type.equals("BrandPayload") || (type.equals("MinecraftKey") || type.equals("ResourceLocation") || type.equals("Identifier"))
                        && v.toString().matches("minecraft:(brand|register|unregister)")) {
                    return true;
                }
                if (depth == 0 && v.getClass().getName().startsWith("net.minecraft.") && channelNote(v, 1)) {
                    return true;
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                return false;
            }
        }
        return false;
    }

    /** The bytes in a packet; its buffers are in it or in the message of the mod inside it. */
    private static int size(Object o, int depth) {
        int[] sum = {64};
        inside(o, depth, v -> sum[0] += v instanceof ByteBuf ? ((ByteBuf) v).capacity() : ((byte[]) v).length);
        return sum[0];
    }

    static void release(Object message, int depth) {
        ReferenceCountUtil.release(message);
        inside(message, depth, v -> {
            if (v instanceof ByteBuf && ((ByteBuf) v).refCnt() > 0) {
                ((ByteBuf) v).release();
            }
        });
    }

    private static void inside(Object o, int depth, Consumer<Object> buffer) {
        for (Field f : o.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) {
                continue;
            }
            try {
                f.setAccessible(true);
                Object v = f.get(o);
                if (v instanceof ByteBuf || v instanceof byte[]) {
                    buffer.accept(v);
                } else if (v != null && depth == 0 && !v.getClass().getName().startsWith("java.")) {
                    inside(v, 1, buffer);
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                // nothing to find there
            }
        }
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
        String name = name(message.getClass());
        boolean shut = kept || auth.on();
        if (waiting != null && name.contains("Disconnect")) {
            forgetWaiting(); // thrown out before anything was decided
        } else if (waiting != null && shut) {
            waiting.add(new Object[] {message, promise});
            return;
        } else if (waiting != null) {
            send(ctx); // switched off meanwhile
        } else if (shut && !kept && !decided && auth.limbo().late() && (name.equals("PacketPlayOutLogin") || name.equals("ClientboundLoginPacket"))) {
            waiting = new ArrayList<>();
            waiting.add(new Object[] {message, promise});
            return;
        }
        if (name.equals("ClientboundStartConfigurationPacket")) {
            settingsAsked = true;
        }
        if (shut && (name.equals("ClientboundEntityEventPacket") || name.equals("PacketPlayOutEntityStatus")) && isLevel(message)) {
            level = message;
            promise.trySuccess();
            return;
        }
        if (shut && (kept || !Limbo.askedBefore) && WORLD.contains(name)) {
            try {
                ctx.write(Trim.death(message), promise);
            } catch (ReflectiveOperationException | RuntimeException e) {
                auth.unknownPacket(e);
                ctx.write(message, promise);
            }
        } else if (HIDDEN.contains(name) && auth.hideInventory && shut || seatHidden && SEAT.contains(name)
                || seatHidden && respawnTo != null && tells(message, name)) {
            ReferenceCountUtil.release(message);
            promise.trySuccess();
        } else {
            ctx.write(message, promise);
        }
    }

    /** 24 to 28: the level of an operator, 0 to 4. */
    private static boolean isLevel(Object message) {
        for (Field f : message.getClass().getDeclaredFields()) {
            if (f.getType() == byte.class && !Modifier.isStatic(f.getModifiers())) {
                try {
                    f.setAccessible(true);
                    byte event = f.getByte(message);
                    return event >= 24 && event <= 28;
                } catch (ReflectiveOperationException | RuntimeException e) {
                    return false;
                }
            }
        }
        return false;
    }

    /** Whether a packet about a chunk is not about the surroundings of the waiting place. */
    private boolean far(Object message) {
        int[] at = chunk(message, 0);
        return at == null || Math.abs(at[0] - respawnTo[0]) > 34 || Math.abs(at[1] - respawnTo[1]) > 34;
    }

    /** Whether this packet could tell him where the real place is. */
    private boolean tells(Object message, String name) {
        if (name.equals("ClientboundBundlePacket")) { // an animal with all that belongs to it
            Iterable<?> parts = parts(message);
            if (parts != null) {
                for (Object part : parts) {
                    if (ENTITIES.contains(name(part.getClass()))) {
                        return farEntity(part);
                    }
                }
            }
            return true;
        }
        if (ENTITIES.contains(name)) {
            return farEntity(message);
        }
        if (name.equals("ClientboundSetChunkCacheCenterPacket") || name.equals("PacketPlayOutViewCentre")) {
            int[] at = chunk(message, 0);
            return at == null || at[0] != respawnTo[0] || at[1] != respawnTo[1];
        }
        if (CHUNKS.contains(name)) {
            return far(message);
        }
        if (name.equals("ClientboundSetEntityDataPacket") || name.equals("PacketPlayOutEntityMetadata")) { // of a sleeper it names the bed
            return self != firstInt(message);
        }
        return !placeless(name);
    }

    static boolean placeless(String name) {
        return PLACELESS.matcher(name).matches();
    }

    private static Iterable<?> parts(Object bundle) {
        for (Class<?> type = bundle.getClass(); type != Object.class; type = type.getSuperclass()) {
            for (Field f : type.getDeclaredFields()) {
                if (Iterable.class.isAssignableFrom(f.getType()) && !Modifier.isStatic(f.getModifiers())) {
                    try {
                        f.setAccessible(true);
                        return (Iterable<?>) f.get(bundle);
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    private static int firstInt(Object message) {
        for (Field f : message.getClass().getDeclaredFields()) {
            if (f.getType() == int.class && !Modifier.isStatic(f.getModifiers())) {
                try {
                    f.setAccessible(true);
                    return f.getInt(message);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    return -1;
                }
            }
        }
        return -1;
    }

    /** An animal beside the owner would tell where he is as well. */
    private boolean farEntity(Object message) {
        double[] at = new double[3];
        int n = 0;
        for (Field f : message.getClass().getDeclaredFields()) {
            if (f.getType() == double.class && !Modifier.isStatic(f.getModifiers()) && n < 3) {
                try {
                    f.setAccessible(true);
                    at[n++] = f.getDouble(message);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    return true;
                }
            }
        }
        return n < 3 || Math.abs(at[0] / 16 - respawnTo[0]) > 11 || Math.abs(at[2] / 16 - respawnTo[1]) > 11;
    }

    private static int[] chunk(Object o, int depth) {
        int[] at = new int[2];
        int n = 0;
        for (Field f : o.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            try {
                f.setAccessible(true);
                if (f.getType() == int.class && n < 2) {
                    at[n++] = f.getInt(o);
                } else if (depth == 0 && f.getType().getSimpleName().matches("ChunkPos|ChunkCoordIntPair")) {
                    return chunk(f.get(o), 1);
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                return null;
            }
        }
        return n < 2 ? null : at;
    }

    /** From his respawn until {@link #hideSeat} says false only the waiting place is told. */
    static void expectRespawn(Player player, int chunkX, int chunkZ) {
        Channel c = Channels.of(player);
        if (c != null) {
            c.eventLoop().execute(() -> {
                if (c.pipeline().get(NAME) instanceof Curtain) {
                    ((Curtain) c.pipeline().get(NAME)).respawnTo = new int[] {chunkX, chunkZ};
                }
            });
        }
    }

    static String handlerName() {
        return NAME;
    }

    static void close(AuthModule auth, Player player) {
        Channel c = Channels.of(player);
        close(auth, c, true);
        if (c != null) {
            int id = player.getEntityId();
            int[] only = player.isDead() ? null : auth.limbo().chunk(); // a dead one is brought away after his respawn
            c.eventLoop().execute(() -> {
                if (c.pipeline().get(NAME) instanceof Curtain) {
                    Curtain curtain = (Curtain) c.pipeline().get(NAME);
                    curtain.self = id;
                    if (curtain.waiting != null && only != null) {
                        curtain.seatHidden = true;
                        curtain.respawnTo = only;
                    }
                    curtain.send(c.pipeline().context(NAME));
                }
            });
        }
    }

    /** @param joined he is in the game, else the settings are still being agreed on */
    static void close(AuthModule auth, Channel c, boolean joined) {
        if (c != null) {
            c.eventLoop().execute(() -> {
                if (!c.isActive() || c.pipeline().get("packet_handler") == null) {
                    return;
                }
                if (c.pipeline().get(NAME) == null) {
                    c.pipeline().addBefore("packet_handler", NAME, new Curtain(auth));
                }
                if (c.pipeline().get(NAME) instanceof Curtain) {
                    ((Curtain) c.pipeline().get(NAME)).kept = true;
                    ((Curtain) c.pipeline().get(NAME)).playing |= joined;
                }
            });
        }
    }

    /** In the order of the packets the caller sends. */
    static void hideSeat(Player player, boolean hidden) {
        Channel c = Channels.of(player);
        if (c != null) {
            c.eventLoop().execute(() -> {
                if (c.pipeline().get(NAME) instanceof Curtain) {
                    ((Curtain) c.pipeline().get(NAME)).seatHidden = hidden;
                    if (!hidden) {
                        ((Curtain) c.pipeline().get(NAME)).respawnTo = null;
                    }
                }
            });
        }
    }

    /** @param then on the event loop after the curtain is gone */
    static void open(Player player, Runnable then) {
        Channel c = Channels.of(player);
        if (c == null) {
            then.run();
            return;
        }
        c.eventLoop().execute(() -> {
            ChannelHandlerContext ctx = c.pipeline().context(NAME);
            if (ctx != null) {
                List<Object> late = new ArrayList<>();
                if (ctx.handler() instanceof Curtain) {
                    ((Curtain) ctx.handler()).send(ctx);
                    late.addAll(((Curtain) ctx.handler()).held);
                    ((Curtain) ctx.handler()).held.clear();
                    if (((Curtain) ctx.handler()).level != null) {
                        ctx.write(((Curtain) ctx.handler()).level);
                    }
                }
                late.forEach(ctx::fireChannelRead);
                c.pipeline().remove(NAME);
            }
            then.run();
        });
    }
}
