package me.tearsmilk.startyfy.worlds;

import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListMap;

/** Which nether and which end belong to which world. Names only, so it can be tested without a server. */
final class Links {

    enum Side { NORMAL, NETHER, END }

    /** Instead of a name: there is no way there. */
    static final String NONE = "none";

    static final class Link {
        final String nether;
        final String end;

        Link(String nether, String end) {
            this.nether = nether;
            this.end = end;
        }

        String of(Side s) {
            return s == Side.NETHER ? nether : end;
        }
    }

    /** What the server knows of its worlds at this moment. */
    interface Worlds {
        /** null = there is no such world. */
        Side side(String name);

        /** A world of the server itself, not one of ours. */
        boolean server(String name);

        Iterable<String> names();
    }

    private final Map<String, Link> links = new ConcurrentSkipListMap<>();

    Map<String, Link> all() {
        return links;
    }

    /** @param to a name, NONE, or null = by the name again */
    void set(String from, Side side, String to) {
        links.compute(from, (k, old) -> {
            Link l = new Link(side == Side.NETHER ? to : old == null ? null : old.nether, side == Side.END ? to : old == null ? null : old.end);
            return l.nether == null && l.end == null ? null : l;
        });
    }

    /** The nether or the end of a normal world: what the owner says, else NAME_nether and NAME_the_end if they exist. */
    String pair(Worlds w, String from, Side side) {
        Link l = links.get(from);
        String set = l == null ? null : l.of(side);
        if (set != null) {
            return set;
        }
        String own = from + (side == Side.NETHER ? "_nether" : "_the_end");
        return w.side(own) == side ? own : null;
    }

    /** The normal world this nether or end belongs to. One that is linked by hand counts first, then the one with the fitting name. */
    String owner(Worlds w, String of, Side side) {
        for (Map.Entry<String, Link> e : links.entrySet()) {
            if (of.equals(e.getValue().of(side)) && w.side(e.getKey()) == Side.NORMAL) {
                return e.getKey();
            }
        }
        TreeSet<String> names = new TreeSet<>();
        w.names().forEach(names::add);
        for (String name : names) {
            if (w.side(name) == Side.NORMAL && of.equals(pair(w, name, side))) {
                return name;
            }
        }
        return null;
    }

    /**
     * Where a portal leads.
     * @param end an end portal, else a nether portal
     * @return a name, NONE = nowhere, null = the server decides
     */
    String target(Worlds w, String from, boolean end) {
        Side here = w.side(from);
        if (here == null || here == Side.END && !end) {
            return null;
        }
        Side through = end ? Side.END : Side.NETHER;
        String to;
        if (here == Side.NORMAL) {
            to = pair(w, from, through);
        } else if (here == through) {
            to = owner(w, from, here);
        } else { // an end portal in the nether: the end of the world it belongs to
            String home = owner(w, from, here);
            to = home == null ? null : pair(w, home, Side.END);
        }
        // between its own worlds the server knows the way itself, unless the owner has changed something
        return to != null && !to.equals(NONE) && w.server(from) && w.server(to) && usual(w, from, to) ? null : to;
    }

    /** The same way the server would take: its first world and the two that belong to it. */
    private static boolean usual(Worlds w, String from, String to) {
        String main = w.side(from) == Side.NORMAL ? from : to;
        String other = main.equals(from) ? to : from;
        return other.equals(main + "_nether") || other.equals(main + "_the_end");
    }

    /** A coordinate on the way between a normal world and its nether. */
    static double scale(double at, Side to, double scale, double centre, double size) {
        double there = to == Side.NETHER ? at / scale : at * scale;
        double most = Math.max(0, Math.min(29_999_900, size / 2 - 16));
        return Math.max(centre - most, Math.min(centre + most, there));
    }
}
