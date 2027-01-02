package me.tearsmilk.yumi.core;

import me.tearsmilk.yumi.util.Colors;
import org.bukkit.configuration.InvalidConfigurationException;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class GroupFileTest {

    private static String jar() throws Exception {
        return new String(Files.readAllBytes(new File("src/main/resources/groups.yml").toPath()), StandardCharsets.UTF_8);
    }

    private static Groups read(String text) throws InvalidConfigurationException {
        GroupFile.Read r = GroupFile.parse(text, RightsTest.NONE);
        assertTrue(r.problems.toString(), r.problems.isEmpty());
        return r.groups;
    }

    /** Ten gradients, none of them bold, and nothing in them yet. */
    @Test
    public void theGroupsOfTheJar() throws Exception {
        Groups all = read(jar());
        String[] ids = {"qwerty", "hype", "succub", "demon", "wizard", "crystal", "holly", "wipe", "aura", "chaos", "default"};
        String[] names = {"ǫᴡᴇʀᴛʏ", "ʜʏᴘᴇ", "ꜱᴜᴄᴄᴜʙ", "ᴅᴇᴍᴏɴ", "ᴡɪᴢᴀʀᴅ", "ᴄʀʏꜱᴛᴀʟ", "ʜᴏʟʟʏ", "ᴡɪᴘᴇ", "ᴀᴜʀᴀ", "ᴄʜᴀᴏꜱ"};
        int[] weights = {100, 70, 60, 50, 40, 30, 20, 15, 10, 5};
        int i = 0;
        for (Group g : all.all()) {
            assertEquals(ids[i], g.id);
            assertTrue(g.nodes.own.isEmpty());
            if (i < 10) {
                assertEquals(weights[i], g.weight);
                assertEquals(g.id.equals("qwerty") ? 55 : weights[i], g.tab);
                String shown = Colors.parse(g.display);
                assertEquals(names[i], shown.replaceAll("§.", ""));
                assertFalse("bold: " + shown, shown.contains("§l"));
                assertEquals("a colour for every letter", names[i].length() + 1, shown.split("§x").length);
                assertFalse(shown.substring(0, 14).equals(shown.substring(15, 29)));
            }
            i++;
        }
        assertEquals(11, i);
        assertFalse("qwerty alone has nothing of the others", all.get("qwerty").inherit);
        assertTrue(all.line("qwerty").stream().noneMatch(g -> g.id.equals("hype")));
        assertTrue(all.line("holly").stream().anyMatch(g -> g.id.equals("wipe")));
        assertTrue("nothing to upgrade in the file of the jar", GroupFile.upgrade(jar()) == jar() || GroupFile.upgrade(jar()).equals(jar()));
    }

    private static final String TAB_HELP = "#   tab          место в табе (чем больше, тем выше); без него - как weight\n";

    /** The groups.yml of the jar before wipe and qwerty: version 2. */
    private static String second() throws Exception {
        String now = jar().replace(TAB_HELP, "").replace("groups-version: 3", "groups-version: 2");
        int a = now.indexOf("  # Вайп-донат");
        now = now.substring(0, a) + now.substring(now.indexOf("  holly:"));
        return now.substring(0, now.indexOf("\n  # Донат за Штуковины"));
    }

    /** The groups.yml of the first jar: 7 groups, no version. */
    private static String previous() throws Exception {
        String now = second();
        int a = now.indexOf("  # Стартовая группа.\n");
        int b = now.indexOf("  aura:");
        String head = "# Версия файла: по ней Yumi добавляет новые группы один раз. Не меняй.\ngroups-version: 2\n\n";
        return (now.substring(0, a) + now.substring(b)).replace(head, "");
    }

    @Test
    public void aFileOfVersionTwoGetsWipeAndQwertyOnce() throws Exception {
        String old = second();
        assertFalse(old.contains("wipe") || old.contains("qwerty") || old.contains("tab:"));
        assertEquals("the untouched file becomes the file of the jar", jar(), GroupFile.upgrade(old));
        String own = old.replace("weight: 20", "weight: 25 # mine").replace("#   weight ", "#   Weight ");
        String up = GroupFile.upgrade(own);
        Groups g = read(up);
        assertEquals(15, g.get("wipe").weight);
        assertEquals(100, g.get("qwerty").weight);
        assertEquals(55, g.get("qwerty").tab);
        assertEquals(25, g.get("holly").weight);
        assertTrue(up.contains("# mine") && up.contains("groups-version: 3"));
        assertTrue("wipe is placed below holly", up.indexOf("  wipe:") < up.indexOf("  holly:") && up.indexOf("  aura:") < up.indexOf("  wipe:"));
        assertTrue("his own help stays", !up.contains(TAB_HELP));
        assertTrue("once", GroupFile.upgrade(up) == up);
        String deleted = GroupFile.delete("wipe").on(GroupFile.delete("qwerty").on(up));
        assertTrue("deleted later: they do not come back", GroupFile.upgrade(deleted) == deleted);
        String his = old.replace("  holly:", "  Wipe:\n    weight: 3\n    display: \"his\"\n\n  holly:");
        Groups kept = read(GroupFile.upgrade(his));
        assertEquals("his own wipe stays", "his", kept.get("wipe").display);
        assertEquals(100, kept.get("qwerty").weight);
        String after = old + "\nsomething: 1\n";
        Groups other = read(GroupFile.upgrade(after));
        assertEquals("also when the groups are not at the end", 55, other.get("qwerty").tab);
        assertEquals(jar().replace("\n", "\r\n"), GroupFile.upgrade(old.replace("\n", "\r\n")));
    }

    /** The rights of all his groups add up; the prefix is the one with the most weight; the tab place is that group's. */
    @Test
    public void wipeAndQwertyWithOthers() throws Exception {
        String text = jar();
        for (String id : new String[] {"wipe", "crystal", "qwerty", "hype"}) {
            text = GroupFile.node(id, id + ".right", true).on(text);
        }
        Groups g = read(text);
        Rights both = Rights.of(Person.NOBODY.with("wipe", 0).with("crystal", 0), g, 1000, RightsTest.NONE);
        assertEquals("crystal is shown", "crystal", both.primary.id);
        assertTrue("wipe's rights stay", both.check("wipe.right") && both.check("crystal.right"));
        Rights top = Rights.of(Person.NOBODY.with("hype", 0).with("qwerty", 0), g, 1000, RightsTest.NONE);
        assertEquals("qwerty is shown", "qwerty", top.primary.id);
        assertTrue(top.check("hype.right") && top.check("qwerty.right"));
        assertEquals("but it sorts between demon and succub", 55, top.primary.tab);
        assertTrue(g.get("demon").tab < 55 && 55 < g.get("succub").tab);
        Rights alone = Rights.of(Person.NOBODY.with("qwerty", 0), g, 1000, RightsTest.NONE);
        assertNull("qwerty alone has no rights of hype", alone.check("hype.right"));
        Rights wipe = Rights.of(Person.NOBODY.with("wipe", 0), g, 1000, RightsTest.NONE);
        assertNull(wipe.check("crystal.right"));
    }

    @Test
    public void aTabPlaceOfItsOwn() throws Exception {
        Groups g = read(jar().replace("    weight: 40\n", "    weight: 40\n    tab: 1\n"));
        assertEquals(40, g.get("wizard").weight);
        assertEquals(1, g.get("wizard").tab);
        GroupFile.Read r = GroupFile.parse(jar().replace("    weight: 40\n", "    weight: 40\n    tab: high\n"), RightsTest.NONE);
        assertEquals(1, r.problems.size());
        assertEquals("the weight then", 40, r.groups.get("wizard").tab);
    }

    @Test
    public void anOldFileGetsChaosOnceAndKeepsHisLines() throws Exception {
        String old = previous();
        assertFalse(old.contains("chaos") || old.contains("groups-version"));
        String own = old.replace("weight: 20", "weight: 25 # mine").replace("permissions: []\n\n  crystal:", "permissions:\n      - \"plugin.fly\"\n\n  crystal:");
        String up = GroupFile.upgrade(own);
        Groups g = read(up);
        assertEquals(5, g.get("chaos").weight);
        assertEquals("ᴄʜᴀᴏꜱ", Colors.parse(g.get("chaos").display).replaceAll("§.", ""));
        assertTrue(g.get("chaos").nodes.own.isEmpty());
        assertEquals(25, g.get("holly").weight);
        assertTrue(up.contains("# mine") && g.get("holly").nodes.check("plugin.fly"));
        assertTrue("chaos is placed below aura", up.indexOf("  chaos:") < up.indexOf("  aura:"));
        assertEquals("the untouched old file becomes the file of the jar", jar(), GroupFile.upgrade(old));
        assertTrue("once", GroupFile.upgrade(up) == up);
        String deleted = GroupFile.delete("chaos").on(up);
        assertTrue(read(deleted).get("chaos") == null);
        assertTrue("deleted later: it does not come back", GroupFile.upgrade(deleted) == deleted);
        String his = old.replace("  aura:", "  Chaos:\n    weight: 1\n    display: \"his\"\n\n  aura:");
        String kept = GroupFile.upgrade(his);
        assertEquals("his own chaos stays", "his", read(kept).get("chaos").display);
        assertTrue(kept.contains("groups-version: 3"));
        String noAura = GroupFile.delete("aura").on(old);
        assertEquals(5, read(GroupFile.upgrade(noAura)).get("chaos").weight);
        String windows = old.replace("\n", "\r\n");
        assertEquals(jar().replace("\n", "\r\n"), GroupFile.upgrade(windows));
    }

    @Test
    public void onlyItsLineChanges() throws Exception {
        String text = jar();
        String now = GroupFile.set("holly", "weight", "25").on(text);
        assertEquals(text.replaceFirst("weight: 20", "weight: 25"), now);
        now = GroupFile.node("holly", "plugin.fly", true).on(text);
        assertTrue(read(now).get("holly").nodes.check("plugin.fly"));
        String two = GroupFile.node("holly", "plugin.kick", false).on(now.replace("\n      - \"plugin.fly\"", "\n      - \"plugin.fly\" # mine"));
        assertTrue(two.contains("# mine"));
        assertFalse(read(two).get("holly").nodes.check("plugin.kick"));
        String turned = GroupFile.node("holly", "plugin.kick", true).on(two);
        assertTrue(read(turned).get("holly").nodes.check("plugin.kick"));
        assertTrue(turned.contains("# mine"));
        String gone = GroupFile.node("holly", "plugin.fly", null).on(GroupFile.node("holly", "plugin.kick", null).on(turned));
        assertTrue(read(gone).get("holly").nodes.own.isEmpty());
        assertEquals("everything else is as it was", text.replace("\n", ""), gone.replace("\n", ""));
        assertNull(read(GroupFile.delete("holly").on(text)).get("holly"));
        String made = text;
        for (GroupFile.Change c : new GroupFile.Change[] {GroupFile.set("vip", "weight", "1"), GroupFile.set("vip", "display", GroupFile.quote("a \"b\" #c")), GroupFile.set("vip", "permissions", "[]")}) {
            made = c.on(made);
            assertNotNull(made);
        }
        assertTrue(made.startsWith(text.trim()));
        assertEquals("a \"b\" #c", read(made).get("vip").display);
        assertNull("in one line", GroupFile.set("x", "weight", "2").on("groups:\n  x: {weight: 1}\n"));
    }

    @Test
    public void mistakes() throws Exception {
        GroupFile.Read r = GroupFile.parse("groups:\n  give: {weight: 1}\n  ok: {weight: x, parents: [nobody], permissions: ['a b', good.one]}\n  empty: 5\n", RightsTest.NONE);
        assertEquals(r.problems.toString(), 5, r.problems.size());
        assertTrue(r.groups.get("ok").nodes.check("good.one"));
        assertNotNull(r.groups.get("default"));
        for (String bad : new String[] {"", "groups: 5", "groups:\n  a: {weight: 1"}) {
            try {
                GroupFile.parse(bad, RightsTest.NONE);
                throw new AssertionError("taken: " + bad);
            } catch (InvalidConfigurationException e) {
                assertNotNull(e);
            }
        }
    }
}
