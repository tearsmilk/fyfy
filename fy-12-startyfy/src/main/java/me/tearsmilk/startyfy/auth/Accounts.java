package me.tearsmilk.startyfy.auth;

import me.tearsmilk.startyfy.net.Channels;
import me.tearsmilk.startyfy.util.LineStore;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** All registered names: in memory and in data/accounts.txt. Changes are on the disk before they count. Not on a game thread. */
public final class Accounts {

    private final LineStore store;
    private final Map<String, Account> all = new ConcurrentHashMap<>();

    public Accounts(File file) throws IOException {
        store = new LineStore(file);
        for (Map.Entry<String, String[]> e : store.load().entrySet()) {
            try {
                all.put(e.getKey(), Account.of(e.getValue()));
            } catch (RuntimeException x) { // rather no start than a name that anybody can register
                throw new IOException(file.getName() + ": the record of \"" + e.getKey() + "\" is damaged", x);
            }
        }
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** By name in any case. */
    public Account get(String name) {
        return all.get(key(name));
    }

    public Collection<Account> all() {
        return all.values();
    }

    /** @return false when the name is taken */
    public synchronized boolean create(Account a) throws IOException {
        if (all.containsKey(key(a.name))) {
            return false;
        }
        store.put(key(a.name), a.fields());
        all.put(key(a.name), a);
        return true;
    }

    /** @param was the record the change was made from. @return false when it has changed in between: nothing is written */
    public synchronized boolean replace(Account was, Account next) throws IOException {
        if (all.get(key(was.name)) != was) {
            return false;
        }
        store.put(key(next.name), next.fields());
        all.put(key(next.name), next);
        return true;
    }

    public synchronized boolean remove(Account was) throws IOException {
        if (all.get(key(was.name)) != was) {
            return false;
        }
        store.remove(key(was.name));
        all.remove(key(was.name));
        return true;
    }

    /** Names registered from this address, or also those last seen there. */
    public List<Account> from(String ip, boolean onlyRegistered) {
        List<Account> out = new ArrayList<>();
        String net = Channels.net(ip);
        for (Account a : all.values()) {
            if (Channels.net(a.regIp).equals(net) || !onlyRegistered && Channels.net(a.lastIp).equals(net)) {
                out.add(a);
            }
        }
        return out;
    }
}
