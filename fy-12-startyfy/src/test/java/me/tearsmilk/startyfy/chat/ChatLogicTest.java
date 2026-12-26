package me.tearsmilk.startyfy.chat;

import org.junit.Test;

import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class ChatLogicTest {

    private final AtomicLong now = new AtomicLong(1_000_000);
    private final UUID id = new UUID(1, 2);

    private Filter filter() {
        Filter f = new Filter(now::get);
        f.capsPercent = 60;
        f.capsFrom = 8;
        f.ads = true;
        f.stretch = true;
        f.repeatMillis = 30_000;
        f.allowed = Arrays.asList("youtube.com");
        f.words = Arrays.asList(Filter.word("bad"), Filter.word("*evil*"));
        return f;
    }

    private String why(Filter f, String text) {
        now.addAndGet(60_000);
        return f.check(id, text, false).why;
    }

    private String shown(Filter f, String text) {
        now.addAndGet(60_000);
        Filter.Result r = f.check(id, text, false);
        assertNull(text, r.why);
        return r.text;
    }

    @Test
    public void addresses() {
        Filter f = filter();
        for (String ad : new String[] {"play.some-server.ru", "join 12.34.56.78:25565", "12,34,56,78", "go to https://a.com/x now", "play . some . com",
                "mc(dot)some(dot)net", "сервер.рф", "x.youtube.com.evil.org", "notyoutube.com"}) {
            assertEquals(ad, "chat.ad", why(f, ad));
        }
        for (String ok : new String[] {"version 1.21.11 is out", "привет.как дела", "well...ok", "3.14", "400.300.1.2", "www.youtube.com/watch?v=1", "e.g. this", "да.нет"}) {
            assertNull(ok, why(f, ok));
        }
        now.addAndGet(60_000);
        assertNull(f.check(id, "a.com", true).why);
    }

    @Test
    public void words() {
        Filter f = filter();
        assertEquals("so ***!", shown(f, "so bad!"));
        assertEquals("so *****!", shown(f, "so B.a_d!"));
        assertEquals("so ******", shown(f, "so baaadd"));
        assertEquals("badge", shown(f, "badge"));
        assertEquals("med****ish", shown(f, "medevilish"));
    }

    @Test
    public void capsAndStretch() {
        Filter f = filter();
        assertEquals("hello everybody", shown(f, "HELLO EVERYBODY"));
        assertEquals("LOL ok", shown(f, "LOL ok"));
        assertEquals("nooo", shown(f, "nooooooooo"));
        assertEquals("1000000", shown(f, "1000000"));
    }

    @Test
    public void spam() {
        Filter f = filter();
        f.pauseMillis = 1000;
        f.perHalfMinute = 3;
        assertNull(f.check(id, "one", false).why);
        assertEquals("chat.too-fast", f.check(id, "two", false).why);
        now.addAndGet(1500);
        assertEquals("chat.repeat", f.check(id, "O n e!!", false).why);
        assertNull(f.check(id, "two", false).why);
        now.addAndGet(1500);
        assertNull(f.check(id, "three", false).why);
        now.addAndGet(1500);
        assertEquals("chat.too-many", f.check(id, "four", false).why);
        now.addAndGet(31_000);
        assertNull(f.check(id, "four", false).why);
        assertNull("smileys are not all the same", why(f, ":)"));
    }

    @Test(timeout = 5000)
    public void longLinesDoNotStopTheServer() {
        Filter f = filter();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            b.append(i % 2 == 0 ? "a." : "b-");
        }
        why(f, b.toString());
        why(f, b.toString().replace('.', ' '));
    }

    @Test
    public void colours() {
        assertEquals("&cx&lb&#112233y", Painter.typed("&cx&lb&#112233y", false, false, false));
        assertEquals("\u00a7cx&lb", Painter.typed("&cx&lb", true, false, false));
        assertEquals("\u00a7x\u00a71\u00a71\u00a72\u00a72\u00a73\u00a73y&k", Painter.typed("&#112233y&k", true, true, true));
        assertEquals("cx", Painter.typed("\u00a7cx", false, false, false));
        assertEquals("\u00a7a\u00a7l", Painter.tail("\u00a7cfoo\u00a7l\u00a7abar\u00a7lx"));
        assertEquals("\u00a7x\u00a71\u00a71\u00a72\u00a72\u00a73\u00a73", Painter.tail("\u00a7lq\u00a7x\u00a71\u00a71\u00a72\u00a72\u00a73\u00a73z"));
        assertEquals("xy", Painter.plain("\u00a7x\u00a71\u00a71\u00a72\u00a72\u00a73\u00a73x\u00a7ly"));
    }
}
