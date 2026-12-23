package me.tearsmilk.startyfy.net;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;

/** The encryption of the game: AES/CFB8, the key is the start value too. Put in once, stays until the connection ends. */
public final class Cipher8 {

    private Cipher8() {}

    public static Cipher cipher(int mode, byte[] key) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/CFB8/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(key));
        return c;
    }

    /** Everything from now on, in both directions. On the event loop of the channel. */
    public static void install(Channel channel, byte[] key) throws GeneralSecurityException {
        Cipher in = cipher(Cipher.DECRYPT_MODE, key);
        Cipher out = cipher(Cipher.ENCRYPT_MODE, key);
        channel.pipeline().addBefore("splitter", "startyfy_decrypt", new Decrypt(in));
        channel.pipeline().addBefore("prepender", "startyfy_encrypt", new Encrypt(out));
    }

    private static ByteBuf run(Cipher cipher, ByteBuf from) {
        try {
            byte[] b = new byte[from.readableBytes()];
            from.readBytes(b);
            byte[] done = cipher.update(b);
            return done == null ? Unpooled.EMPTY_BUFFER : Unpooled.wrappedBuffer(done);
        } finally {
            from.release();
        }
    }

    private static final class Decrypt extends ChannelInboundHandlerAdapter {
        private final Cipher cipher;

        Decrypt(Cipher cipher) {
            this.cipher = cipher;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object message) {
            ctx.fireChannelRead(message instanceof ByteBuf ? run(cipher, (ByteBuf) message) : message);
        }
    }

    private static final class Encrypt extends ChannelOutboundHandlerAdapter {
        private final Cipher cipher;

        Encrypt(Cipher cipher) {
            this.cipher = cipher;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
            ctx.write(message instanceof ByteBuf ? run(cipher, (ByteBuf) message) : message, promise);
        }
    }
}
