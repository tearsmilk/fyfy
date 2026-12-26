package me.tearsmilk.startyfy.axe;

import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Everything a chest, sign, spawner, head knows, as the game itself stores it. Bukkit has no call for this, so it goes
 * through the block state of the server: methods are looked up by what they take and give, not by names that change.
 */
public final class Tiles {

    private final Logger log;
    private boolean ready;
    private boolean broken;
    private Method snapshotTag; // CraftBlockEntityState.getSnapshotNBT
    private Method load;        // loadData(tag), or null on old servers
    private Method snapshot;    // getSnapshot, old servers
    private Method handle;      // getHandle, old servers
    private Method tileLoad;    // TileEntity.load(state, tag), old servers
    private Method read;
    private Method write;

    public Tiles(Logger log) {
        this.log = log;
    }

    private synchronized boolean prepare(BlockState state) {
        if (ready || broken) {
            return ready;
        }
        try {
            Class<?> type = state.getClass();
            while (!type.getSimpleName().equals("CraftBlockEntityState")) {
                type = type.getSuperclass();
                if (type == null) {
                    throw new NoSuchMethodException("CraftBlockEntityState");
                }
            }
            snapshotTag = type.getMethod("getSnapshotNBT");
            Class<?> tag = snapshotTag.getReturnType();
            Class<?> io = null;
            for (String name : new String[] {"NbtIo", "NBTCompressedStreamTools"}) {
                try {
                    io = Class.forName(tag.getName().substring(0, tag.getName().lastIndexOf('.') + 1) + name, true, tag.getClassLoader());
                    break;
                } catch (ClassNotFoundException ignored) {
                    // the other name
                }
            }
            if (io == null) {
                throw new NoSuchMethodException("NbtIo");
            }
            for (Method m : io.getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (Modifier.isStatic(m.getModifiers()) && p.length == 1 && p[0] == DataInput.class && m.getReturnType() == tag) {
                    read = m;
                }
                if (Modifier.isStatic(m.getModifiers()) && p.length == 2 && p[0] == tag && p[1] == DataOutput.class) {
                    write = m;
                }
            }
            if (read == null || write == null) {
                throw new NoSuchMethodException("NbtIo.read/write");
            }
            try {
                load = type.getMethod("loadData", tag);
            } catch (NoSuchMethodException old) {
                snapshot = type.getDeclaredMethod("getSnapshot");
                snapshot.setAccessible(true);
                handle = type.getMethod("getHandle");
                Class<?> tile = snapshot.getReturnType();
                for (Method m : tile.getMethods()) {
                    Class<?>[] p = m.getParameterTypes();
                    if (m.getReturnType() == void.class && p.length == 2 && p[0] == handle.getReturnType() && p[1] == tag) {
                        tileLoad = m;
                    }
                }
                if (tileLoad == null) {
                    throw new NoSuchMethodException("load");
                }
            }
            ready = true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            log.log(Level.WARNING, "Contents of chests and signs cannot be kept by the axe on this server", e);
        }
        return ready;
    }

    /** What is in the block, without its place; null when it has nothing of its own or cannot be read. */
    public Nbt.Tag read(Block b) {
        BlockState state = b.getState();
        if (!(state instanceof TileState) || !prepare(state)) {
            return null;
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            write.invoke(null, snapshotTag.invoke(state), new DataOutputStream(bytes));
            Nbt.Tag tag = Nbt.read(bytes.toByteArray());
            tag.remove("x");
            tag.remove("y");
            tag.remove("z");
            tag.remove("keepPacked");
            return tag;
        } catch (IllegalAccessException | InvocationTargetException | IllegalArgumentException e) {
            log.log(Level.WARNING, "The contents of a block could not be read at " + b.getLocation(), e);
            return null;
        }
    }

    /** The block must be there already. */
    public boolean write(Block b, Nbt.Tag tag) {
        BlockState state = b.getState();
        if (!(state instanceof TileState) || !prepare(state)) {
            return false;
        }
        try {
            Nbt.Tag full = tag.copy().set("x", b.getX()).set("y", b.getY()).set("z", b.getZ());
            Object real = read.invoke(null, new DataInputStream(new ByteArrayInputStream(Nbt.bytes(full))));
            if (load != null) {
                load.invoke(state, real);
            } else {
                tileLoad.invoke(snapshot.invoke(state), handle.invoke(state), real);
            }
            return state.update(true, false);
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException e) {
            log.log(Level.WARNING, "The contents of a block could not be set at " + b.getLocation(), e);
            return false;
        }
    }
}
