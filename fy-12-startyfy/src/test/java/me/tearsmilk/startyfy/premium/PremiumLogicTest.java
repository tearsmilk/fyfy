package me.tearsmilk.startyfy.premium;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PremiumLogicTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    /** The examples of the protocol documentation. */
    @Test
    public void serverId() {
        assertEquals("4ed1f46bbe04bc756bcb17c0c7ce3e4632f06a48", id("Notch"));
        assertEquals("-7c9d5b0044c130109a5d7b5fb5c317c02b4e28c1", id("jeb_"));
        assertEquals("88e16a1019277b15d58faf0541e11910eb756f6", id("simon"));
    }

    private static String id(String text) {
        return Doorman.serverId(text.getBytes(StandardCharsets.UTF_8), new byte[0]);
    }

    @Test
    public void oneNameOneLicence() throws IOException {
        File f = new File(dir.getRoot(), "licences.txt");
        Bonds b = new Bonds(f);
        UUID one = new UUID(1, 1);
        UUID two = new UUID(2, 2);
        assertTrue(b.add(new Bond("Steve", one, "Steve", 7)));
        assertFalse("the name is taken", b.add(new Bond("STEVE", two, "STEVE", 7)));
        assertFalse("the licence is taken", b.add(new Bond("Alex", one, "Alex", 7)));
        b.renamed(b.of("steve"), "Steven");
        b = new Bonds(f);
        assertEquals("Steve", b.of(one).name);
        assertEquals("Steven", b.of("STEVE").licenceName);
        assertNull(b.of(two));
        assertNotNull(b.remove("steve"));
        assertNull(new Bonds(f).of(one));
    }

    /** The bonds of the versions that kept the old UUID end; nobody else gets a name that has no password. */
    @Test
    public void theOldListEnds() throws IOException {
        File old = new File(dir.getRoot(), "licences.txt");
        Bonds before = new Bonds(old);
        before.add(new Bond("Pass", new UUID(1, 1), "Pass", 7));
        before.add(new Bond("Bare", new UUID(2, 2), "Bare", 7));
        before.add(new Bond("Moved", new UUID(3, 3), "NewName", 7));
        File file = new File(dir.getRoot(), "premium.txt");
        assertEquals("[1, 2]", java.util.Arrays.toString(new Bonds(file).replace(old, name -> !name.equals("Bare"))));
        assertFalse(old.exists());
        assertTrue(new File(dir.getRoot(), "licences-old.txt").isFile());
        Bonds now = new Bonds(file);
        assertNull(now.of("Pass"));
        assertEquals(new UUID(2, 2), now.of("bare").licence);
        assertEquals("Moved", now.of(new UUID(3, 3)).name);
        assertNull("once", now.replace(old, name -> true));
    }

    @Test
    public void rate() {
        Rate r = new Rate(60_000);
        for (int i = 0; i < 3; i++) {
            assertTrue(r.allow("a", 3));
        }
        assertFalse(r.allow("a", 3));
        assertTrue(r.allow("b", 3));
    }

    /** One machine with a large piece of IPv6 fills all places; the owner of a licence still gets his. */
    @Test
    public void aFloodPushesItselfOut() throws Exception {
        Doorman d = new Doorman(null, null, null);
        d.perMinute = 1000;
        int[] dropped = new int[1];
        boolean[] owner = new boolean[1];
        assertNull(d.enter("9.8.7.6", "owner", () -> owner[0] = true));
        for (int i = 0; i < 1000; i++) {
            assertNull(d.enter("2001:db8:5:" + Integer.toHexString(i) + ":0:0:0:1", "x" + i, () -> dropped[0]++));
        }
        assertEquals(200, d.open());
        assertEquals(801, dropped[0]);
        assertFalse("the owner keeps his place", owner[0]);
        assertNull("and another one gets one", d.enter("9.8.7.5", "second", () -> { }));
        d.leave("second");
        assertEquals(199, d.open());
        d.stop();
    }

    /** What is sent right behind a refused login must not reach the server while the text of the refusal is on its way. */
    @Test
    public void nothingAfterARefusal() throws Exception {
        Doorman d = new Doorman(null, null, null);
        LoginHandler h = new LoginHandler(d);
        java.util.List<Object> server = new java.util.ArrayList<>();
        io.netty.channel.embedded.EmbeddedChannel c = new io.netty.channel.embedded.EmbeddedChannel(h, new io.netty.channel.ChannelInboundHandlerAdapter() {
            @Override
            public void channelRead(io.netty.channel.ChannelHandlerContext ctx, Object m) {
                server.add(m);
            }
        });
        Class<?> step = Class.forName("me.tearsmilk.startyfy.premium.LoginHandler$Step");
        java.lang.reflect.Field f = LoginHandler.class.getDeclaredField("step");
        f.setAccessible(true);
        java.lang.reflect.Method close = LoginHandler.class.getDeclaredMethod("close", io.netty.channel.ChannelHandlerContext.class);
        close.setAccessible(true);
        close.invoke(h, c.pipeline().context(h));
        assertEquals("CLOSED", f.get(h).toString());
        assertTrue(step.isEnum());
        h.channelRead(c.pipeline().context(h), io.netty.buffer.Unpooled.wrappedBuffer(new byte[] {0, 1, 65}));
        assertTrue(server.isEmpty());
        d.stop();
    }
}
