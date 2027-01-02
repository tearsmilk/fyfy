package me.tearsmilk.startyfy.custom;

import me.tearsmilk.startyfy.hook.Yumi;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.inventory.ClickType;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class CustomMenusTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    // ---------------------------------------------------------------- actions

    @Test
    public void actionsInEveryForm() {
        assertEquals(Action.Type.CLOSE, Action.parse("close").type);
        assertEquals(Action.Type.CLOSE, Action.parse("[close]").type);
        Action m = Action.parse("menu: Help");
        assertEquals(Action.Type.MENU, m.type);
        assertEquals("help", m.arg);
        assertEquals("help", Action.parse("[open] help").arg);
        Action p = Action.parse("player: /spawn");
        assertEquals(Action.Type.PLAYER, p.type);
        assertEquals("spawn", p.arg);
        assertEquals("give {player} cake 1", Action.parse("console: give {player} cake 1").arg);
        assertEquals("&aHello: world", Action.parse("message: &aHello: world").arg);
        assertEquals(100.5, Action.parse("take-money: 100.5").number, 1e-9);
        assertEquals(50, Action.parse("take-credits: 50").number, 1e-9);
        assertTrue(Action.parse("take-credits: 50").takes());
        assertFalse(Action.parse("give-credits: 50").takes());
        assertEquals("vip 30d", Action.parse("group: vip 30d").arg);
        assertEquals(20, Action.parse("delay: 20").number, 1e-9);
        assertEquals("", Action.parse("home:").arg);
        assertEquals(Action.Type.PREV_PAGE, Action.parse("previous-page").type);
        for (String bad : new String[] {"fly: away", "menu:", "take-money: -5", "take-credits: 1.5", "delay: 0", "delay: 100000", "console"}) {
            try {
                Action.parse(bad);
                fail("accepted " + bad);
            } catch (IllegalArgumentException expected) {
                // fine
            }
        }
    }

    @Test
    public void actionListFromYamlKeepsOrderAndMaps() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("a:\n  - close\n  - menu: help\n  - \"console: say {player}\"\n  - nonsense here\n  - message: hi\n");
        List<String> bad = new ArrayList<>();
        List<Action> list = Action.list(y.get("a"), bad::add);
        assertEquals("[close, menu: help, console: say {player}, message: hi]", list.toString());
        assertEquals(1, bad.size());
    }

    // ---------------------------------------------------------------- conditions

    static final class Fake implements Condition.Subject {
        Set<String> perms = new HashSet<>();
        String group = "default";
        List<String> order = Arrays.asList("admin", "group-b", "group-a", "default");
        double money;
        long amethysts;
        long credits;
        boolean clan;
        boolean title;
        Map<String, String> words = new HashMap<>();
        int page;
        int pages = 1;

        @Override
        public boolean permission(String node) {
            return perms.contains(node);
        }

        @Override
        public boolean group(String g) {
            return Yumi.atLeast(order, group, g);
        }

        Set<String> owned = new HashSet<>();

        @Override
        public boolean hasGroup(String g) {
            return owned.contains(g);
        }

        @Override
        public double money() {
            return money;
        }

        @Override
        public long amethysts() {
            return amethysts;
        }

        @Override
        public long credits() {
            return credits;
        }

        @Override
        public boolean clan() {
            return clan;
        }

        @Override
        public boolean title() {
            return title;
        }

        @Override
        public String fill(String text) {
            return Words.fill(text, words::get);
        }

        @Override
        public int page() {
            return page;
        }

        @Override
        public int pages() {
            return pages;
        }
    }

    private static boolean test(String line, Fake f) {
        return Condition.parse(line).test(f);
    }

    @Test
    public void conditions() {
        Fake f = new Fake();
        f.perms.add("vip.kit");
        assertTrue(test("permission: vip.kit", f));
        assertFalse(test("!permission: vip.kit", f));
        assertTrue(test("not perm: other", f));
        f.group = "group-b";
        assertTrue(test("group: group-a", f));
        assertTrue(test("group: group-b", f));
        assertFalse(test("group: admin", f));
        assertFalse(test("group: unknown", f));
        f.owned.add("qwerty");
        f.owned.add("chaos");
        assertTrue(test("has-group: qwerty", f));
        assertTrue("qwerty above does not block a lower group", test("!has-group: crystal", f) && test("!has-group: wipe", f));
        assertFalse(test("!has-group: chaos", f));
        f.money = 99.99;
        assertFalse(test("money: 100", f));
        f.money = 100;
        assertTrue(test("money: 100", f));
        f.credits = 499;
        assertFalse(test("credits: 500", f));
        f.credits = 500;
        assertTrue(test("credits: 500", f));
        f.amethysts = 3;
        assertTrue(test("amethysts: 3", f));
        assertFalse(test("clan", f));
        assertTrue(test("no-clan", f));
        assertTrue(test("clan: false", f));
        f.title = true;
        assertTrue(test("title", f));
        assertFalse(test("!title", f));
        f.pages = 2;
        assertTrue(test("next-page", f));
        assertFalse(test("prev-page", f));
        f.page = 1;
        assertFalse(test("next-page", f));
        assertTrue(test("prev-page", f));
    }

    @Test
    public void wordComparisons() {
        Fake f = new Fake();
        f.words.put("balance", "1,250");
        f.words.put("world", "\u00a7aWorld_Nether");
        f.words.put("credits", "7");
        assertTrue(test("{balance} >= 1000", f));
        assertTrue(test("{balance} > 1249.5", f));
        assertFalse(test("{balance} < 1000", f));
        assertTrue(test("{balance} == 1 250", f));
        assertTrue(test("{world} == world_nether", f));
        assertTrue(test("{world} = \"world_nether\"", f));
        assertTrue(test("{world} != world", f));
        assertFalse(test("{world} >= 5", f));
        assertTrue(test("{credits} <= 7", f));
        assertTrue(test("!{credits} > 7", f));
        assertTrue("an unknown word stays as it is", test("{nothing} == {nothing}", f));
        for (String bad : new String[] {"", "!", "flying", "money: lots", "permission:", "{balance} about 5"}) {
            try {
                Condition.parse(bad);
                fail("accepted " + bad);
            } catch (IllegalArgumentException expected) {
                // fine
            }
        }
        assertTrue(Condition.all(Collections.<Condition>emptyList(), f));
    }

    // ---------------------------------------------------------------- files

    private static final String MENU = "title: \"Shop {page}\"\n"
            + "rows: 4\n"
            + "commands: [Shop, /store, shop]\n"
            + "override: true\n"
            + "permission: shop.open\n"
            + "refresh: 20\n"
            + "border: GRAY_STAINED_GLASS_PANE\n"
            + "open-actions: [\"sound: block.chest.open\"]\n"
            + "items:\n"
            + "  row:\n"
            + "    slots: [\"10-12\", 14, \"16,17\"]\n"
            + "    material: DIAMOND\n"
            + "    amount: 3\n"
            + "    glint: true\n"
            + "    custom-model-data: 1001\n"
            + "    item-model: mypack:ruby\n"
            + "    trim: {pattern: Wild, material: \"minecraft:emerald\"}\n"
            + "    hide-flags: [attributes, HIDE_ENCHANTS]\n"
            + "    name: \"&b{name}\"\n"
            + "    lore: [\"a\", \"b\"]\n"
            + "    show-if: [\"permission: x\"]\n"
            + "    click-if: [\"money: 5\"]\n"
            + "    deny-message: \"&cno\"\n"
            + "    confirm: true\n"
            + "    actions: [close]\n"
            + "    right: [\"menu: other\", refresh]\n"
            + "    else-item:\n"
            + "      material: BARRIER\n"
            + "      name: locked\n"
            + "  head:\n"
            + "    page: 2\n"
            + "    slot: 4\n"
            + "    head: \"{player}\"\n"
            + "  wrong:\n"
            + "    slot: 99\n"
            + "    material: NOT_A_THING\n"
            + "    actions: [\"fly: up\"]\n";

    private static MenuSpec spec(String id, String text, List<String> bad) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return MenuSpec.parse(id, y, bad::add);
    }

    @Test
    public void menuFile() throws Exception {
        List<String> bad = new ArrayList<>();
        MenuSpec m = spec("shop", MENU, bad);
        assertEquals(36, m.size);
        assertEquals(MenuSpec.Kind.CHEST, m.kind);
        assertEquals(Arrays.asList("shop", "store"), m.commands);
        assertTrue(m.override);
        assertEquals("shop.open", m.permission);
        assertEquals(20, m.refresh);
        assertEquals(2, m.pages);
        assertEquals("GRAY_STAINED_GLASS_PANE", m.border);
        assertNull(m.fill);
        assertEquals(1, m.openActions.size());
        assertEquals("&#555555Shop {page}", m.title("&#555555"));
        ItemSpec row = m.items.get(0);
        assertEquals(Arrays.asList(10, 11, 12, 14, 16, 17), row.slots);
        assertEquals(3, row.amount);
        assertEquals(Boolean.TRUE, row.glint);
        assertEquals(Integer.valueOf(1001), row.model);
        assertEquals("mypack:ruby", row.itemModel);
        assertEquals("wild", row.trimPattern);
        assertEquals("emerald", row.trimMaterial);
        assertEquals(Arrays.asList("HIDE_ATTRIBUTES", "HIDE_ENCHANTS"), row.hideFlags);
        assertEquals("", row.confirm);
        assertEquals("[close]", row.actions("left").toString());
        assertEquals("[close]", row.actions("shift-right").toString());
        assertEquals("[menu: other, refresh]", row.actions("right").toString());
        assertEquals("middle click does not take the list of any click", 0, CustomModule.actions(row, "middle").size());
        assertEquals("[close]", CustomModule.actions(row, "left").toString());
        ItemSpec locked = row.otherwise;
        assertEquals("BARRIER", locked.material);
        assertEquals("the else-item stands where its item stands", row.slots, locked.slots);
        assertEquals("&cno", locked.deny);
        assertEquals("the else-item keeps the trim", "wild", locked.trimPattern);
        assertFalse(locked.clickable());
        ItemSpec head = m.items.get(1);
        assertEquals(2, head.page);
        assertEquals("PLAYER_HEAD", head.material);
        assertEquals("{player}", head.head);
        String all = String.join("\n", bad);
        assertTrue(all, all.contains("items.wrong: slot 99 is outside the window"));
        assertTrue(all, all.contains("items.wrong: unknown material NOT_A_THING"));
        assertTrue(all, all.contains("items.wrong: unknown action: fly: up"));
        assertEquals(all, 3, bad.size());
    }

    @Test
    public void otherWindowsAndMistakes() throws Exception {
        List<String> bad = new ArrayList<>();
        MenuSpec h = spec("h", "type: hopper\ntitle: \"&cRed\"\nitems:\n  a: {slot: 4, material: STONE}\n", bad);
        assertEquals(5, h.size);
        assertEquals(MenuSpec.Kind.HOPPER, h.kind);
        assertEquals("&cRed", h.title("&#555555"));
        assertTrue(h.commands.isEmpty());
        assertEquals(1, h.pages);
        assertTrue(bad.toString(), bad.isEmpty());
        MenuSpec d = spec("d", "type: dispenser\nitems:\n  t: {slot: 1, material: IRON_CHESTPLATE, trim: \"coast iron\"}\n", bad);
        assertEquals("coast", d.items.get(0).trimPattern);
        assertEquals("iron", d.items.get(0).trimMaterial);
        assertEquals(9, d.size);
        spec("x", "rows: 9\ntrimtest: 1\nitems:\n  z: {slot: 1, material: STONE, trim: \"onlyone\"}\n", bad);
        assertTrue(String.join("\n", bad).contains("trim: {pattern"));
        bad.clear();
        spec("x", "rows: 9\ncommands: [\"two words\"]\nrefresh: 2\nfill: NOPE\nitems:\n  a: {material: STONE}\n  b: 5\n", bad);
        String all = String.join("\n", bad);
        assertTrue(all, all.contains("rows: 1 to 6"));
        assertTrue(all, all.contains("commands: latin letters"));
        assertTrue(all, all.contains("refresh: at least 5"));
        assertTrue(all, all.contains("unknown material NOPE"));
        assertTrue(all, all.contains("items.a: no slot"));
        assertTrue(all, all.contains("items.b: not a section"));
    }

    @Test
    public void slotsAndBorder() {
        List<String> bad = new ArrayList<>();
        assertEquals(Arrays.asList(0, 1, 2, 8), Slots.parse(Arrays.asList("2-0", 8), 9, bad::add));
        assertEquals(Arrays.asList(3, 5), Slots.parse("3, 5", 9, bad::add));
        assertTrue(bad.isEmpty());
        assertEquals(Arrays.asList(7, 8), Slots.parse("7-12", 9, bad::add));
        assertEquals(1, bad.size());
        assertTrue(Slots.border(0, 27));
        assertTrue(Slots.border(9, 27));
        assertTrue(Slots.border(17, 27));
        assertTrue(Slots.border(26, 27));
        assertFalse(Slots.border(13, 27));
        assertFalse("no ring in a window of one row", Slots.border(4, 9));
        assertFalse("no ring in a hopper", Slots.border(0, 5));
    }

    @Test
    public void words() {
        Map<String, String> w = new HashMap<>();
        w.put("name", "Steve");
        w.put("balance", "$5");
        assertEquals("{#555555}Steve has $5 {glyph:coin} {unknown}", Words.fill("{#555555}{name} has {balance} {glyph:coin} {unknown}", w::get));
    }

    @Test
    public void yumiOrder() {
        List<String> order = Arrays.asList("hype", "vip", "default");
        assertTrue(Yumi.atLeast(order, "hype", "vip"));
        assertTrue(Yumi.atLeast(order, "vip", "VIP"));
        assertFalse(Yumi.atLeast(order, "default", "vip"));
        assertFalse(Yumi.atLeast(order, "other", "vip"));
        assertTrue(Yumi.atLeast(Collections.<String>emptyList(), "other", "other"));
        assertFalse(Yumi.atLeast(order, null, "vip"));
    }

    @Test
    public void clickKinds() {
        assertEquals("left", CustomModule.kind(ClickType.LEFT));
        assertEquals("shift-right", CustomModule.kind(ClickType.SHIFT_RIGHT));
        assertEquals("drop", CustomModule.kind(ClickType.CONTROL_DROP));
        assertNull(CustomModule.kind(ClickType.NUMBER_KEY));
        assertNull(CustomModule.kind(ClickType.DOUBLE_CLICK));
    }

    // ---------------------------------------------------------------- running

    /** Records what runs; delays wait in a queue until the test lets the time go on. */
    static final class Recorder implements Steps.Doer {
        final List<String> done = new ArrayList<>();
        final List<Runnable> waiting = new ArrayList<>();
        final Set<Action.Type> failing = new HashSet<>();

        @Override
        public void run(Action action, Runnable next) {
            done.add(action.toString());
            if (!failing.contains(action.type)) {
                next.run();
                next.run(); // told twice: still one step
            }
        }

        @Override
        public void later(long ticks, Runnable then) {
            done.add("wait " + ticks);
            waiting.add(then);
        }

        void tick() {
            List<Runnable> now = new ArrayList<>(waiting);
            waiting.clear();
            now.forEach(Runnable::run);
        }
    }

    private static List<Action> actions(String... lines) {
        List<Action> out = new ArrayList<>();
        for (String l : lines) {
            out.add(Action.parse(l));
        }
        return out;
    }

    @Test
    public void actionsRunInOrderWithDelays() {
        Recorder r = new Recorder();
        boolean[] end = {false};
        Steps.run(actions("message: a", "delay: 20", "message: b", "close"), r, () -> end[0] = true);
        assertEquals(Arrays.asList("message: a", "wait 20"), r.done);
        assertFalse(end[0]);
        r.tick();
        assertEquals(Arrays.asList("message: a", "wait 20", "message: b", "close"), r.done);
        assertTrue(end[0]);
    }

    @Test
    public void aFailedPriceStopsTheReward() {
        Recorder r = new Recorder();
        r.failing.add(Action.Type.TAKE_CREDITS);
        boolean[] end = {false};
        Steps.run(actions("sound: x", "take-credits: 100", "group: vip 30d", "message: done"), r, () -> end[0] = true);
        assertEquals(Arrays.asList("sound: x", "take-credits: 100"), r.done);
        assertFalse(end[0]);
        Recorder ok = new Recorder();
        Steps.run(actions("take-credits: 100", "group: vip 30d", "message: done"), ok, null);
        assertEquals(Arrays.asList("take-credits: 100", "group: vip 30d", "message: done"), ok.done);
    }

    @Test
    public void clickRateLimit() {
        ClickGate g = new ClickGate(150);
        UUID a = new UUID(1, 1);
        UUID b = new UUID(1, 2);
        long ms = 1_000_000L;
        assertTrue(g.pass(a, 1000 * ms));
        assertFalse(g.pass(a, 1100 * ms));
        assertTrue("another player is not slowed", g.pass(b, 1100 * ms));
        assertFalse("a refused click does not move the time", g.pass(a, 1149 * ms));
        assertTrue(g.pass(a, 1150 * ms));
        g.forget(a);
        assertTrue(g.pass(a, 1151 * ms));
        ClickGate none = new ClickGate(0);
        assertTrue(none.pass(a, 1) && none.pass(a, 1));
    }

    // ---------------------------------------------------------------- the book of purchases

    @Test
    public void purchaseBookSurvivesACrash() throws Exception {
        File f = new File(tmp.getRoot(), "data/menu-purchases.txt");
        UUID who = new UUID(5, 5);
        Purchases book = new Purchases(f);
        long done = book.begin("credits", who, "Steve", 100, "donate/a");
        book.taken(done, Collections.singletonList("yumi group give Steve vip 30d"));
        book.end(done, 'D');
        long failed = book.begin("money", who, "Steve", 5, "shop/b");
        book.end(failed, 'F');
        long cut = book.begin("credits", who, "Steve", 500, "donate/b");
        book.taken(cut, Arrays.asList("yumi group give Steve hype", "say\tthanks\nSteve"));
        long unknown = book.begin("amethysts", who, "Steve", 3, "shop/c");
        assertTrue(unknown > cut && cut > failed && failed > done);
        book.close(); // the server dies here
        Files.write(f.toPath(), "B\t999".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND); // a line cut in half
        Purchases again = new Purchases(f);
        List<Purchases.Open> open = again.unfinished();
        assertEquals(2, open.size());
        Purchases.Open first = open.get(0);
        assertEquals(cut, first.id);
        assertTrue(first.taken);
        assertEquals("credits", first.currency);
        assertEquals(who, first.player);
        assertEquals(500, first.amount, 1e-9);
        assertEquals("donate/b", first.where);
        assertEquals(Arrays.asList("yumi group give Steve hype", "say thanks Steve"), first.rewards);
        assertFalse(open.get(1).taken);
        again.end(cut, 'R');
        again.end(unknown, 'R');
        long next = again.begin("money", who, "Steve", 1, "x/y");
        assertTrue("ids never repeat", next > unknown);
        again.end(next, 'D');
        again.close();
        assertFalse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).contains("B\t999\n"));
        Purchases settled = new Purchases(f);
        assertTrue(settled.unfinished().isEmpty());
        settled.close();
        assertEquals("all settled: the book starts empty", 0, f.length());
    }
}
