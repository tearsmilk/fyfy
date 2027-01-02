package me.tearsmilk.startyfy.npc;

import io.netty.buffer.ByteBuf;
import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.net.Raw;
import me.tearsmilk.startyfy.net.TeamPackets;
import me.tearsmilk.startyfy.net.Wire;
import me.tearsmilk.startyfy.util.Skin;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A player that exists only in packets, for servers before 1.21.9 (later there is a real entity for it).
 * The server does not know it, so nothing of it can stay behind.
 */
final class FakePlayer {

    /** Far above what a server counts to. */
    private static final AtomicInteger IDS = new AtomicInteger(1_900_000_000);
    private static final String TEAM = "sf_npc";

    private final StartyFyPlugin plugin;
    final int id = IDS.getAndIncrement();
    private final UUID uuid;
    private final String name;

    FakePlayer(StartyFyPlugin plugin) {
        this.plugin = plugin;
        UUID r = UUID.randomUUID();
        this.uuid = new UUID(r.getMostSignificantBits() & ~0xF000L | 0x2000L, r.getLeastSignificantBits()); // version 2: nobody's account
        this.name = "npc" + Integer.toString(ThreadLocalRandom.current().nextInt(1 << 30), 36);
    }

    static boolean works() {
        return Raw.PROTOCOL < 773 && Raw.knows(Raw.DATA);
    }

    void show(Player to, Location at, Skin skin, Map<EquipmentSlot, ItemStack> gear) {
        List<ByteBuf> all = new ArrayList<>();
        all.add(info(skin));
        ByteBuf b;
        if (Raw.knows(Raw.SPAWN_PLAYER)) {
            b = Raw.packet(Raw.SPAWN_PLAYER);
            Wire.varInt(b, id);
            Raw.uuid(b, uuid);
            place(b, at);
            Raw.angle(b, at.getYaw());
            Raw.angle(b, at.getPitch());
        } else {
            b = Raw.packet(Raw.SPAWN);
            Wire.varInt(b, id);
            Raw.uuid(b, uuid);
            Wire.varInt(b, Raw.PLAYER_TYPE);
            place(b, at);
            Raw.angle(b, at.getPitch());
            Raw.angle(b, at.getYaw());
            Raw.angle(b, at.getYaw());
            Wire.varInt(b, 0);
            b.writeZero(6);
        }
        all.add(b);
        ByteBuf data = Raw.packet(Raw.DATA);
        Wire.varInt(data, id);
        data.writeByte(Raw.PROTOCOL < 755 ? 16 : 17); // which layers of the skin are worn: all
        Wire.varInt(data, 0);
        data.writeByte(0x7F);
        data.writeByte(0xFF);
        all.add(data);
        all.add(head(at.getYaw()));
        TeamPackets.team(to, TEAM, true, "", "", 21, false, false, Collections.singletonList(name));
        Raw.send(to, all.toArray(new ByteBuf[0]));
        gear.forEach((slot, item) -> wear(to, slot, item));
        if (Raw.PROTOCOL < 761) { // older games show everybody they know in the list; the skin needs a moment to load
            plugin.sched().entityLater(to, () -> Raw.send(to, forget()), 60L);
        }
    }

    private ByteBuf info(Skin skin) {
        ByteBuf b = Raw.packet(Raw.INFO);
        if (Raw.PROTOCOL >= 761) {
            b.writeByte(1); // add, not listed
            Wire.varInt(b, 1);
            Raw.uuid(b, uuid);
            Wire.text(b, name);
            properties(b, skin);
            return b;
        }
        Wire.varInt(b, 0);
        Wire.varInt(b, 1);
        Raw.uuid(b, uuid);
        Wire.text(b, name);
        properties(b, skin);
        Wire.varInt(b, 0);
        Wire.varInt(b, 0);
        b.writeBoolean(false);
        if (Raw.PROTOCOL >= 759) {
            b.writeBoolean(false);
        }
        return b;
    }

    private static void properties(ByteBuf b, Skin skin) {
        Wire.varInt(b, skin == null ? 0 : 1);
        if (skin != null) {
            Wire.text(b, "textures");
            Wire.text(b, skin.value);
            b.writeBoolean(skin.signature != null);
            if (skin.signature != null) {
                Wire.text(b, skin.signature);
            }
        }
    }

    private ByteBuf forget() {
        ByteBuf b;
        if (Raw.PROTOCOL >= 761) {
            b = Raw.packet(Raw.INFO_REMOVE);
        } else {
            b = Raw.packet(Raw.INFO);
            Wire.varInt(b, 4);
        }
        Wire.varInt(b, 1);
        Raw.uuid(b, uuid);
        return b;
    }

    private static void place(ByteBuf b, Location at) {
        b.writeDouble(at.getX());
        b.writeDouble(at.getY());
        b.writeDouble(at.getZ());
    }

    private ByteBuf head(double yaw) {
        ByteBuf b = Raw.packet(Raw.HEAD);
        Wire.varInt(b, id);
        Raw.angle(b, yaw);
        return b;
    }

    void turn(Player to, float yaw, float pitch) {
        ByteBuf b = Raw.packet(Raw.LOOK);
        Wire.varInt(b, id);
        Raw.angle(b, yaw);
        Raw.angle(b, pitch);
        b.writeBoolean(true);
        Raw.send(to, b, head(yaw));
    }

    void hide(Player to) {
        ByteBuf b = Raw.packet(Raw.REMOVE);
        if (Raw.PROTOCOL != 755) { // 1.17 removes one at a time
            Wire.varInt(b, 1);
        }
        Wire.varInt(b, id);
        Raw.send(to, b, forget());
        TeamPackets.members(to, TEAM, false, Collections.singletonList(name));
    }

    // ---------------------------------------------------------------- items

    private void wear(Player to, EquipmentSlot slot, ItemStack item) {
        try {
            LivingEntity me = (LivingEntity) Proxy.newProxyInstance(LivingEntity.class.getClassLoader(), new Class<?>[] {LivingEntity.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getEntityId": return id;
                    case "hashCode": return id;
                    case "equals": return proxy == args[0];
                    default: throw new UnsupportedOperationException(method.getName());
                }
            });
            Player.class.getMethod("sendEquipmentChange", LivingEntity.class, EquipmentSlot.class, ItemStack.class).invoke(to, me, slot, item);
        } catch (NoSuchMethodException e) {
            old(to, slot, item);
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.trouble("Equipment of an npc", e);
        }
    }

    /** 1.16.5 and 1.17: the API cannot send items of others. */
    private void old(Player to, EquipmentSlot slot, ItemStack item) {
        try {
            String craft = org.bukkit.Bukkit.getServer().getClass().getPackage().getName();
            String nms = craft.replace("org.bukkit.craftbukkit", "net.minecraft.server");
            Object stack = Class.forName(craft + ".inventory.CraftItemStack").getMethod("asNMSCopy", ItemStack.class).invoke(null, item);
            Object place = Class.forName(craft + ".CraftEquipmentSlot").getMethod("getNMS", EquipmentSlot.class).invoke(null, slot);
            Object pair = Class.forName("com.mojang.datafixers.util.Pair").getMethod("of", Object.class, Object.class).invoke(null, place, stack);
            Class<?> type;
            try {
                type = Class.forName(nms + ".PacketPlayOutEntityEquipment");
            } catch (ClassNotFoundException e) {
                type = Class.forName("net.minecraft.network.protocol.game.PacketPlayOutEntityEquipment");
            }
            Object packet = type.getConstructor(int.class, List.class).newInstance(id, new ArrayList<>(Collections.singletonList(pair)));
            Object handle = to.getClass().getMethod("getHandle").invoke(to);
            for (java.lang.reflect.Field f : handle.getClass().getFields()) {
                if (f.getType().getSimpleName().equals("PlayerConnection")) {
                    Object connection = f.get(handle);
                    for (Method m : connection.getClass().getMethods()) {
                        if (m.getName().equals("sendPacket") && m.getParameterCount() == 1) {
                            m.invoke(connection, packet);
                            return;
                        }
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.trouble("Equipment of an npc", e);
        }
    }
}
