package me.tearsmilk.startyfy.auth;

import me.tearsmilk.startyfy.net.Channels;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** One registered name. Never changed, only replaced. */
public final class Account {

    private static final int NETS = 5;

    /** Exactly as it was registered; nobody else may come with other capital letters. */
    public final String name;
    /** See {@link Hash}; "reset:IP" or "reset:any" while an admin lets the owner choose a new password; "" for one that came in by licence only. */
    public final String hash;
    public final String regIp;
    public final long regTime;
    public final String lastIp;
    public final long lastTime;
    /** The networks of the last logins, the newest first. */
    private final List<String> nets;

    public Account(String name, String hash, String regIp, long regTime, String lastIp, long lastTime) {
        this(name, hash, regIp, regTime, lastIp, lastTime, Collections.singletonList(Channels.net(lastIp)));
    }

    private Account(String name, String hash, String regIp, long regTime, String lastIp, long lastTime, List<String> nets) {
        this.nets = nets;
        this.name = name;
        this.hash = hash;
        this.regIp = regIp;
        this.regTime = regTime;
        this.lastIp = lastIp;
        this.lastTime = lastTime;
    }

    String[] fields() {
        return new String[] {name, hash, regIp, String.valueOf(regTime), lastIp, String.valueOf(lastTime), String.join(",", nets)};
    }

    static Account of(String[] f) {
        return new Account(f[0], f[1], f[2], Long.parseLong(f[3]), f[4], Long.parseLong(f[5]),
                f.length > 6 ? Arrays.asList(f[6].split(",")) : Collections.singletonList(Channels.net(f[4])));
    }

    Account hash(String next) {
        return new Account(name, next, regIp, regTime, lastIp, lastTime, nets);
    }

    /** The password is no longer the one others may have known, so what was known about networks goes. @param ip where the change came from, null = an admin */
    Account changed(String next, String ip) {
        return new Account(name, next, regIp, regTime, lastIp, lastTime, ip == null ? Collections.emptyList() : Collections.singletonList(Channels.net(ip)));
    }

    Account seen(String ip, long time) {
        List<String> next = new ArrayList<>(nets);
        next.remove(Channels.net(ip));
        next.add(0, Channels.net(ip));
        return new Account(name, hash, regIp, regTime, ip, time, next.subList(0, Math.min(NETS, next.size())));
    }

    /** Whether he has logged in from there lately. */
    boolean knows(String ip) {
        return nets.contains(Channels.net(ip));
    }

    public boolean hasPassword() {
        return !hash.isEmpty() && !isReset();
    }

    public boolean isReset() {
        return hash.startsWith("reset:");
    }

    /** Whether somebody from this address may choose the new password. */
    boolean resetFor(String ip) {
        return hash.equals("reset:any") || hash.equals("reset:" + ip);
    }
}
