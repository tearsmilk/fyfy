package me.tearsmilk.yumi.core;

import me.tearsmilk.yumi.api.YumiApi;

import java.io.IOException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.UnaryOperator;

/** Who is in which group and who may what. Every method from any thread. No Bukkit. */
public final class Service implements YumiApi.Source {

    /** Told after something has changed, on the thread that changed it and without a lock. */
    public interface Listener {
        void changed(UUID player, Rights before, Rights after);

        /** A change of "*" or of the permissions of this plugin. */
        void guarded(UUID player, String name, String by, String what);

        void failed(IOException error);
    }

    /** Null for a change that was made, otherwise why not. */
    public enum No { NO_GROUP, NOTHING, FAILED, FORBIDDEN }

    /** What a change ended with. */
    public static final class Result {
        public final No no;
        /** The permission he may not hand on. */
        public final String node;
        public final Person after;

        Result(No no, String node, Person after) {
            this.no = no;
            this.node = node;
            this.after = after;
        }

        public boolean ok() {
            return no == null;
        }
    }

    private final Book book;
    private final LongSupplier clock;
    private final Listener listener;
    private final Function<String, Map<String, Boolean>> children;
    /** Colours of a text of groups.yml. */
    private final UnaryOperator<String> look;
    private final Set<UUID> here = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Rights> known = new ConcurrentHashMap<>();
    private volatile Groups groups = new Groups(Collections.emptyList());
    private volatile Map<String, String[]> looks = Collections.emptyMap();
    /** Whether a time is added to what is left. */
    private volatile boolean add = true;

    public Service(Book book, LongSupplier clock, Function<String, Map<String, Boolean>> children, UnaryOperator<String> look, Listener listener) {
        this.book = book;
        this.clock = clock;
        this.children = children;
        this.look = look;
        this.listener = listener;
    }

    public void groups(Groups next, boolean add) {
        Map<String, String[]> texts = new HashMap<>();
        for (Group g : next.all()) {
            String[] t = {look.apply(g.display), look.apply(g.prefix.replace("{display}", g.display)), look.apply(g.suffix.replace("{display}", g.display))};
            texts.put(g.id, t);
        }
        synchronized (book) {
            this.add = add;
            groups = next;
            looks = texts;
            known.clear();
        }
    }

    public Groups groups() {
        return groups;
    }

    /** Somebody who is here is asked for very often. */
    public void here(UUID id, boolean is) {
        synchronized (book) {
            if (is) {
                here.add(id);
            } else {
                here.remove(id);
            }
            known.remove(id);
        }
    }

    public Rights rights(UUID id) {
        Rights r = known.get(id);
        if (r != null && (r.until == Long.MAX_VALUE || r.until > clock.getAsLong())) {
            return r;
        }
        synchronized (book) {
            r = rights(book.get(id));
            if (here.contains(id)) {
                known.put(id, r);
            }
            return r;
        }
    }

    private Rights rights(Person p) {
        return Rights.of(p, groups, clock.getAsLong(), children);
    }

    /** What he has now. */
    public Person person(UUID id) {
        return book.get(id).at(clock.getAsLong());
    }

    public UUID find(String name) {
        return book.find(name);
    }

    /** How many have each group now. */
    public Map<String, Integer> members() {
        Map<String, Integer> out = new HashMap<>();
        long now = clock.getAsLong();
        book.all().values().forEach(p -> p.at(now).groups.keySet().forEach(g -> out.merge(g, 1, Integer::sum)));
        return out;
    }

    // ---------------------------------------------------------------- changes

    /** @param who null = another plugin */
    private Result change(Guard.Actor who, UUID id, String name, UnaryOperator<Person> how, String by, String what) {
        Rights before;
        Rights after;
        Person next;
        String guarded;
        synchronized (book) {
            Person now = book.get(id).at(clock.getAsLong());
            next = how.apply(now.named(name));
            if (next.groups.equals(now.groups) && next.nodes.equals(now.nodes)) {
                return new Result(No.NOTHING, null, now);
            }
            before = rights(now);
            after = rights(next);
            if (who != null) {
                String node = Guard.refused(who, before, after);
                if (node != null) {
                    return new Result(No.FORBIDDEN, node, now);
                }
            }
            try {
                book.put(id, next, by, what);
            } catch (IOException e) {
                listener.failed(e);
                return new Result(No.FAILED, null, now);
            }
            known.remove(id);
            guarded = Guard.changed(before, after);
        }
        if (guarded != null) {
            listener.guarded(id, next.name, by, what);
        }
        listener.changed(id, before, after);
        return new Result(null, null, next);
    }

    public Result give(Guard.Actor who, UUID id, String name, String group, Span time, String by) {
        String g = group.toLowerCase(Locale.ROOT);
        if (groups.get(g) == null || g.equals(Group.DEFAULT)) {
            return new Result(No.NO_GROUP, null, null);
        }
        return change(who, id, name, p -> p.with(g, end(p.groups.get(g), time)), by, "give " + g + " " + words(time));
    }

    private static String words(Span time) {
        return time.forever() ? "forever" : (time.months > 0 ? time.months + " months " : "") + (time.seconds > 0 ? time.seconds + " s" : "");
    }

    /** @param had null = he does not have it */
    private long end(Long had, Span time) {
        if (time.forever() || had != null && had == 0) {
            return 0; // what is for ever does not become shorter by a present
        }
        return time.end(add && had != null ? had : clock.getAsLong(), ZoneId.systemDefault());
    }

    public Result take(Guard.Actor who, UUID id, String group, String by) {
        String g = group.toLowerCase(Locale.ROOT);
        return change(who, id, null, p -> p.without(g), by, "take " + g);
    }

    public Result set(Guard.Actor who, UUID id, String name, String group, Span time, String by) {
        String g = group.toLowerCase(Locale.ROOT);
        if (groups.get(g) == null) {
            return new Result(No.NO_GROUP, null, null);
        }
        return change(who, id, name, p -> p.only(g, end(null, time)), by, "set " + g + " " + words(time));
    }

    /** @param time for ever or from now on */
    public Result node(Guard.Actor who, UUID id, String name, String node, boolean value, Span time, String by) {
        String n = node.toLowerCase(Locale.ROOT);
        return change(who, id, name, p -> p.with(n, value, time.end(clock.getAsLong(), ZoneId.systemDefault())), by, "permission " + n + " " + value + " " + words(time));
    }

    public Result unset(Guard.Actor who, UUID id, String node, String by) {
        String n = node.toLowerCase(Locale.ROOT);
        return change(who, id, null, p -> p.withoutNode(n), by, "permission " + n + " unset");
    }

    /** He came under another name than the one we know. */
    public void named(UUID id, String name) {
        synchronized (book) {
            Person p = book.get(id);
            if (!p.empty() && !p.name.equals(name)) {
                try {
                    book.put(id, p.named(name), "-", "new name");
                } catch (IOException e) {
                    listener.failed(e);
                }
            }
        }
    }

    public boolean move(UUID from, UUID to) throws IOException {
        Rights before = rights(to);
        synchronized (book) {
            if (!book.move(from, to)) {
                return false;
            }
            known.remove(from);
            known.remove(to);
        }
        listener.changed(to, before, rights(to));
        return true;
    }

    /** Something has ended: who it was, the groups and the permissions. */
    public interface Ended {
        void on(UUID id, String name, List<String> groups, List<String> nodes);
    }

    /** Takes away what has ended by now, also from players who are away. */
    public void tick(Ended ended) {
        for (Map.Entry<UUID, Person> e : book.ended(clock.getAsLong()).entrySet()) {
            UUID id = e.getKey();
            List<String> gone = new ArrayList<>();
            List<String> nodes = new ArrayList<>();
            Rights before;
            Rights after;
            String name;
            synchronized (book) {
                long now = clock.getAsLong();
                Person old = book.get(id); // it may have been changed since
                Person p = old.at(now);
                if (p == old) {
                    continue;
                }
                before = Rights.of(old, groups, old.next() - 1, children);
                after = rights(p);
                old.groups.keySet().stream().filter(g -> !p.groups.containsKey(g)).forEach(gone::add);
                old.nodes.keySet().stream().filter(n -> !p.nodes.containsKey(n)).forEach(nodes::add);
                try {
                    book.put(id, p, "-", "ended " + String.join(" ", gone) + (gone.isEmpty() || nodes.isEmpty() ? "" : " ") + String.join(" ", nodes));
                } catch (IOException x) {
                    listener.failed(x); // it has ended all the same, the next round writes it
                    continue;
                }
                known.remove(id);
                name = p.name;
            }
            ended.on(id, name, gone, nodes);
            listener.changed(id, before, after);
        }
    }

    // ---------------------------------------------------------------- the api

    @Override
    public String primaryGroup(UUID player) {
        return rights(player).primary.id;
    }

    @Override
    public Map<String, Long> groups(UUID player) {
        Person p = person(player);
        Groups all = groups;
        Map<String, Long> out = new LinkedHashMap<>();
        all.all().stream().filter(g -> p.groups.containsKey(g.id)).forEach(g -> out.put(g.id, p.groups.get(g.id)));
        return out;
    }

    @Override
    public List<String> allGroups() {
        List<String> out = new ArrayList<>();
        groups.all().forEach(g -> out.add(g.id));
        return out;
    }

    @Override
    public int weight(String group) {
        Group g = groups.get(group.toLowerCase(Locale.ROOT));
        return g == null ? 0 : g.weight;
    }

    @Override
    public int tab(String group) {
        Group g = groups.get(group.toLowerCase(Locale.ROOT));
        return g == null ? 0 : g.tab;
    }

    private String text(String group, int which) {
        String[] t = looks.get(group.toLowerCase(Locale.ROOT));
        return t == null ? which == 0 ? group : "" : t[which];
    }

    @Override
    public String display(String group) {
        return text(group, 0);
    }

    public String groupPrefix(String group) {
        return text(group, 1);
    }

    public String groupSuffix(String group) {
        return text(group, 2);
    }

    @Override
    public String prefix(UUID player) {
        return text(primaryGroup(player), 1);
    }

    @Override
    public String suffix(UUID player) {
        return text(primaryGroup(player), 2);
    }

    @Override
    public Boolean permission(UUID player, String node) {
        return rights(player).check(node.toLowerCase(Locale.ROOT));
    }

    private static String plugin(String by) {
        return by == null || by.isEmpty() ? "a plugin" : by;
    }

    @Override
    public boolean give(UUID player, String name, String group, long seconds, String by) {
        return give(null, player, name, group, Span.seconds(seconds), plugin(by)).ok();
    }

    @Override
    public boolean take(UUID player, String group, String by) {
        return take(null, player, group, plugin(by)).ok();
    }

    @Override
    public boolean set(UUID player, String name, String group, long seconds, String by) {
        Result r = set(null, player, name, group, Span.seconds(seconds), plugin(by));
        return r.ok() || r.no == No.NOTHING;
    }
}
