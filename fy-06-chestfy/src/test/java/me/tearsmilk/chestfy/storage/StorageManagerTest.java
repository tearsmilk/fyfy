package me.tearsmilk.chestfy.storage;

import me.tearsmilk.chestfy.economy.BuiltInEconomy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.UnsafeValues;
import org.bukkit.inventory.ItemFactory;
import org.bukkit.inventory.ItemStack;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.CRC32;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** The files and the life of storages in memory; items are plain here, their data needs a real server. */
public class StorageManagerTest {

    private static final UUID ID = new UUID(1, 2);

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private Path file;
    private StorageManager manager;
    private static int game;

    /** Just enough of a server for Bukkit to write and read an item without data. */
    @BeforeClass
    public static void server() {
        ClassLoader loader = StorageManagerTest.class.getClassLoader();
        Logger logger = Logger.getLogger("test");
        logger.setLevel(Level.OFF);
        Object unsafe = Proxy.newProxyInstance(loader, new Class<?>[] {UnsafeValues.class}, (proxy, method, args) ->
                method.getName().equals("getDataVersion") ? (Object) game
                        : method.getName().equals("getMaterial") ? Material.getMaterial((String) args[0]) : null);
        Object items = Proxy.newProxyInstance(loader, new Class<?>[] {ItemFactory.class}, (proxy, method, args) ->
                method.getReturnType() == boolean.class ? (Object) true : null);
        if (Bukkit.getServer() == null) {
            Bukkit.setServer((Server) Proxy.newProxyInstance(loader, new Class<?>[] {Server.class}, (proxy, method, args) ->
                    method.getName().equals("getUnsafe") ? unsafe : method.getName().equals("getItemFactory") ? items
                            : method.getName().equals("getLogger") ? logger
                            : method.getReturnType() == String.class ? "test" : null));
        }
    }

    @Before
    public void open() {
        game = 2586;
        file = folder.getRoot().toPath().resolve("data/" + ID + ".cfy");
        manager = manager();
    }

    private StorageManager manager() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        return new StorageManager(folder.getRoot(), logger);
    }

    private static <T> T get(CompletableFuture<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    private void refused(String why) throws Exception {
        byte[] before = Files.readAllBytes(file);
        try {
            get(manager.acquire(ID));
            fail("opened although " + why);
        } catch (ExecutionException e) {
            assertTrue(e.getCause() instanceof BrokenStorageException);
        }
        assertArrayEquals(why, before, Files.readAllBytes(file));
        assertNull(manager.loaded(ID));
    }

    private Storage filled() throws Exception {
        Storage storage = get(manager.acquire(ID));
        storage.name("Игрок");
        storage.extra(-5);
        storage.purchased(3);
        storage.permission(9);
        storage.imported(Storage.Import.DONE);
        storage.set(0, new ItemStack(Material.DIAMOND, 64));
        storage.set(5000, new ItemStack(Material.STONE, 127));
        assertTrue(get(manager.save(storage)));
        return storage;
    }

    @Test
    public void everythingComesBack() throws Exception {
        manager.release(filled());
        manager.shutdown();
        manager = manager();
        Storage read = get(manager.acquire(ID));
        assertEquals("Игрок", read.name());
        assertEquals(Arrays.asList(-5, 3, 9), Arrays.asList(read.extra(), read.purchased(), read.permission()));
        assertEquals(Storage.Import.DONE, read.imported());
        assertEquals(Arrays.asList(0, 5000), read.occupied());
        assertEquals(new ItemStack(Material.DIAMOND, 64), read.get(0));
        assertEquals(new ItemStack(Material.STONE, 127), read.get(5000));
        assertFalse(read.dirty());
    }

    @Test
    public void anyDamageIsRefusedAndTheFileIsNotTouched() throws Exception {
        manager.release(filled());
        manager.shutdown();
        byte[] good = Files.readAllBytes(file);
        manager = manager();
        for (int length = 0; length < good.length; length += 7) {
            Files.write(file, Arrays.copyOf(good, length));
            refused("cut at " + length);
        }
        for (int at = 0; at < good.length; at += 5) {
            byte[] bad = good.clone();
            bad[at] ^= 0x10;
            Files.write(file, bad);
            refused("byte " + at + " is wrong");
        }
        Files.write(file, good);
        assertEquals(2, get(manager.acquire(ID)).used()); // repaired: no restart needed
        assertTrue(Files.list(folder.getRoot().toPath().resolve("broken")).count() > 1);
    }

    @Test
    public void aNewerFormatAndAForeignFileAreRefused() throws Exception {
        manager.release(filled());
        manager.shutdown();
        byte[] good = Files.readAllBytes(file);
        manager = manager();
        for (int at : new int[] {4, 12}) { // the format, the owner
            ByteBuffer changed = ByteBuffer.wrap(good.clone());
            changed.putInt(at, 99);
            CRC32 crc = new CRC32();
            crc.update(changed.array(), 0, good.length - 8);
            changed.putLong(good.length - 8, crc.getValue());
            Files.write(file, changed.array());
            refused("the number at " + at + " is not ours");
        }
    }

    @Test
    public void theStorageIsSharedWhileHeldAndForgottenAfterwards() throws Exception {
        Storage first = get(manager.acquire(ID));
        assertSame(first, get(manager.acquire(ID)));
        manager.release(first);
        first.set(1, new ItemStack(Material.STONE));
        manager.release(first); // still unwritten: a rejoin in the same moment must see the item
        Storage again = get(manager.acquire(ID));
        assertEquals(1, again.used());
        manager.release(again);
        manager.shutdown();
        assertNull(manager.loaded(ID));
        assertNotSame(first, get(manager().acquire(ID)));
    }

    @Test
    public void whatWaitsForTheFileRunsInTheOrderItWasAskedFor() throws Exception {
        CountDownLatch busy = new CountDownLatch(1);
        manager.onDisk(storage -> { // the file is being read until everybody has asked
            try {
                busy.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, () -> { });
        List<Integer> order = new ArrayList<>();
        List<Integer> asked = new ArrayList<>();
        List<CompletableFuture<Boolean>> all = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            int number = i;
            asked.add(i);
            all.add(manager.with(ID, storage -> order.add(number)));
        }
        busy.countDown();
        for (CompletableFuture<Boolean> one : all) {
            one.get(20, TimeUnit.SECONDS);
        }
        assertEquals(asked, order);
    }

    @Test
    public void aFailedWriteStaysInMemoryAndIsTriedAgain() throws Exception {
        Path data = file.getParent();
        Storage storage = get(manager.acquire(new UUID(3, 3)));
        Files.write(data, new byte[1]); // a file where the folder should be
        storage.set(0, new ItemStack(Material.STONE));
        assertFalse(get(manager.save(storage)));
        manager.release(storage);
        assertSame(storage, manager.loaded(storage.owner()));
        Files.delete(data);
        manager.retry();
        manager.shutdown();
        assertNull(manager.loaded(storage.owner()));
        assertEquals(1, get(manager().acquire(storage.owner())).used());
    }

    @Test
    public void aLinkedDataFolderWorks() throws Exception {
        File elsewhere = folder.newFolder("elsewhere");
        Files.createSymbolicLink(file.getParent(), elsewhere.toPath());
        Files.createSymbolicLink(folder.getRoot().toPath().resolve("broken"), folder.newFolder("elsewhere2").toPath());
        manager.release(filled());
        manager.shutdown();
        assertTrue(new File(elsewhere, ID + ".cfy").isFile());
        assertTrue(Files.isSymbolicLink(file.getParent()));
    }

    @Test
    public void nothingIsLostWhenStoppingAndNothingStartsAfterwards() throws Exception {
        Storage storage = get(manager.acquire(ID));
        for (int i = 0; i < 200; i++) {
            storage.set(i, new ItemStack(Material.STONE, 1 + i % 64));
            manager.save(storage);
        }
        storage.set(200, new ItemStack(Material.DIRT)); // never asked to be saved
        manager.shutdown();
        try {
            get(manager.acquire(new UUID(7, 7)));
            fail("opened while stopping");
        } catch (ExecutionException e) {
            assertTrue(e.getCause() instanceof IllegalStateException);
        }
        storage.set(201, new ItemStack(Material.DIRT));
        assertTrue(get(manager.save(storage))); // an event after the stop is written at once
        assertEquals(202, get(manager().acquire(ID)).used());
    }

    @Test
    public void theFileOfAnOlderGameIsKeptOnceAndOnlyThreeOfThem() throws Exception {
        Path old = file.getParent().resolve("old");
        manager.release(filled());
        manager.shutdown();
        byte[] first = Files.readAllBytes(file);
        assertFalse(Files.exists(old)); // a new file and saves on the same game leave nothing
        for (int next : new int[] {3000, 3000, 3100, 3200, 3300}) {
            game = next;
            manager = manager();
            Storage storage = get(manager.acquire(ID));
            assertFalse(next == 3000 && storage.game == 2586 && Files.exists(old)); // reading alone copies nothing
            storage.set(next, new ItemStack(Material.DIRT));
            assertTrue(get(manager.save(storage)));
            storage.set(1, new ItemStack(Material.DIRT, next % 64 + 1));
            manager.release(storage);
            manager.shutdown();
            if (next == 3000) {
                assertArrayEquals(first, Files.readAllBytes(old.resolve("2586/" + ID + ".cfy")));
            }
        }
        for (int kept : new int[] {3000, 3100, 3200}) {
            assertTrue(Files.exists(old.resolve(kept + "/" + ID + ".cfy")));
        }
        assertFalse(Files.exists(old.resolve("2586/" + ID + ".cfy")));
        assertFalse(Files.exists(old.resolve("3300")));
        Files.copy(old.resolve("3000/" + ID + ".cfy"), file, StandardCopyOption.REPLACE_EXISTING);
        assertEquals(4, get(manager().acquire(ID)).used()); // and it works when put back
    }

    @Test
    public void aFileOfTheFirstFormatIsReadAndKept() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x43465931);
        out.writeInt(1);
        out.writeLong(1L);
        out.writeLong(2L);
        out.writeUTF("Old");
        out.writeInt(5);
        out.writeInt(4);
        out.writeInt(3);
        out.writeByte(2);
        out.writeInt(0);
        CRC32 crc = new CRC32();
        crc.update(bytes.toByteArray(), 0, bytes.size());
        out.writeLong(crc.getValue());
        Files.createDirectories(file.getParent());
        Files.write(file, bytes.toByteArray());
        Storage storage = get(manager.acquire(ID));
        assertEquals(Arrays.asList(5, 4, 3, 0L), Arrays.<Object>asList(storage.extra(), storage.purchased(), storage.permission(), storage.payment()));
        assertEquals(Storage.Import.DONE, storage.imported());
        storage.extra(6);
        assertTrue(get(manager.save(storage)));
        assertArrayEquals(bytes.toByteArray(), Files.readAllBytes(file.getParent().resolve("old/0/" + ID + ".cfy")));
    }

    /** The disk as it is at every moment a kill may hit a purchase: slots or money, never both and never neither. */
    @Test
    public void aKillDuringAPurchaseCostsNobodyAnything() throws Exception {
        OfflinePlayer player = (OfflinePlayer) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {OfflinePlayer.class}, (proxy, method, args) -> ID);
        Path money = folder.getRoot().toPath().resolve("balances.yml");
        BuiltInEconomy economy = economy();
        economy.set(player, 100);
        List<byte[][]> disks = new ArrayList<>();
        manager.onDisk(s -> economy.settle(s.owner(), s.payment()), () -> {
            disks.add(new byte[][] {read(money), read(file)});
            economy.save();
            disks.add(new byte[][] {read(money), read(file)});
        });
        Storage storage = get(manager.acquire(ID));
        storage.name("a");
        assertTrue(get(manager.save(storage)));
        for (int i = 1; i <= 2; i++) {
            long number = economy.pay(player, 30, storage.payment());
            assertTrue(number > storage.payment());
            storage.payment(number);
            storage.extra(i);
            assertTrue(get(manager.save(storage)));
            disks.add(new byte[][] {read(money), read(file)});
            if (i == 1) { // the second one stays open, like after a kill before the note was removed
                economy.close(ID, number, false);
            }
        }
        economy.save();
        disks.add(new byte[][] {read(money), read(file)});
        assertEquals(9, disks.size());
        for (byte[][] disk : disks.subList(1, disks.size())) {
            Files.write(money, disk[0]);
            Files.deleteIfExists(file);
            if (disk[1] != null) {
                Files.write(file, disk[1]);
            }
            BuiltInEconomy after = economy();
            StorageManager restarted = manager();
            restarted.onDisk(s -> after.settle(s.owner(), s.payment()), after::save);
            for (int again = 0; again < 2; again++) { // settled once, not at every loading
                Storage loaded = get(restarted.acquire(ID));
                assertEquals(100, after.balance(player) + 30 * loaded.extra(), 0);
                restarted.release(loaded);
            }
            restarted.shutdown();
            after.save();
            assertFalse(new String(read(money), StandardCharsets.UTF_8).contains("open"));
        }
    }

    private BuiltInEconomy economy() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        return new BuiltInEconomy(folder.getRoot(), logger);
    }

    private static byte[] read(Path path) {
        try {
            return Files.exists(path) ? Files.readAllBytes(path) : null;
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    // ---- a player with a new id ----

    private static final UUID NEW = new UUID(7, 7);

    private Path at(UUID id) {
        return folder.getRoot().toPath().resolve("data/" + id + ".cfy");
    }

    private static List<Integer> amounts(Storage s) {
        List<Integer> all = new ArrayList<>();
        for (int slot : s.occupied()) {
            all.add(s.get(slot).getAmount());
        }
        java.util.Collections.sort(all);
        return all;
    }

    private void restart() {
        manager.shutdown();
        manager = manager();
    }

    @Test
    public void everythingFollowsToANewIdAndBack() throws Exception {
        manager.release(filled());
        restart();
        assertTrue(get(manager.move(ID, NEW)));
        assertFalse("twice changes nothing", get(manager.move(ID, NEW)));
        assertFalse(Files.exists(file));
        restart();
        Storage s = get(manager.acquire(NEW));
        assertEquals(Arrays.asList(0, 5000), s.occupied());
        assertEquals(Arrays.asList(-5, 3, 9), Arrays.asList(s.extra(), s.purchased(), s.permission()));
        assertEquals(Storage.Import.DONE, s.imported());
        assertEquals("\u0418\u0433\u0440\u043e\u043a", s.name());
        manager.release(s);
        assertEquals(0, get(manager.acquire(ID)).used());
        assertTrue(get(manager.move(NEW, ID)));
        restart();
        assertEquals(Arrays.asList(64, 127), amounts(get(manager.acquire(ID))));
        assertEquals(0, get(manager.acquire(NEW)).used());
    }

    @Test
    public void ifBothHaveSomethingNothingIsLost() throws Exception {
        manager.release(filled());
        Storage own = get(manager.acquire(NEW));
        own.purchased(2);
        own.set(0, new ItemStack(Material.DIRT, 1));
        own.set(1, new ItemStack(Material.DIRT, 2));
        // he is in the world with the chest open: the move happens in what he sees
        assertTrue(get(manager.move(ID, NEW)));
        assertSame(own, manager.loaded(NEW));
        assertEquals(Arrays.asList(1, 2, 64, 127), amounts(own));
        assertEquals("his own stacks keep their slots", 1, own.get(0).getAmount());
        assertEquals("the other one is in the first free slot", 64, own.get(2).getAmount());
        assertEquals(127, own.get(5000).getAmount());
        assertEquals(5, own.purchased());
        assertFalse(own.dirty());
        own.set(3, new ItemStack(Material.DIRT, 3));
        manager.release(own);
        restart();
        assertEquals(Arrays.asList(1, 2, 3, 64, 127), amounts(get(manager.acquire(NEW))));
        assertEquals(0, get(manager.acquire(ID)).used());
    }

    /** The power goes off after each single step; the note, the new file, the old file. */
    @Test
    public void aCrashAnywhereNeitherLosesNorDoubles() throws Exception {
        manager.release(filled());
        Storage own = get(manager.acquire(NEW));
        own.set(0, new ItemStack(Material.DIRT, 1));
        manager.release(own);
        manager.shutdown();
        byte[] oldFile = Files.readAllBytes(file);
        byte[] newFile = Files.readAllBytes(at(NEW));
        manager = manager();
        assertTrue(get(manager.move(ID, NEW)));
        manager.shutdown();
        byte[] merged = Files.readAllBytes(at(NEW));
        Path note = folder.getRoot().toPath().resolve("moves/" + ID + "_" + NEW + ".cfy");
        assertFalse(Files.exists(note));
        for (int step = 0; step < 4; step++) {
            for (UUID first : new UUID[] {ID, NEW, null}) { // whoever is asked for first
                Files.deleteIfExists(note);
                Files.write(at(NEW), step < 2 ? newFile : merged);
                Files.write(file, oldFile);
                if (step > 0) {
                    Files.write(note, merged);
                }
                if (step == 3) {
                    Files.delete(file);
                }
                manager = manager();
                if (step == 0 || first == null) {
                    get(manager.move(ID, NEW));
                }
                if (first == ID) {
                    assertEquals("step " + step, 0, get(manager.acquire(ID)).used());
                }
                assertEquals("step " + step + " first " + first, Arrays.asList(1, 64, 127), amounts(get(manager.acquire(NEW))));
                assertEquals("step " + step, 0, get(manager.acquire(ID)).used());
                assertFalse(get(manager.move(ID, NEW)));
                assertFalse(Files.exists(note));
                manager.shutdown();
            }
        }
    }

    @Test
    public void nothingMovesWhenOneOfTheTwoCannotBeRead() throws Exception {
        manager.release(filled());
        manager.shutdown();
        byte[] good = Files.readAllBytes(file);
        byte[] bad = Arrays.copyOf(good, good.length - 9);
        manager = manager();
        Files.write(at(NEW), bad);
        for (UUID[] way : new UUID[][] {{ID, NEW}, {NEW, ID}}) {
            try {
                get(manager.move(way[0], way[1]));
                fail("moved");
            } catch (ExecutionException e) {
                assertTrue(e.getCause() instanceof IOException);
            }
            assertArrayEquals(good, Files.readAllBytes(file));
            assertArrayEquals(bad, Files.readAllBytes(at(NEW)));
        }
        Files.delete(at(NEW));
        assertTrue("repaired, it works", get(manager.move(ID, NEW)));
        assertEquals(2, get(manager.acquire(NEW)).used());
    }

    @Test
    public void aDiskThatFailsInTheMiddleIsTriedAgain() throws Exception {
        manager.release(filled());
        restart();
        Path moved = folder.getRoot().toPath().resolve("data/moved");
        Files.write(moved, new byte[1]); // the folder for the old file cannot be made
        Storage now = get(manager.acquire(NEW));
        try {
            get(manager.move(ID, NEW));
            fail("done");
        } catch (ExecutionException e) {
            assertTrue(e.getCause() instanceof IOException);
        }
        assertEquals("he has his things in any case", 2, now.used());
        try {
            get(manager.acquire(ID));
            fail("the old one must not open meanwhile, its items would be there twice");
        } catch (ExecutionException e) {
            assertTrue(e.getCause() instanceof BrokenStorageException);
        }
        now.set(1, new ItemStack(Material.DIRT, 1));
        Files.delete(moved);
        manager.retry();
        restart();
        assertEquals(Arrays.asList(1, 64, 127), amounts(get(manager.acquire(NEW))));
        assertEquals(0, get(manager.acquire(ID)).used());
    }

    @Test
    public void anImportThatWasCutOffGoesOnUnderTheNewId() throws Exception {
        Storage s = filled();
        s.imported(Storage.Import.PENDING);
        java.util.TreeMap<Integer, Storage.Held> list = new java.util.TreeMap<>();
        list.put(4, new Storage.Held(new ItemStack(Material.DIAMOND, 64), null));
        assertTrue(get(manager.writeImport(new Storage.Snapshot(ID, "a", 0, 0, 0, Storage.Import.DONE, 0L, list, 0L, Storage.NEW))));
        manager.release(s);
        assertTrue(get(manager.move(ID, NEW)));
        restart();
        assertEquals(Storage.Import.PENDING, get(manager.acquire(NEW)).imported());
        assertEquals("the slots are those of the vanilla chest", 64, get(manager.readImport(NEW)).items.get(4).item.getAmount());
    }

    /** balances.yml may still call it open when it could not be written: the slots are there, the money must not come back. */
    @Test
    public void aPurchaseThatHasMovedIsNotPaidBack() throws Exception {
        Storage s = filled();
        s.payment(50);
        manager.release(s);
        restart();
        assertTrue(get(manager.move(ID, NEW)));
        restart();
        List<Long> known = new ArrayList<>();
        manager.onDisk(storage -> known.add(storage.payment()), () -> { });
        assertFalse(get(manager.move(ID, NEW)));
        assertEquals(java.util.Collections.singletonList(50L), known);
        assertEquals(50L, get(manager.acquire(ID)).payment());
    }
}
