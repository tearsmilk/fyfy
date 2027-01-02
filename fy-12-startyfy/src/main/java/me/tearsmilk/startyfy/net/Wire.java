package me.tearsmilk.startyfy.net;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.nio.charset.StandardCharsets;

/** The few pieces of the game's format that a login needs. Everything is checked: the other side may send anything. */
public final class Wire {

    /** The other side does not speak the protocol. */
    public static final class Bad extends RuntimeException {
        public Bad(String what) {
            super(what, null, false, false);
        }
    }

    private Wire() {}

    public static int varInt(ByteBuf in) {
        int out = 0;
        for (int i = 0; i < 5; i++) {
            if (!in.isReadable()) {
                throw new Bad("number");
            }
            byte b = in.readByte();
            out |= (b & 0x7F) << i * 7;
            if (b >= 0) {
                return out;
            }
        }
        throw new Bad("number");
    }

    public static void varInt(ByteBuf out, int value) {
        while ((value & ~0x7F) != 0) {
            out.writeByte(value & 0x7F | 0x80);
            value >>>= 7;
        }
        out.writeByte(value);
    }

    public static byte[] bytes(ByteBuf in, int length, int max) {
        if (length < 0 || length > max || length > in.readableBytes()) {
            throw new Bad("length");
        }
        byte[] out = new byte[length];
        in.readBytes(out);
        return out;
    }

    public static String text(ByteBuf in, int maxChars) {
        String s = new String(bytes(in, varInt(in), maxChars * 4), StandardCharsets.UTF_8);
        if (s.length() > maxChars) {
            throw new Bad("text");
        }
        return s;
    }

    public static void text(ByteBuf out, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        varInt(out, b.length);
        out.writeBytes(b);
    }

    /** Protocols before 1.8 write the length of a byte array as two bytes. */
    public static byte[] array(ByteBuf in, int protocol, int max) {
        if (protocol < 47) {
            if (in.readableBytes() < 2) {
                throw new Bad("length");
            }
            return bytes(in, in.readUnsignedShort(), max);
        }
        return bytes(in, varInt(in), max);
    }

    public static void array(ByteBuf out, int protocol, byte[] b) {
        if (protocol < 47) {
            out.writeShort(b.length);
        } else {
            varInt(out, b.length);
        }
        out.writeBytes(b);
    }

    /** With the length in front, as it goes to the wire. */
    public static ByteBuf frame(ByteBuf body) {
        ByteBuf out = Unpooled.buffer(body.readableBytes() + 5);
        varInt(out, body.readableBytes());
        out.writeBytes(body);
        body.release();
        return out;
    }
}
