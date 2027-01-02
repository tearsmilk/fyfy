package me.tearsmilk.startyfy.premium;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.AttributeKey;
import me.tearsmilk.startyfy.net.Channels;
import me.tearsmilk.startyfy.net.Cipher8;
import me.tearsmilk.startyfy.net.Wire;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.chat.ComponentSerializer;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.concurrent.TimeUnit;

/**
 * Sits in a new connection and reads its first packets as the client sent them, in the version of the client. When the
 * name has to prove a licence, it keeps the login packet back, does the official encryption handshake itself and hands the
 * packet to the server only after the session service has said yes. In every other case it goes away without a trace.
 * All methods run on the event loop of the connection. Anything unexpected closes the connection.
 */
final class LoginHandler extends ChannelInboundHandlerAdapter {

    /** Set on a connection that has proved the licence of this name (the name the server sees). */
    static final AttributeKey<String> PROVEN = AttributeKey.valueOf("startyfy_proven");

    private enum Step { HANDSHAKE, LOGIN, WAIT, KEY, DONE, CLOSED }

    private static final int V1_19 = 759;
    private static final int V1_19_1 = 760;
    private static final int V1_19_3 = 761;
    private static final int V1_20_2 = 764;
    private static final int V1_20_5 = 766;

    private final Doorman doorman;
    private Step step = Step.HANDSHAKE;
    private int protocol;
    private String ip = "";
    private ByteBuf held;
    private Check check;
    private byte[] token;
    /** 1.19 to 1.19.2: the key the client signs the token with */
    private byte[] clientKey;
    private boolean counted;
    private io.netty.util.concurrent.ScheduledFuture<?> timeout;

    LoginHandler(Doorman doorman) {
        this.doorman = doorman;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object message) {
        if (step == Step.CLOSED) { // refused, the text is on its way: nothing more of it reaches the server
            io.netty.util.ReferenceCountUtil.release(message);
            return;
        }
        if (step == Step.DONE || !(message instanceof ByteBuf)) {
            ctx.fireChannelRead(message);
            return;
        }
        ByteBuf packet = (ByteBuf) message;
        try {
            read(ctx, packet);
        } catch (Wire.Bad | IndexOutOfBoundsException | GeneralSecurityException e) {
            doorman.refused("a wrong packet (" + e.getMessage() + ")", ip);
            packet.release();
            close(ctx);
        }
    }

    /** Passes the packet on, keeps it, or releases it. */
    private void read(ChannelHandlerContext ctx, ByteBuf packet) throws GeneralSecurityException {
        ByteBuf in = packet.duplicate();
        switch (step) {
            case HANDSHAKE: {
                boolean login = false;
                if (Wire.varInt(in) == 0) {
                    protocol = Wire.varInt(in);
                    Wire.bytes(in, Wire.varInt(in), 32767 * 4);
                    Wire.bytes(in, 2, 2);
                    int next = Wire.varInt(in);
                    login = next == 2 || next == 3; // 3: sent here by another server
                }
                if (login) {
                    step = Step.LOGIN;
                    ctx.fireChannelRead(packet);
                } else {
                    leave(ctx);
                    ctx.fireChannelRead(packet);
                }
                break;
            }
            case LOGIN: {
                if (Wire.varInt(in) != 0) {
                    throw new Wire.Bad("no login start");
                }
                String name = Wire.text(in, 16);
                if (protocol == V1_19 || protocol == V1_19_1) {
                    if (in.isReadable() && in.readBoolean()) {
                        in.skipBytes(8);
                        clientKey = Wire.array(in, protocol, 512);
                    }
                }
                ip = Channels.ip(ctx.channel());
                held = packet;
                step = Step.WAIT;
                doorman.ask(name, ip, back(ctx, found -> {
                    if (found == null) {
                        pass(ctx, null);
                    } else {
                        challenge(ctx, found);
                    }
                }), text -> onLoop(ctx, () -> kick(ctx, text)));
                break;
            }
            case KEY: {
                if (Wire.varInt(in) != 1) {
                    throw new Wire.Bad("no key");
                }
                byte[] secret = Wire.array(in, protocol, 256);
                byte[] answer;
                long salt = 0;
                boolean signed = (protocol == V1_19 || protocol == V1_19_1) && !in.readBoolean();
                if (signed) {
                    salt = in.readLong();
                    answer = Wire.array(in, protocol, 512);
                } else {
                    answer = Wire.array(in, protocol, 256);
                }
                packet.release();
                step = Step.WAIT;
                long saltOf = salt;
                byte[] key = clientKey;
                byte[] sent = token;
                token = null; // answers once
                doorman.work(() -> {
                    byte[] plain = doorman.decrypt(secret);
                    boolean right = plain != null && plain.length == 16
                            && (signed ? signed(key, sent, saltOf, answer) : MessageDigest.isEqual(sent, doorman.decrypt(answer)));
                    onLoop(ctx, () -> encrypted(ctx, right ? plain : null));
                }, text -> onLoop(ctx, () -> close(ctx)));
                break;
            }
            default:
                throw new Wire.Bad("a packet while the server was checking");
        }
    }

    private static boolean signed(byte[] key, byte[] token, long salt, byte[] signature) {
        if (key == null) {
            return false;
        }
        try {
            PublicKey k = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(key));
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initVerify(k);
            s.update(token);
            s.update(ByteBuffer.allocate(8).putLong(salt).array());
            return s.verify(signature);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private void challenge(ChannelHandlerContext ctx, Check found) {
        check = found;
        String busy = doorman.enter(ip, this, () -> onLoopAny(ctx, () -> {
            doorman.failed(found, ip, true);
            kick(ctx, doorman.text("premium.busy"));
        }));
        if (busy != null) {
            kick(ctx, busy);
            return;
        }
        counted = true;
        token = doorman.token();
        ByteBuf out = Unpooled.buffer();
        Wire.varInt(out, 1);
        Wire.text(out, "");
        Wire.array(out, protocol, doorman.publicKey());
        Wire.array(out, protocol, token);
        if (protocol >= V1_20_5) {
            out.writeBoolean(true);
        }
        step = Step.KEY;
        timeout = ctx.executor().schedule(() -> {
            if (step != Step.DONE && step != Step.CLOSED) {
                doorman.failed(check, ip, true);
                kick(ctx, doorman.text(check.kind == Check.Kind.LINK ? "premium.link-timeout" : "premium.timeout"));
            }
        }, doorman.timeoutSeconds(), TimeUnit.SECONDS);
        ctx.writeAndFlush(Wire.frame(out));
    }

    /** The client encrypts from now on, so do we, whatever comes. */
    private void encrypted(ChannelHandlerContext ctx, byte[] secret) {
        if (secret == null) {
            doorman.refused("a wrong encryption answer", ip);
            doorman.failed(check, ip, false);
            close(ctx);
            return;
        }
        try {
            Cipher8.install(ctx.channel(), secret);
        } catch (GeneralSecurityException | RuntimeException e) {
            doorman.trouble(e);
            close(ctx);
            return;
        }
        if (timeout != null) {
            timeout.cancel(false); // his part is done, now the services and maybe the move of his things take their time
        }
        timeout = ctx.executor().schedule(() -> kick(ctx, doorman.text("identity.moving", "name", check.name)), 20, TimeUnit.SECONDS);
        doorman.work(() -> {
            Verdict v = doorman.judge(check, secret, ip);
            onLoop(ctx, () -> {
                if (v.kick != null) {
                    kick(ctx, v.kick);
                } else {
                    pass(ctx, v);
                }
            });
        }, text -> onLoop(ctx, () -> kick(ctx, text)));
    }

    /** Hands the login to the server. @param v null when nothing had to be proved */
    private void pass(ChannelHandlerContext ctx, Verdict v) {
        ByteBuf login = held;
        held = null;
        if (v != null) {
            try {
                Channels.identity(ctx.channel(), v.id, v.skin);
            } catch (ReflectiveOperationException | RuntimeException e) { // never under the UUID of an offline server
                login.release();
                doorman.unset(v.name, v.id, e);
                kick(ctx, doorman.text("premium.error"));
                return;
            }
            if (!v.name.equals(check.name)) {
                login.release();
                login = login(v.name);
            }
            if (v.proven) {
                ctx.channel().attr(PROVEN).set(v.name);
            }
            doorman.arrives(v.name, ip, v.proven);
        }
        leave(ctx);
        ctx.fireChannelRead(login);
    }

    /** A login packet under another name. Without a key for signed chat: an offline server does not use it. */
    private ByteBuf login(String name) {
        ByteBuf b = Unpooled.buffer();
        Wire.varInt(b, 0);
        Wire.text(b, name);
        if (protocol == V1_19) {
            b.writeBoolean(false);
        } else if (protocol == V1_19_1) {
            b.writeBoolean(false);
            b.writeBoolean(false);
        } else if (protocol >= V1_19_3 && protocol < V1_20_2) {
            b.writeBoolean(false);
        } else if (protocol >= V1_20_2) {
            b.writeLong(0);
            b.writeLong(0);
        }
        return b;
    }

    private void kick(ChannelHandlerContext ctx, String text) {
        if (step == Step.DONE || step == Step.CLOSED || !ctx.channel().isActive()) {
            return;
        }
        step = Step.CLOSED;
        ByteBuf out = Unpooled.buffer();
        Wire.varInt(out, 0);
        Wire.text(out, ComponentSerializer.toString(new TextComponent(TextComponent.fromLegacyText(text))));
        // from "prepender" on, so that the packet is encrypted when that has begun, but is not packed again
        ctx.pipeline().context("prepender").writeAndFlush(Wire.frame(out)).addListener(ChannelFutureListener.CLOSE);
        clean();
    }

    private void close(ChannelHandlerContext ctx) {
        step = Step.CLOSED;
        clean();
        ctx.close();
    }

    private void leave(ChannelHandlerContext ctx) {
        step = Step.DONE;
        clean();
        if (ctx.pipeline().context(this) != null) {
            ctx.pipeline().remove(this);
        }
    }

    private void clean() {
        if (timeout != null) {
            timeout.cancel(false);
            timeout = null;
        }
        if (counted) {
            counted = false;
            doorman.leave(this);
        }
        if (held != null) {
            held.release();
            held = null;
        }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        if (step == Step.KEY) { // a client without a licence says so to its player and hangs up
            doorman.failed(check, ip, true);
        }
        step = Step.CLOSED;
        clean();
        ctx.fireChannelInactive();
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable e) {
        if (step == Step.DONE) {
            ctx.fireExceptionCaught(e);
        } else {
            doorman.refused(String.valueOf(e), ip);
            close(ctx);
        }
    }

    /** Back on the event loop, and only while the connection still waits for this answer. */
    private void onLoop(ChannelHandlerContext ctx, Runnable task) {
        Channel ch = ctx.channel();
        ch.eventLoop().execute(() -> {
            if (step == Step.WAIT && ch.isActive()) {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    doorman.trouble(e);
                    close(ctx);
                }
            }
        });
    }

    private static void onLoopAny(ChannelHandlerContext ctx, Runnable task) {
        ctx.channel().eventLoop().execute(task);
    }

    private <T> java.util.function.Consumer<T> back(ChannelHandlerContext ctx, java.util.function.Consumer<T> code) {
        return value -> onLoop(ctx, () -> code.accept(value));
    }
}
