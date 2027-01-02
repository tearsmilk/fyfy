package me.tearsmilk.startyfy.net;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Puts a handler of ours into every new connection, behind the one that cuts the stream into packets ("splitter"). */
public final class Tap {

    private final String name;
    private final String before;

    private final Supplier<ChannelHandler> handler;
    private final List<Channel> ports = new ArrayList<>();

    /** @param name of the handler in the connection. @param before the handler of the server it is put before, null = right behind "splitter" */
    public Tap(String name, String before, Supplier<ChannelHandler> handler) {
        this.name = name;
        this.before = before;
        this.handler = handler;
    }

    /** @return false when the server does not listen yet: try again a tick later */
    public boolean open() throws ReflectiveOperationException {
        List<Channel> found = Channels.listening();
        for (Channel port : found) {
            if (port.pipeline().get(name + "_tap") != null) { // left by an earlier copy of the plugin
                port.pipeline().remove(name + "_tap");
            }
            port.pipeline().addFirst(name + "_tap", new Acceptor());
            ports.add(port);
        }
        return !found.isEmpty();
    }

    public void close() {
        for (Channel port : ports) {
            port.eventLoop().execute(() -> {
                if (port.pipeline().get(name + "_tap") != null) {
                    port.pipeline().remove(name + "_tap");
                }
            });
        }
        ports.clear();
    }

    @ChannelHandler.Sharable
    private final class Acceptor extends ChannelInboundHandlerAdapter {

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object message) {
            if (message instanceof Channel) {
                ((Channel) message).pipeline().addFirst(name + "_tap", new Starter());
            }
            ctx.fireChannelRead(message);
        }
    }

    /** Waits until the server has built the pipeline: that is done before the channel becomes active. */
    private final class Starter extends ChannelInboundHandlerAdapter {

        @Override
        public void channelActive(ChannelHandlerContext ctx) {
            ChannelPipeline p = ctx.pipeline();
            if (before != null) {
                if (p.get(before) != null && p.get(name) == null) {
                    p.addBefore(before, name, handler.get());
                }
            } else if (p.get("splitter") != null) {
                p.addAfter("splitter", name, handler.get());
            }
            ctx.fireChannelActive();
            p.remove(this);
        }
    }
}
