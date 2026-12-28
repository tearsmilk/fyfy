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

    /** Eight gradients, none of them bold, and nothing in them yet. */
    @Test
    public void theGroupsOfTheJar() throws Exception {
        Groups all = read(jar());
        String[] ids = {"hype", "succub", "demon", "wizard", "crystal", "holly", "aura", "chaos", "default"};
        String[] names = {"ʜʏᴘᴇ", "ꜱᴜᴄᴄᴜʙ", "ᴅᴇᴍᴏɴ", "ᴡɪᴢᴀʀᴅ", "ᴄʀʏꜱᴛᴀʟ", "ʜᴏʟʟʏ", "ᴀᴜʀᴀ", "ᴄʜᴀᴏꜱ"};
        int i = 0;
        for (Group g : all.all()) {
            assertEquals(ids[i], g.id);
            assertTrue(g.nodes.own.isEmpty());
            if (i < 8) {
                assertEquals(i == 7 ? 5 : 70 - 10 * i, g.weight);
                String shown = Colors.parse(g.display);
                assertEquals(names[i], shown.replaceAll("§.", ""));
                assertFalse("bold: " + shown, shown.contains("§l"));
                assertEquals("a colour for every letter", names[i].length() + 1, shown.split("§x").length);
                assertFalse(shown.substring(0, 14).equals(shown.substring(15, 29)));
            }
            i++;
        }
        assertEquals(9, i);
        assertTrue("nothing to upgrade in the file of the jar", GroupFile.upgrade(jar()) == jar() || GroupFile.upgrade(jar()).equals(jar()));
    }

    /** The groups.yml of the previous jar: the 7 groups, no version. */
    private static String previous() throws Exception {
        String now = jar();
        int a = now.indexOf("  # Стартовая группа.\n");
        int b = now.indexOf("  aura:");
        String head = "# Версия файла: по ней Yumi добавляет новые группы один раз. Не меняй.\ngroups-version: 2\n\n";
        return (now.substring(0, a) + now.substring(b)).replace(head, "");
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
        assertTrue(kept.contains("groups-version: 2"));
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
