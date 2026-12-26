package me.tearsmilk.startyfy.auth;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class AuthLogicTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    @Test
    public void hashes() {
        String a = Hash.make("Пароль_1", 20000);
        assertNotEquals("own salt", a, Hash.make("Пароль_1", 20000));
        assertTrue(Hash.check("Пароль_1", a));
        assertFalse(Hash.check("пароль_1", a));
        assertFalse(a.contains("Пароль"));
        assertFalse(Hash.old(a, 20000));
        assertTrue(Hash.old(a, 30000));
        for (String broken : new String[] {"", "pbkdf2$1$$", "pbkdf2$0$AAAA$AAAA", "pbkdf2$x$AAAA$AAAA", "reset:any", "$SHA$$", "$SHA$salt$", a.substring(0, a.length() - 10)}) {
            assertFalse(broken, Hash.check("", broken));
            assertFalse(broken, Hash.check("any", broken));
        }
    }

    /** sha256(sha256("test") + "0123456789abcdef"), counted with other tools */
    @Test
    public void hashOfAuthMe() throws Exception {
        java.security.MessageDigest d = java.security.MessageDigest.getInstance("SHA-256");
        String first = String.format("%064x", new java.math.BigInteger(1, d.digest("test".getBytes(StandardCharsets.UTF_8))));
        assertEquals("9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08", first);
        String second = String.format("%064x", new java.math.BigInteger(1, d.digest((first + "0123456789abcdef").getBytes(StandardCharsets.UTF_8))));
        assertTrue(Hash.check("test", "$SHA$0123456789abcdef$" + second));
        assertFalse(Hash.check("Test", "$SHA$0123456789abcdef$" + second));
        assertTrue(Hash.old("$SHA$0123456789abcdef$" + second, 20000));
    }

    @Test
    public void triesLockThePairFirst() {
        AtomicLong now = new AtomicLong(1_000_000);
        Tries t = new Tries(now::get);
        for (int i = 0; i < 7; i++) {
            t.wrong("steve", "1.1.1.1");
        }
        assertEquals(0, t.locked("steve", "1.1.1.1", false));
        t.wrong("steve", "1.1.1.1");
        assertTrue(t.locked("steve", "1.1.1.1", true) > 0);
        assertEquals("others are free", 0, t.locked("steve", "2.2.2.2", false));
        now.addAndGet(t.lock + 1);
        assertEquals(0, t.locked("steve", "1.1.1.1", false));
    }

    @Test
    public void anAddressCannotTryManyNames() {
        AtomicLong now = new AtomicLong(1_000_000);
        Tries t = new Tries(now::get);
        for (int i = 0; i < 20; i++) {
            t.wrong("name" + i, "1.1.1.1");
            t.right("own", "1.1.1.1"); // logging in to an own account in between does not help
        }
        assertTrue(t.locked("fresh", "1.1.1.1", false) > 0);
    }

    @Test
    public void nobodyLocksTheOwnerOut() {
        AtomicLong now = new AtomicLong(1_000_000);
        Tries t = new Tries(now::get);
        for (int i = 0; i < 60; i++) {
            t.wrong("steve", "9.9.9." + i);
        }
        t.wrong("steve", "8.8.8.8");
        t.wrong("steve", "8.8.8.8");
        assertTrue("strangers are locked after two tries of their own", t.locked("steve", "8.8.8.8", false) > 0);
        assertEquals("the owner is not", 0, t.locked("steve", "7.7.7.7", true));
        assertTrue(t.unlock("steve"));
        assertEquals(0, t.locked("steve", "8.8.8.8", false));
    }

    private static Account acc(String name, String hash) {
        return new Account(name, hash, "1.1.1.1", 5, "2.2.2.2", 6);
    }

    @Test
    public void accountsSurviveARestartAndAHalfLine() throws IOException {
        File f = new File(dir.getRoot(), "data/accounts.txt");
        Accounts a = new Accounts(f);
        assertTrue(a.create(acc("Steve", "h1")));
        assertFalse("the same name in other letters", a.create(acc("sTEVE", "h2")));
        Account was = a.get("STEVE");
        assertTrue(a.replace(was, was.hash("h3")));
        assertFalse("an old record cannot overwrite a new one", a.replace(was, was.hash("h4")));
        assertFalse(a.remove(was));
        assertTrue(a.create(acc("Alex", "h5")));
        assertTrue(a.remove(a.get("alex")));
        Files.write(f.toPath(), "bob\tBob\th".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND); // the power went off
        Accounts b = new Accounts(f);
        assertEquals("h3", b.get("steve").hash);
        assertNull(b.get("alex"));
        assertNull(b.get("bob"));
        assertTrue(b.create(acc("Bob", "h6")));
        assertEquals("h6", new Accounts(f).get("Bob").hash);
    }

    /** A name whose record cannot be understood must not become free for everybody. */
    @Test
    public void aDamagedRecordStopsTheStart() throws IOException {
        File f = new File(dir.getRoot(), "accounts.txt");
        Files.write(f.toPath(), "steve\tSteve\th\t1\tx\t2\t3\t.\n".getBytes(StandardCharsets.UTF_8));
        try {
            new Accounts(f);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("steve"));
        }
    }

    @Test
    public void manyChangesMakeAShortFile() throws IOException {
        File f = new File(dir.getRoot(), "accounts.txt");
        Accounts a = new Accounts(f);
        a.create(acc("Steve", "h0"));
        for (int i = 1; i <= 500; i++) {
            a.replace(a.get("steve"), a.get("steve").hash("h" + i));
        }
        assertEquals("h500", new Accounts(f).get("steve").hash);
        assertEquals(1, Files.readAllLines(f.toPath()).size());
    }

    @Test
    public void rules() {
        Rules r = new Rules(6, 20, Arrays.asList("qwerty", 123456));
        assertEquals("auth.password-weak", r.wrong("Steve1", "steve1"));
        assertEquals("auth.password-weak", r.wrong("a", "QWERTY"));
        assertEquals("auth.password-weak", r.wrong("a", "123456"));
        assertEquals("auth.password-weak", r.wrong("a", "ababab"));
        assertEquals("auth.password-length", r.wrong("a", "abc"));
        assertNull(r.wrong("a", "abc_def"));
    }

    @Test
    public void theLogDoesNotGetPasswords() {
        Redactor r = new Redactor(w -> w.endsWith("login"), n -> n.equals("New"));
        assertTrue(r.hides("Steve issued server command: /login secret"));
        assertTrue(r.hides("Steve issued server command: /startyfy:login secret"));
        assertTrue(r.hides("[12:00:00 INFO]: Steve issued server command: /LOGIN secret"));
        assertTrue("no space, logged in", r.hides("Steve issued server command: /loginZebra_77"));
        assertTrue("no space, not logged in", r.hides("New issued server command: /lZebra_77"));
        assertTrue("a slip of the finger before the login", r.hides("New issued server command: /lgin secret"));
        assertFalse(r.hides("Steve issued server command: /home 1"));
        assertFalse(r.hides("Steve issued server command: /login"));
        assertFalse(r.hides("Steve joined the game"));
    }

    @Test
    public void spacesBeforeTheWord() {
        Redactor r = new Redactor(w -> w.endsWith("login"), n -> n.equals("New"));
        assertTrue(r.hides("Steve issued server command: / login secret"));
        assertTrue(r.hides("Steve issued server command: /\u00a0login secret"));
        assertFalse(r.hides("Steve issued server command: / home 1"));
    }

    @Test
    public void oneIpv6CustomerIsOneAddress() {
        long[] now = {1_000_000};
        Tries t = new Tries(() -> now[0]);
        for (int i = 0; i < 8; i++) {
            t.wrong("steve", "2001:db8:1:2:0:0:0:" + Integer.toHexString(i + 1));
        }
        assertTrue(t.locked("steve", "2001:db8:1:2:ffff:0:0:9", false) > 0);
        assertEquals(0, t.locked("steve", "2001:db8:1:3:0:0:0:1", false));
        assertTrue(t.unlock("2001:db8:1:2:0:0:0:77"));
        assertEquals(0, t.locked("steve", "2001:db8:1:2:ffff:0:0:9", false));
    }

    @Test
    public void aSeatIsNotForEver() {
        long[] now = {1_000_000};
        Tries t = new Tries(() -> now[0]);
        for (int i = 0; i < 5; i++) {
            assertEquals(0, t.idle("steve", "1.2.3.4"));
            t.idled("steve", "1.2.3.4");
        }
        assertTrue(t.idle("steve", "1.2.3.4") > 0);
        assertEquals("others may", 0, t.idle("steve", "1.2.3.5"));
        now[0] += 11 * 60_000;
        assertEquals(0, t.idle("steve", "1.2.3.4"));
    }

    @Test
    public void whatComesThroughBeforeTheLogin() {
        String game = "net.minecraft.network.protocol.game.";
        for (String s : new String[] {game + "ServerboundChangeGameModePacket", game + "ServerboundTeleportToEntityPacket", game + "ServerboundEntityTagQueryPacket",
                game + "ServerboundSetCommandBlockPacket", game + "ServerboundSetCreativeModeSlotPacket", game + "ServerboundCommandSuggestionPacket",
                game + "ServerboundUseItemOnPacket", game + "ServerboundSomethingNewPacket", "net.minecraft.server.v1_16_R3.PacketPlayInSpectate",
                "net.minecraft.server.v1_16_R3.PacketPlayInSetCommandBlock", "net.minecraft.server.v1_16_R3.PacketPlayInEntityNBTQuery",
                game + "ServerboundClientCommandPacket", "net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket"}) {
            assertFalse(s, Curtain.harmless(s));
        }
        for (String s : new String[] {game + "ServerboundMovePlayerPacket$PosRot", game + "ServerboundChatCommandPacket", "net.minecraft.server.v1_16_R3.PacketPlayInChat",
                "net.minecraft.server.v1_16_R3.PacketPlayInFlying$PacketPlayInPosition", "net.minecraft.server.v1_16_R3.PacketLoginInStart",
                "net.minecraft.network.protocol.login.ServerboundHelloPacket", "net.minecraft.network.protocol.configuration.ServerboundFinishConfigurationPacket",
                "net.minecraft.network.protocol.common.ServerboundKeepAlivePacket", "java.lang.String"}) {
            assertTrue(s, Curtain.harmless(s));
        }
    }

    /** Others guess the name from everywhere: the owner still has his known networks, and two tries from a new one. */
    @Test
    public void aLockedNameIsNotClosedForItsOwner() {
        long[] now = {1_000_000};
        Tries t = new Tries(() -> now[0]);
        for (int i = 0; i < 45; i++) {
            t.wrong("steve", "10.0.0." + i);
        }
        assertEquals(0, t.locked("steve", "9.9.9.9", false));
        t.wrong("steve", "9.9.9.9");
        assertEquals(0, t.locked("steve", "9.9.9.9", false));
        t.wrong("steve", "9.9.9.9");
        assertTrue(t.locked("steve", "9.9.9.9", false) > 0);
        assertEquals("known network", 0, t.locked("steve", "9.9.9.9", true));
        Account a = acc("Steve", "h");
        for (int i = 0; i < 5; i++) {
            a = Account.of(a.seen("7.7.7." + i, i).fields());
        }
        assertTrue(a.knows("7.7.7.0") && a.knows("7.7.7.4"));
        assertFalse(a.knows("2.2.2.2"));
        assertTrue("old line of the file", Account.of(new String[] {"Steve", "h", "1.1.1.1", "5", "2.2.2.2", "6"}).knows("2.2.2.2"));
    }

    static final class Message {
        final Object data;

        Message(Object data) {
            this.data = data;
        }
    }

    @Test
    public void droppedPacketsGiveTheirMemoryBack() {
        io.netty.buffer.ByteBuf b = io.netty.buffer.Unpooled.buffer(32);
        Curtain.release(new Message(new Message(b)), 0);
        assertEquals(0, b.refCnt());
    }

    @Test
    public void aDialogBeforeTheJoinIsAnswered() {
        Object answer = new net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket();
        assertTrue(Curtain.passes(answer, false));
        assertFalse("but not from a guest in the game", Curtain.passes(answer, true));
    }

    @Test
    public void aLockedNameGivesOneRenterTwoTriesNotForty() {
        long[] now = {1_000_000};
        Tries t = new Tries(() -> now[0]);
        for (int i = 0; i < 45; i++) {
            t.wrong("steve", "10.0.0." + i);
        }
        int tries = 0;
        for (int net = 1; net <= 20; net++) {
            for (int k = 0; k < 2; k++) {
                String ip = "2001:db8:5:" + Integer.toHexString(net) + ":0:0:0:1";
                if (t.locked("steve", ip, false) == 0) {
                    tries++;
                    t.wrong("steve", ip);
                }
            }
        }
        assertEquals(2, tries);
        assertEquals("another renter", 0, t.locked("steve", "2001:db8:6:1:0:0:0:1", false));
    }

    @Test
    public void aNewPasswordForgetsTheThief() {
        Account a = acc("Steve", "h").seen("6.6.6.6", 1).seen("5.5.5.5", 2);
        assertTrue(a.knows("6.6.6.6"));
        assertTrue(a.changed("n", "5.5.5.5").knows("5.5.5.5"));
        assertFalse(a.changed("n", "5.5.5.5").knows("6.6.6.6"));
        assertFalse(Account.of(a.changed("reset:any", null).fields()).knows("5.5.5.5"));
    }

    @Test
    public void onTheWayNothingWithAPlace() {
        for (String s : new String[] {"PacketPlayOutNamedSoundEffect", "PacketPlayOutEntitySound", "ClientboundSoundPacket", "PacketPlayOutWorldEvent", "ClientboundLevelEventPacket",
                "PacketPlayOutBlockChange", "PacketPlayOutMultiBlockChange", "ClientboundBlockUpdatePacket", "ClientboundSectionBlocksUpdatePacket", "PacketPlayOutTileEntityData",
                "ClientboundBlockEntityDataPacket", "PacketPlayOutLightUpdate", "ClientboundLightUpdatePacket", "PacketPlayOutWorldParticles", "ClientboundLevelParticlesPacket",
                "PacketPlayOutExplosion", "ClientboundExplodePacket", "PacketPlayOutEntityTeleport", "ClientboundTeleportEntityPacket", "ClientboundEntityPositionSyncPacket",
                "ClientboundMoveEntityPacket", "PacketPlayOutBlockAction", "ClientboundBlockEventPacket", "PacketPlayOutBlockBreakAnimation", "PacketPlayOutOpenSignEditor",
                "ClientboundTrackedWaypointPacket", "ClientboundPlayerLookAtPacket", "ClientboundDamageEventPacket", "PacketPlayOutNewNever"}) {
            assertFalse(s, Curtain.placeless(s));
        }
        for (String s : new String[] {"PacketPlayOutLogin", "ClientboundLoginPacket", "PacketPlayOutRespawn", "ClientboundSystemChatPacket", "PacketPlayOutKeepAlive", "ClientboundKeepAlivePacket",
                "PacketPlayOutAbilities", "PacketPlayOutHeldItemSlot", "PacketPlayOutUpdateHealth", "PacketPlayOutUpdateTime", "PacketPlayOutCommands", "PacketPlayOutTags",
                "ClientboundUpdateTagsPacket", "ClientboundPlayerInfoUpdatePacket", "PacketPlayOutSpawnPosition", "PacketPlayOutGameStateChange", "ClientboundSetTitleTextPacket",
                "PacketPlayOutServerDifficulty", "ClientboundInitializeBorderPacket", "PacketPlayOutRecipeUpdate", "ClientboundChunkBatchStartPacket"}) {
            assertTrue(s, Curtain.placeless(s));
        }
    }
}
