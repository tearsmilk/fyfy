package me.tearsmilk.startyfy.axe;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.command.Commands;
import me.tearsmilk.startyfy.select.Selections;
import me.tearsmilk.startyfy.util.Messages;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** What a player types. Everything with two slashes; the name of a command is written here with one. */
final class AxeCommands {

    private interface Act {
        void run(Player p, String[] a) throws Pattern.Wrong;
    }

    /** What is ordered here ends the command; the player was told why. */
    private static final class Told extends RuntimeException {
        Told() {
            super(null, null, false, false);
        }
    }

    private final AxeModule axe;
    private final StartyFyPlugin plugin;
    private final Paint paint;
    private final Schematics files;
    private final AxeMenu menu;
    private List<String> blockNames;

    AxeCommands(AxeModule axe, StartyFyPlugin plugin) {
        this.axe = axe;
        this.plugin = plugin;
        this.paint = new Paint(axe);
        this.files = new Schematics(axe, plugin);
        this.menu = new AxeMenu(axe, plugin, this);
    }

    // ---------------------------------------------------------------- help for the commands

    private void tell(Player p, String key, String... values) {
        plugin.messages().send(p, key, values);
    }

    private Told told(Player p, String key, String... values) {
        tell(p, key, values);
        return new Told();
    }

    private Session s(Player p) {
        return axe.session(p);
    }

    private Box sel(Player p) {
        Box b = axe.selections().box(p);
        if (b == null) {
            throw told(p, "axe.no-selection");
        }
        return b;
    }

    /** The selection, small enough to work with. @param changes whether every block of it will change */
    private Box sel(Player p, boolean changes) {
        return small(p, sel(p), changes);
    }

    private Box small(Player p, Box b, boolean changes) {
        long limit = axe.limit(p);
        long most = changes ? limit : Math.min(axe.mostEver, limit * 8);
        if (b.volume() > most) {
            throw told(p, "axe.too-big", "count", plugin.messages().number(b.volume()), "limit", plugin.messages().number(most));
        }
        return b;
    }

    private static int number(Player p, StartyFyPlugin plugin, String text, int min, int max) {
        try {
            int n = Integer.parseInt(text);
            if (n >= min && n <= max) {
                return n;
            }
        } catch (NumberFormatException ignored) {
            // told below
        }
        plugin.messages().send(p, "axe.number", "text", Messages.literal(text), "min", String.valueOf(min), "max", String.valueOf(max));
        throw new Told();
    }

    private int number(Player p, String[] a, int i, int def, int min, int max) {
        return i < a.length ? number(p, plugin, a[i], min, max) : def;
    }

    private int[] way(Player p, String[] a, int i) {
        int[] w = AxeModule.way(p, i < a.length ? a[i] : null);
        if (w == null) {
            throw told(p, "axe.way", "text", Messages.literal(a[i]));
        }
        return w;
    }

    private static boolean flag(String[] a, String flag) {
        return Arrays.asList(a).contains(flag);
    }

    private static String[] plain(String[] a) {
        return Arrays.stream(a).filter(x -> !x.matches("-[a-z]+")).toArray(String[]::new);
    }

    private static String line(String name, String[] a) {
        String all = "/" + name + (a.length == 0 ? "" : " " + String.join(" ", a));
        return all.length() > 60 ? all.substring(0, 60) + "..." : all;
    }

    private void add(String name, int min, Act act, String... aliases) {
        axe.cmd(name, aliases).min(min).player((p, a) -> run(p, a, act)).complete((sender, a) -> words(name, a));
    }

    Schematics files() {
        return files;
    }

    void run(Player p, String[] a, Act act) {
        try {
            act.run(p, a);
        } catch (Told e) {
            // he knows
        } catch (Pattern.Wrong e) {
            String word = e.getMessage();
            tell(p, "axe.wrong." + e.kind, "text", Messages.literal(word), "maybe", e.kind.equals("block") ? maybe(word) : "");
        }
    }

    // ---------------------------------------------------------------- words while typing

    private List<String> blockNames() {
        if (blockNames == null) {
            List<String> out = new ArrayList<>();
            for (Material m : Material.values()) {
                if (!m.name().startsWith("LEGACY_") && m.isBlock()) {
                    out.add(m.getKey().getKey());
                }
            }
            Collections.sort(out);
            blockNames = out;
        }
        return blockNames;
    }

    /** "ston" -> " Maybe: stone": the nearest name by the number of wrong letters. */
    private String maybe(String word) {
        String w = word.toLowerCase(Locale.ROOT).replace("minecraft:", "").replaceAll("\\[.*", "");
        String best = null;
        int least = Math.max(2, w.length() / 3) + 1;
        for (String n : blockNames()) {
            int d = distance(w, n, least);
            if (d < least) {
                least = d;
                best = n;
            }
        }
        return best == null || best.equals(w) ? "" : plugin.messages().get("axe.maybe", "name", best);
    }

    static int distance(String a, String b, int most) {
        if (Math.abs(a.length() - b.length()) >= most) {
            return most;
        }
        int[] row = new int[b.length() + 1];
        for (int j = 0; j < row.length; j++) {
            row[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            int corner = row[0];
            row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int up = row[j];
                row[j] = Math.min(Math.min(row[j], row[j - 1]) + 1, corner + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                corner = up;
            }
        }
        return row[b.length()];
    }

    private Collection<String> words(String name, String[] a) {
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        int n = a.length;
        switch (name) {
            case "/expand": case "/contract": case "/shift":
                return n == 1 ? Arrays.asList("1", "5", "10", name.equals("/expand") ? "vert" : "20") : AxeModule.WAYS;
            case "/stack": case "/move":
                return n == 1 ? Arrays.asList("1", "2", "5") : n == 2 ? AxeModule.WAYS : name.equals("/move") ? patterns(typed) : Collections.emptyList();
            case "/flip": return AxeModule.WAYS;
            case "/rotate": return Arrays.asList("90", "180", "270");
            case "/paste": return Arrays.asList("-a", "-o");
            case "/set": case "/walls": case "/faces": case "/overlay": case "/cut": case "/sphere": case "/hsphere": case "/cyl": case "/hcyl":
            case "/pyramid": case "/hpyramid":
                return n == 1 ? patterns(typed) : Arrays.asList("3", "5", "10");
            case "/replace": return n <= 2 ? patterns(typed) : Collections.emptyList();
            case "/hollow": return n == 1 ? Arrays.asList("1", "2") : patterns(typed);
            case "/count": case "/gmask": return patterns(typed);
            case "/schem":
                return n == 1 ? Arrays.asList("list", "load", "save", "delete") : n == 2 ? files.names() : Collections.emptyList();
            case "/brush":
                return n == 1 ? Arrays.asList("sphere", "cyl", "smooth", "paste", "size", "mask", "off")
                        : n == 2 && (a[0].equals("sphere") || a[0].equals("cyl") || a[0].equals("mask")) ? patterns(typed) : Arrays.asList("2", "3", "5");
            case "/undo": case "/redo": return n == 1 ? Arrays.asList("1", "2", "3") : null;
            default: return Collections.emptyList();
        }
    }

    /** Completes the last block of "50%stone,di". */
    private List<String> patterns(String typed) {
        int cut = Math.max(typed.lastIndexOf(','), Math.max(typed.lastIndexOf('%'), typed.lastIndexOf('!')));
        String head = typed.substring(0, cut + 1);
        String tail = typed.substring(cut + 1);
        List<String> out = new ArrayList<>();
        for (String b : blockNames()) {
            if (b.startsWith(tail) && out.size() < 60) {
                out.add(head + b);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- the commands

    void register() {
        axe.cmd("axe").player((p, a) -> menu.open(p));
        add("/wand", 0, (p, a) -> {
            p.getInventory().addItem(axe.selections().wand(p, axe.wand)).values().forEach(i -> p.getWorld().dropItem(p.getLocation(), i));
            tell(p, "axe.wand");
        });
        add("/pos1", 0, (p, a) -> pos(p, a, true));
        add("/pos2", 0, (p, a) -> pos(p, a, false));
        add("/hpos1", 0, (p, a) -> look(p, true));
        add("/hpos2", 0, (p, a) -> look(p, false));
        add("/desel", 0, (p, a) -> {
            axe.selections().clear(p);
            tell(p, "axe.cleared");
        });
        add("/chunk", 0, (p, a) -> {
            int x = p.getLocation().getBlockX() >> 4 << 4;
            int z = p.getLocation().getBlockZ() >> 4 << 4;
            select(p, new Box(x, ServerBlocks.minY(p.getWorld()), z, x + 15, p.getWorld().getMaxHeight() - 1, z + 15));
        });
        add("/expand", 1, (p, a) -> {
            Box b = sel(p);
            if (a[0].equalsIgnoreCase("vert")) {
                select(p, new Box(b.x1, ServerBlocks.minY(p.getWorld()), b.z1, b.x2, p.getWorld().getMaxHeight() - 1, b.z2));
            } else {
                int n = number(p, a, 0, 1, 1, 10000);
                int[] w = way(p, a, 1);
                select(p, b.expand(w[0], w[1], w[2], n));
            }
        });
        add("/contract", 1, (p, a) -> {
            int n = number(p, a, 0, 1, 1, 10000);
            int[] w = way(p, a, 1);
            Box b = sel(p).contract(w[0], w[1], w[2], n);
            if (b == null) {
                throw told(p, "axe.nothing-left");
            }
            select(p, b);
        });
        add("/shift", 1, (p, a) -> {
            int n = number(p, a, 0, 1, 1, 10000);
            int[] w = way(p, a, 1);
            select(p, sel(p).shift(w[0] * n, w[1] * n, w[2] * n));
        });
        add("/size", 0, (p, a) -> tell(p, "axe.size", axe.selections().size(sel(p))));
        add("/count", 1, (p, a) -> count(p, sel(p, false), Mask.parse(String.join(" ", a), axe.blocks()), false));
        add("/distr", 0, (p, a) -> count(p, sel(p, false), Mask.ALL, true));

        add("/set", 1, (p, a) -> fill(p, line("/set", a), Shape.all(sel(p, true)), Mask.ALL, axe.pattern(p, a[0])));
        add("/replace", 1, (p, a) -> {
            Mask m = Mask.parse(a.length > 1 ? String.join(" ", Arrays.copyOf(a, a.length - 1)) : "#existing", axe.blocks());
            fill(p, line("/replace", a), Shape.all(sel(p, false)), m, axe.pattern(p, a[a.length - 1]));
        });
        add("/walls", 1, (p, a) -> fill(p, line("/walls", a), Shape.walls(sel(p, false)), Mask.ALL, axe.pattern(p, a[0])));
        add("/faces", 1, (p, a) -> fill(p, line("/faces", a), Shape.outline(sel(p, false)), Mask.ALL, axe.pattern(p, a[0])), "/outline");
        add("/hollow", 0, (p, a) -> {
            int thick = number(p, a, 0, 1, 1, 50);
            Pattern inside = a.length > 1 ? axe.pattern(p, a[1]) : Pattern.of(State.AIR);
            Box b = sel(p, false);
            World w = p.getWorld();
            Mask mask = s(p).mask;
            axe.act(p, line("/hollow", a), (e, end) -> {
                Terrain.Bits solid = new Terrain.Bits(b);
                e.run(paint.scan(b, solid, st -> !st.isAir()), () -> plugin.work(() -> {
                    Terrain.Bits in = Terrain.inside(solid, thick);
                    e.run(paint.fill(w, new Shape(b) {
                        @Override
                        public boolean contains(int x, int y, int z) {
                            return in.get(x, y, z);
                        }
                    }, mask, inside), end);
                }));
            });
        });
        add("/overlay", 1, (p, a) -> {
            Box b = sel(p, false);
            Pattern pat = axe.pattern(p, a[0]);
            World w = p.getWorld();
            Mask mask = s(p).mask;
            axe.act(p, line("/overlay", a), (e, end) -> e.run(paint.overlay(w, b, mask, pat), end));
        });
        add("/smooth", 0, (p, a) -> {
            int rounds = number(p, a, 0, 1, 1, 20);
            Box b = sel(p, false);
            Mask mask = s(p).mask;
            axe.act(p, line("/smooth", a), (e, end) -> {
                int[][] now = new int[b.width()][b.length()];
                e.run(paint.heights(b, now), () -> plugin.work(() -> e.run(paint.level(b, now, Terrain.smooth(now, rounds), mask), end)));
            });
        });
        add("/naturalize", 0, (p, a) -> {
            Box b = sel(p, false);
            Mask mask = s(p).mask;
            axe.act(p, line("/naturalize", a), (e, end) -> e.run(paint.naturalize(b, mask), end));
        });

        clipboard();
        figures();
        around();

        add("/undo", 0, (p, a) -> back(p, a, false));
        add("/redo", 0, (p, a) -> back(p, a, true));
        add("/cancel", 0, (p, a) -> tell(p, s(p).cancel() ? "axe.cancelled" : "axe.nothing-runs"));
        add("/gmask", 0, (p, a) -> {
            Session s = s(p);
            s.mask = a.length == 0 ? Mask.ALL : Mask.parse(String.join(" ", a), axe.blocks());
            s.maskText = String.join(" ", a);
            tell(p, a.length == 0 ? "axe.no-mask" : "axe.mask", "text", Messages.literal(s.maskText));
        });
        axe.cmd("/schem", "/schematic").perm("startyfy.axe.schem").min(1).player((p, a) -> run(p, a, files::command)).complete((sender, a) -> words("/schem", a));
        axe.cmd("/brush", "/br").perm("startyfy.axe.brush").min(1).player((p, a) -> run(p, a, this::brush)).complete((sender, a) -> words("/brush", a));
    }

    private void pos(Player p, String[] a, boolean first) {
        Location l = p.getLocation();
        if (a.length > 0) { // //pos1 10 64 -5 or 10,64,-5
            String[] n = String.join(",", a).split(",");
            if (n.length != 3) {
                throw new Commands.Usage();
            }
            l = new Location(p.getWorld(), number(p, plugin, n[0], -29_999_999, 29_999_999), number(p, plugin, n[1], -2048, 2048), number(p, plugin, n[2], -29_999_999, 29_999_999));
        }
        axe.selections().mark(p, p.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ(), first);
    }

    private void look(Player p, boolean first) {
        Location l = AxeModule.target(plugin, p, axe.range);
        if (l == null) {
            throw told(p, "axe.no-target");
        }
        axe.selections().mark(p, p.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ(), first);
    }

    private void select(Player p, Box box) {
        World w = p.getWorld();
        Box in = box.cut(new Box(-30_000_000, ServerBlocks.minY(w), -30_000_000, 30_000_000, w.getMaxHeight() - 1, 30_000_000));
        if (in == null) {
            throw told(p, "axe.nothing-left");
        }
        axe.selections().set(p, w, in);
        tell(p, "axe.selected", axe.selections().size(in));
    }

    private void fill(Player p, String name, Shape shape, Mask mask, Pattern pattern) {
        World w = p.getWorld();
        Mask all = mask.and(s(p).mask);
        axe.act(p, name, (e, end) -> e.run(paint.fill(w, shape, all, pattern), end));
    }

    private void count(Player p, Box b, Mask mask, boolean kinds) {
        AtomicLong n = new AtomicLong();
        Map<String, AtomicLong> each = kinds ? Paint.counts() : null;
        axe.act(p, "//count", (e, end) -> {
            e.quiet = true;
            e.run(paint.count(b, mask, n, each), () -> {
                tell(p, "axe.count", "count", plugin.messages().number(n.get()));
                if (each != null) {
                    each.entrySet().stream().sorted((x, y) -> Long.compare(y.getValue().get(), x.getValue().get())).limit(15)
                            .forEach(k -> p.sendMessage(plugin.messages().line(p, "axe.count-line", "name", k.getKey(), "count", plugin.messages().number(k.getValue().get()),
                                    "percent", plugin.messages().percent(k.getValue().get() / (double) n.get()))));
                }
                end.run();
            });
        });
    }

    // ---------------------------------------------------------------- clipboard

    private Clip clip(Player p) {
        Clip c = s(p).clip;
        if (c == null) {
            throw told(p, "axe.empty-clip");
        }
        return c;
    }

    private Clip empty(Player p, Box b) {
        Location l = p.getLocation();
        return new Clip(b.width(), b.height(), b.length(), b.x1 - l.getBlockX(), b.y1 - l.getBlockY(), b.z1 - l.getBlockZ());
    }

    private static int[] from(Player p) {
        Location l = p.getLocation();
        return new int[] {l.getBlockX(), l.getBlockY(), l.getBlockZ()};
    }

    private static boolean contents(Player p) {
        return p.hasPermission("startyfy.axe.contents");
    }

    private void clipboard() {
        add("/copy", 0, (p, a) -> {
            Box b = sel(p, true);
            Clip c = empty(p, b);
            int[] from = from(p);
            Mask mask = s(p).mask;
            boolean contents = contents(p);
            axe.act(p, line("/copy", a), (e, end) -> {
                e.quiet = true;
                e.run(paint.copy(b, c, mask, contents), () -> {
                    if (!e.stop) {
                        c.from = from;
                        s(p).clip = c;
                        tell(p, "axe.copied", "count", plugin.messages().number(b.volume()));
                    }
                    end.run();
                });
            });
        });
        add("/cut", 0, (p, a) -> {
            Box b = sel(p, true);
            Clip c = empty(p, b);
            int[] from = from(p);
            World w = p.getWorld();
            Mask mask = s(p).mask;
            Pattern leave = a.length > 0 ? axe.pattern(p, a[0]) : Pattern.of(State.AIR);
            boolean contents = contents(p);
            axe.act(p, line("/cut", a), (e, end) -> e.run(paint.copy(b, c, mask, contents), () -> {
                if (e.stop) {
                    end.run();
                    return;
                }
                c.from = from;
                s(p).clip = c;
                e.run(paint.fill(w, Shape.all(b), mask, leave), end);
            }));
        });
        add("/paste", 0, (p, a) -> {
            Location l = p.getLocation();
            World w = p.getWorld();
            boolean air = !flag(a, "-a");
            boolean origin = flag(a, "-o");
            boolean contents = contents(p);
            Mask mask = s(p).mask;
            axe.act(p, line("/paste", a), (e, end) -> { // the clipboard may be filled by an action that still waits
                Clip c = s(p).clip;
                if (c == null) {
                    e.quiet = true;
                    tell(p, "axe.empty-clip");
                    end.run();
                    return;
                }
                Box target = c.boxAt(l.getBlockX(), l.getBlockY(), l.getBlockZ());
                if (origin && c.from != null) {
                    target = c.boxAt(c.from[0], c.from[1], c.from[2]);
                }
                if (target.volume() > axe.limit(p)) {
                    e.overLimit = true;
                    end.run();
                    return;
                }
                e.run(paint.paste(w, target, c, mask, air, contents), end);
            });
        });
        add("/rotate", 1, (p, a) -> {
            int n = number(p, a, 0, 90, -360, 360);
            if (n % 90 != 0) {
                throw told(p, "axe.only-90");
            }
            turn(p, Turn.quarters(n / 90));
        });
        add("/flip", 0, (p, a) -> {
            int[] w = way(p, a, 0);
            turn(p, Turn.mirror(w[0] != 0 ? 'x' : w[1] != 0 ? 'y' : 'z'));
        });
        add("/stack", 0, (p, a) -> {
            int n = number(p, a, 0, 1, 1, 1000);
            int[] w = way(p, a, 1);
            boolean air = !flag(a, "-a");
            Box b = sel(p, true);
            int dx = w[0] * b.width();
            int dy = w[1] * b.height();
            int dz = w[2] * b.length();
            Box target = b.shift(dx, dy, dz).around(b.shift(dx * n, dy * n, dz * n));
            small(p, target, true);
            Clip c = empty(p, b);
            World world = p.getWorld();
            Mask mask = s(p).mask;
            boolean contents = contents(p);
            axe.act(p, line("/stack", a), (e, end) -> e.run(paint.copy(b, c, Mask.ALL, contents), () -> e.run(paint.paste(world, target, c, mask, air, contents), end)));
        });
        add("/move", 0, (p, a) -> {
            int n = number(p, a, 0, 1, 1, 10000);
            int[] w = way(p, a, 1);
            Pattern leave = a.length > 2 ? axe.pattern(p, a[2]) : Pattern.of(State.AIR);
            Box b = sel(p, true);
            Box target = b.shift(w[0] * n, w[1] * n, w[2] * n);
            World world = p.getWorld();
            if (target.y1 < ServerBlocks.minY(world) || target.y2 >= world.getMaxHeight()) {
                throw told(p, "axe.out-of-world");
            }
            Clip c = empty(p, b);
            Mask mask = s(p).mask;
            axe.act(p, line("/move", a), (e, end) -> e.run(paint.copy(b, c, mask, true), () -> // nothing is doubled by a move, so contents go along
                    e.run(paint.fill(world, Shape.all(b), mask, leave), () -> e.run(paint.paste(world, target, c, Mask.ALL, true, true), () -> {
                        if (!e.stop && p.getWorld().equals(world)) {
                            axe.selections().set(p, world, target);
                        }
                        end.run();
                    }))));
        });
    }

    void turn(Player p, Turn t) {
        axe.act(p, "//rotate", (e, end) -> {
            e.quiet = true;
            Clip c = s(p).clip;
            if (c == null) {
                tell(p, "axe.empty-clip");
                end.run();
                return;
            }
            plugin.work(() -> {
                Clip turned = c.turn(t);
                turned.from = c.from;
                s(p).clip = turned;
                tell(p, "axe.turned");
                end.run();
            });
        });
    }

    // ---------------------------------------------------------------- figures

    private void figures() {
        for (boolean hollow : new boolean[] {false, true}) {
            String h = hollow ? "h" : "";
            add("/" + h + "sphere", 2, (p, a) -> {
                String[] r = a[1].split(",", -1);
                int x = number(p, plugin, r[0], 0, 500);
                int y = r.length == 3 ? number(p, plugin, r[1], 0, 500) : x;
                int z = r.length == 3 ? number(p, plugin, r[2], 0, 500) : x;
                Location l = p.getLocation();
                figure(p, line("/" + h + "sphere", a), Shape.ellipsoid(l.getBlockX(), l.getBlockY(), l.getBlockZ(), x, y, z, hollow), a[0]);
            });
            add("/" + h + "cyl", 2, (p, a) -> {
                String[] r = a[1].split(",", -1);
                int x = number(p, plugin, r[0], 0, 500);
                int z = r.length == 2 ? number(p, plugin, r[1], 0, 500) : x;
                int height = number(p, a, 2, 1, 1, 1000);
                Location l = p.getLocation();
                figure(p, line("/" + h + "cyl", a), Shape.cylinder(l.getBlockX(), l.getBlockY(), l.getBlockZ(), x, z, height, hollow), a[0]);
            });
            add("/" + h + "pyramid", 2, (p, a) -> {
                Location l = p.getLocation();
                figure(p, line("/" + h + "pyramid", a), Shape.pyramid(l.getBlockX(), l.getBlockY(), l.getBlockZ(), number(p, a, 1, 5, 1, 300), hollow), a[0]);
            });
        }
    }

    private void figure(Player p, String name, Shape shape, String pattern) throws Pattern.Wrong {
        small(p, shape.box, false);
        fill(p, name, shape, Mask.ALL, axe.pattern(p, pattern));
    }

    // ---------------------------------------------------------------- around the player

    private void around() {
        add("/drain", 1, (p, a) -> flood(p, line("/drain", a), number(p, a, 0, 10, 1, 100),
                st -> axe.blocks().liquid(st) || "true".equals(st.get("waterlogged")) || waterPlant(st), false,
                st -> "true".equals(st.get("waterlogged")) ? st.with("waterlogged", "false") : State.AIR));
        for (String liquid : new String[] {"water", "lava"}) {
            State still = axe.blocks().find(liquid);
            add("/fix" + liquid, 1, (p, a) -> flood(p, line("/fix" + liquid, a), number(p, a, 0, 10, 1, 100), st -> st.shortType().equals(liquid), true, st -> still));
        }
        for (String what : new String[] {"green", "snow", "thaw"}) {
            add("/" + what, 0, (p, a) -> {
                int r = number(p, a, 0, 10, 1, 200);
                Location l = p.getLocation();
                Paint.Top top = what.equals("green") ? paint.green() : what.equals("snow") ? paint.snow() : paint.thaw();
                small(p, new Box(-r, 0, -r, r, 0, r), true);
                axe.act(p, line("/" + what, a), (e, end) -> e.run(paint.surface(l.getBlockX(), l.getBlockY(), l.getBlockZ(), r, top), end));
            });
        }
        add("/ex", 0, (p, a) -> {
            int r = number(p, a, 0, 20, 1, 60);
            Location l = p.getLocation();
            Box b = small(p, new Box(l.getBlockX(), l.getBlockY(), l.getBlockZ(), l.getBlockX(), l.getBlockY(), l.getBlockZ()).grow(r), false);
            fill(p, line("/ex", a), Shape.all(b), Mask.parse("fire,soul_fire", axe.blocks()), Pattern.of(State.AIR));
        });
    }

    private static boolean waterPlant(State s) {
        String t = s.shortType();
        return t.equals("kelp") || t.equals("kelp_plant") || t.equals("seagrass") || t.equals("tall_seagrass");
    }

    /** What hangs together with the liquid at the player. */
    private void flood(Player p, String name, int radius, java.util.function.Predicate<State> what, boolean down, java.util.function.UnaryOperator<State> change) {
        Location l = p.getLocation();
        int x = l.getBlockX();
        int y = l.getBlockY();
        int z = l.getBlockZ();
        Box b = small(p, new Box(x, y, z, x, y, z).grow(radius), false);
        Mask mask = s(p).mask;
        axe.act(p, name, (e, end) -> {
            Terrain.Bits wet = new Terrain.Bits(b);
            e.run(paint.scan(b, wet, what), () -> plugin.work(() -> {
                List<int[]> starts = new ArrayList<>();
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            starts.add(new int[] {x + dx, y + dy, z + dz});
                        }
                    }
                }
                Terrain.Bits run = Terrain.connected(wet, starts.toArray(new int[0][]), down, radius, x, y, z);
                e.run(paint.marked(run, mask, change), end);
            }));
        });
    }

    // ---------------------------------------------------------------- undo and brushes

    private void back(Player p, String[] a, boolean redo) {
        int n = number(p, a, 0, 1, 1, Session.WAITING);
        UUID whose = p.getUniqueId();
        if (a.length > 1) {
            if (!p.hasPermission("startyfy.axe.undo.others")) {
                throw told(p, "command.no-permission", "permission", "startyfy.axe.undo.others");
            }
            OfflinePlayer other = plugin.names().find(a[1]);
            if (other == null) {
                throw told(p, "command.no-player", "player", Messages.literal(a[1]));
            }
            whose = other.getUniqueId();
            Session theirs = whose.equals(p.getUniqueId()) ? null : axe.sessionOf(whose);
            if (theirs != null && theirs.busy()) {
                throw told(p, "axe.other-busy");
            }
        }
        for (int i = 0; i < n; i++) {
            axe.back(p, whose, redo);
        }
    }

    private void brush(Player p, String[] a) throws Pattern.Wrong {
        Session s = s(p);
        Material hand = p.getInventory().getItemInMainHand().getType();
        if (hand == Material.AIR || axe.selections().isWand(p.getInventory().getItemInMainHand())) {
            throw told(p, "axe.brush.hand");
        }
        Brush now = s.brushes.get(hand);
        String kind = a[0].toLowerCase(Locale.ROOT);
        Brush b;
        switch (kind) {
            case "off": case "none":
                s.brushes.remove(hand);
                tell(p, "axe.brush.off");
                return;
            case "size":
                if (now == null) {
                    throw told(p, "axe.brush.none");
                }
                now.size = number(p, a, 1, 3, 0, axe.brushSize);
                tell(p, "axe.brush.size", "size", String.valueOf(now.size));
                return;
            case "mask":
                if (now == null) {
                    throw told(p, "axe.brush.none");
                }
                now.mask = a.length > 1 ? Mask.parse(String.join(" ", Arrays.copyOfRange(a, 1, a.length)), axe.blocks()) : Mask.ALL;
                tell(p, a.length > 1 ? "axe.brush.mask" : "axe.brush.no-mask");
                return;
            case "sphere": case "s": case "cyl": case "cylinder": {
                boolean hollow = flag(a, "-h");
                String[] w = plain(a);
                if (w.length < 2) {
                    throw new Commands.Usage();
                }
                boolean ball = kind.startsWith("s");
                b = new Brush(ball ? Brush.Kind.SPHERE : Brush.Kind.CYLINDER, w[1], axe.pattern(p, w[1]), number(p, w, 2, 3, 0, axe.brushSize),
                        ball ? 1 : number(p, w, 3, 1, 1, 100), hollow);
                break;
            }
            case "smooth":
                b = new Brush(Brush.Kind.SMOOTH, "", null, number(p, a, 1, 4, 1, axe.brushSize), number(p, a, 2, 2, 1, 10), false);
                break;
            case "paste": case "copy":
                clip(p);
                b = new Brush(Brush.Kind.PASTE, "", null, 1, 1, false);
                break;
            default: throw new Commands.Usage();
        }
        s.brushes.put(hand, b);
        tell(p, "axe.brush.set", "kind", plugin.messages().raw("axe.brush.kind." + b.kind.name().toLowerCase(Locale.ROOT), kind), "size", String.valueOf(b.size),
                "item", hand.getKey().getKey());
    }
}
