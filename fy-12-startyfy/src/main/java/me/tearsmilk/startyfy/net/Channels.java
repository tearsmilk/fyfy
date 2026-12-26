package me.tearsmilk.startyfy.net;

import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandler;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.List;

/** Finds network connections in the server by the types of fields, because names differ between versions. */
public final class Channels {

    private Channels() {}

    /**
     * The fields of a connection that give a player his UUID and his skin at the login, as a proxy would set them.
     * @return UUID field and property array field, or null when this server has none
     */
    public static Field[] identity(Class<?> connection) {
        try {
            Field id = connection.getField("spoofedUUID");
            Field skin = connection.getField("spoofedProfile");
            return id.getType() == java.util.UUID.class && skin.getType().isArray() && skin.getType().getComponentType().getSimpleName().equals("Property")
                    ? new Field[] {id, skin} : null;
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    /** Before any player is here: whether this server lets a login have the UUID of a licence. */
    public static boolean identities() {
        String craft = Bukkit.getServer().getClass().getPackage().getName();
        for (String name : new String[] {"net.minecraft.network.Connection", "net.minecraft.network.NetworkManager",
                craft.replace("org.bukkit.craftbukkit", "net.minecraft.server") + ".NetworkManager"}) {
            try {
                return identity(Class.forName(name)) != null;
            } catch (ClassNotFoundException e) {
                // the next name
            }
        }
        return false;
    }

    /** From here on this connection logs in with this UUID, as on a server with online-mode=true. Before its login packet goes on. */
    public static void identity(Channel channel, java.util.UUID id, me.tearsmilk.startyfy.util.Skin skin) throws ReflectiveOperationException {
        ChannelHandler connection = channel.pipeline().get("packet_handler");
        Field[] f = connection == null ? null : identity(connection.getClass());
        if (f == null) {
            throw new NoSuchFieldException("the UUID of a connection");
        }
        Class<?> property = f[1].getType().getComponentType();
        Object all = java.lang.reflect.Array.newInstance(property, skin == null ? 0 : 1);
        if (skin != null) {
            java.lang.reflect.Array.set(all, 0, property.getConstructor(String.class, String.class, String.class).newInstance("textures", skin.value, skin.signature));
        }
        f[0].set(connection, id);
        f[1].set(connection, all);
    }

    /** The ports the server listens on; empty when it has not opened them yet. */
    public static List<Channel> listening() throws ReflectiveOperationException {
        Object craft = Bukkit.getServer();
        Object server = craft.getClass().getMethod("getServer").invoke(craft);
        List<Channel> out = new ArrayList<>();
        for (Class<?> c = server.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!f.getType().getSimpleName().startsWith("ServerConnection")) {
                    continue;
                }
                f.setAccessible(true);
                Object connection = f.get(server);
                if (connection == null) {
                    continue;
                }
                for (Field l : connection.getClass().getDeclaredFields()) {
                    if (List.class.isAssignableFrom(l.getType())) {
                        l.setAccessible(true);
                        List<?> list = (List<?>) l.get(connection);
                        synchronized (list) {
                            for (Object o : list) {
                                if (o instanceof ChannelFuture && !out.contains(((ChannelFuture) o).channel())) {
                                    out.add(((ChannelFuture) o).channel());
                                }
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    /** The connection of a player, or null when this server hides it. */
    public static Channel of(Player player) {
        try {
            Object handle = player.getClass().getMethod("getHandle").invoke(player);
            Object found = search(handle, 0);
            return (Channel) found;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** The channel behind a connection object of Paper (the player does not exist yet), or null. */
    public static Channel behind(Object connection) {
        try {
            return (Channel) behind(connection, 0);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static Object behind(Object from, int depth) throws ReflectiveOperationException {
        for (Class<?> c = from.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                String type = f.getType().getSimpleName();
                boolean channel = Channel.class.isAssignableFrom(f.getType());
                if (Modifier.isStatic(f.getModifiers()) || !channel && !(depth < 3 && (type.endsWith("PacketListenerImpl") || type.equals("Connection")))) {
                    continue;
                }
                f.setAccessible(true);
                Object value = f.get(from);
                Object found = value == null || channel ? value : behind(value, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** ServerPlayer -> packet listener -> connection -> channel. */
    private static Object search(Object from, int depth) throws ReflectiveOperationException {
        for (Class<?> c = from.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                String type = f.getType().getSimpleName();
                boolean wanted = depth == 0 ? type.equals("PlayerConnection") || type.equals("ServerGamePacketListenerImpl")
                        : depth == 1 ? type.equals("NetworkManager") || type.equals("Connection") : Channel.class.isAssignableFrom(f.getType());
                if (wanted && !Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    Object value = f.get(from);
                    if (value != null) {
                        return depth == 2 ? value : search(value, depth + 1);
                    }
                }
            }
        }
        return null;
    }

    /** The address the server itself sees (a proxy with the PROXY protocol changes it). */
    public static String ip(Channel channel) {
        SocketAddress address = null;
        ChannelHandler connection = channel.pipeline().get("packet_handler");
        for (Class<?> c = connection == null ? null : connection.getClass(); address == null && c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() == SocketAddress.class && !Modifier.isStatic(f.getModifiers())) {
                    try {
                        f.setAccessible(true);
                        address = (SocketAddress) f.get(connection);
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        address = null;
                    }
                    break;
                }
            }
        }
        return ip(address != null ? address : channel.remoteAddress());
    }

    public static String ip(SocketAddress address) {
        return address instanceof InetSocketAddress && ((InetSocketAddress) address).getAddress() != null
                ? ((InetSocketAddress) address).getAddress().getHostAddress().replaceFirst("%.*$", "") : String.valueOf(address);
    }

    /** For counting: one customer has a whole /64 of IPv6 addresses, so these count as one. An IPv4 address stays as it is. */
    public static String net(String ip) {
        return cut(ip, 64);
    }

    /** The larger piece a renter can get for himself. */
    public static String wide(String ip) {
        return cut(ip, 48);
    }

    private static String cut(String ip, int bits) {
        if (ip.indexOf(':') < 0 || !ip.matches("[0-9a-fA-F:.]+")) {
            return ip;
        }
        try {
            byte[] b = java.net.InetAddress.getByName(ip).getAddress();
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < bits / 8 && b.length == 16; i += 2) {
                out.append(Integer.toHexString((b[i] & 255) << 8 | b[i + 1] & 255)).append(':');
            }
            return b.length == 16 ? out + ":/" + bits : ip;
        } catch (java.net.UnknownHostException e) {
            return ip;
        }
    }

    public static String ip(Player player) {
        return ip(player.getAddress());
    }
}
