package me.tearsmilk.startyfy.net;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.Test;

import javax.crypto.Cipher;
import java.io.IOException;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

public class NetTest {

    @Test
    public void numbers() {
        for (int n : new int[] {0, 1, 127, 128, 255, 25565, 2097151, Integer.MAX_VALUE, -1, Integer.MIN_VALUE}) {
            ByteBuf b = Unpooled.buffer();
            Wire.varInt(b, n);
            assertEquals(n, Wire.varInt(b));
            assertEquals(0, b.readableBytes());
        }
    }

    /** Whatever comes in, only Bad may come out, and nothing big is allocated. */
    @Test
    public void rubbish() {
        Random r = new Random(1);
        for (int i = 0; i < 20000; i++) {
            byte[] b = new byte[r.nextInt(40)];
            r.nextBytes(b);
            try {
                Wire.text(Unpooled.wrappedBuffer(b), 16);
            } catch (Wire.Bad expected) {
                // fine
            }
            try {
                Wire.array(Unpooled.wrappedBuffer(b), r.nextBoolean() ? 5 : 767, 256);
            } catch (Wire.Bad expected) {
                // fine
            }
        }
        ByteBuf huge = Unpooled.buffer();
        Wire.varInt(huge, Integer.MAX_VALUE);
        try {
            Wire.array(huge, 767, Integer.MAX_VALUE);
            fail();
        } catch (Wire.Bad expected) {
            // fine
        }
    }

    @Test
    public void cipherIsAStream() throws Exception {
        byte[] key = "0123456789abcdef".getBytes();
        byte[] text = new byte[1000];
        new Random(2).nextBytes(text);
        Cipher in = Cipher8.cipher(Cipher.ENCRYPT_MODE, key);
        ByteBuf wire = Unpooled.buffer();
        for (int i = 0; i < text.length; i += 7) {
            wire.writeBytes(in.update(text, i, Math.min(7, text.length - i)));
        }
        byte[] sent = new byte[wire.readableBytes()];
        wire.readBytes(sent);
        assertArrayEquals(text, Cipher8.cipher(Cipher.DECRYPT_MODE, key).update(sent));
    }

    @Test
    public void answersOfTheService() throws IOException {
        Profiles.Profile p = Profiles.profile("{\"id\":\"853c80ef3c3749fdaa49938b674adae6\",\"name\":\"jeb_\",\"properties\":[{\"name\":\"textures\",\"value\":\"v\",\"signature\":\"s\"}]}");
        assertEquals("853c80ef-3c37-49fd-aa49-938b674adae6", p.id.toString());
        assertEquals("v", p.skin.value);
        assertNull(Profiles.profile("{\"id\":\"853c80ef3c3749fdaa49938b674adae6\",\"name\":\"jeb_\"}").skin);
        for (String bad : new String[] {"", "[]", "null", "<html>", "{}", "{\"id\":\"../..\",\"name\":\"x\"}", "{\"name\":\"x\"}"}) {
            try {
                Profiles.profile(bad);
                fail(bad);
            } catch (Profiles.Down expected) {
                // never "yes"
            }
        }
    }
}
