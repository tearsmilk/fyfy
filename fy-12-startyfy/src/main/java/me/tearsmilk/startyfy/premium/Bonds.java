package me.tearsmilk.startyfy.premium;

import me.tearsmilk.startyfy.util.LineStore;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** All bonds: in memory and in data/licences.txt. A change is on the disk before it counts. One name has one licence and the other way round. */
public final class Bonds {

    private final LineStore store;
    private final Map<String, Bond> byName = new ConcurrentHashMap<>();
    private final Map<UUID, Bond> byLicence = new ConcurrentHashMap<>();

    public Bonds(File file) throws IOException {
        store = new LineStore(file);
        for (Map.Entry<String, String[]> e : store.load().entrySet()) {
            try {
                String[] f = e.getValue();
                Bond b = new Bond(f[0], UUID.fromString(f[1]), f[2], Long.parseLong(f[3]));
                byName.put(e.getKey(), b);
                byLicence.put(b.licence, b);
            } catch (RuntimeException x) { // rather no start than a bound name that is open to everybody
                throw new IOException(file.getName() + ": the record of \"" + e.getKey() + "\" is damaged", x);
            }
        }
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public Bond of(String name) {
        return byName.get(key(name));
    }

    public Bond of(UUID licence) {
        return byLicence.get(licence);
    }

    public Collection<Bond> all() {
        return byName.values();
    }

    /** @return false when the name or the licence is bound already; the bond that is there stays */
    public synchronized boolean add(Bond b) throws IOException {
        if (byName.containsKey(key(b.name)) || byLicence.containsKey(b.licence)) {
            return false;
        }
        store.put(key(b.name), b.name, b.licence.toString(), b.licenceName, String.valueOf(b.since));
        byName.put(key(b.name), b);
        byLicence.put(b.licence, b);
        return true;
    }

    /** The licence has a new name now. */
    public synchronized void renamed(Bond b, String licenceName) throws IOException {
        if (byName.get(key(b.name)) == b && !b.licenceName.equals(licenceName)) {
            Bond next = new Bond(b.name, b.licence, licenceName, b.since);
            store.put(key(b.name), b.name, b.licence.toString(), licenceName, String.valueOf(b.since));
            byName.put(key(b.name), next);
            byLicence.put(b.licence, next);
        }
    }

    public synchronized Bond remove(String name) throws IOException {
        Bond b = byName.get(key(name));
        if (b != null) {
            store.remove(key(name));
            byName.remove(key(name));
            byLicence.remove(b.licence);
        }
        return b;
    }
}
