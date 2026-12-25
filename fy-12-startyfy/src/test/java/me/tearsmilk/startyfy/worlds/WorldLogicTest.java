package me.tearsmilk.startyfy.worlds;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WorldLogicTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    private File put(String path, String text) throws IOException {
        File f = new File(dir.getRoot(), path);
        Files.createDirectories(f.getParentFile().toPath());
        Files.write(f.toPath(), text.getBytes("UTF-8"));
        return f;
    }

    private String text(String path) throws IOException {
        return new String(Files.readAllBytes(new File(dir.getRoot(), path).toPath()), "UTF-8");
    }

    @Test
    public void values() {
        assertEquals("on", Setting.PVP.parse("TRUE"));
        assertNull(Setting.PVP.parse("maybe"));
        assertEquals("5000", Setting.BORDER.parse("5000.0"));
        assertNull(Setting.BORDER.parse("NaN"));
        assertNull(Setting.BORDER.parse("0"));
        assertEquals("0.2", Setting.BORDER_DAMAGE.parse("0,2"));
        assertEquals("-10 20.5", Setting.BORDER_CENTER.parse("-10, 20.5"));
        assertNull(Setting.BORDER_CENTER.parse("10"));
        assertNull(Setting.LIMIT.parse("2.5"));
        assertEquals(Setting.BORDER_CENTER, Setting.of("border_center"));
        assertEquals(Kind.LARGE_BIOMES, Kind.of("large-biomes"));
        assertNull(Kind.of("moon"));
    }

    @Test
    public void oldFolia() {
        assertTrue(WorldsModule.old("1.20.4-R0.1-SNAPSHOT"));
        assertTrue(WorldsModule.old("1.19.4-R0.1-SNAPSHOT"));
        assertFalse(WorldsModule.old("1.21-R0.1-SNAPSHOT"));
        assertFalse(WorldsModule.old("1.21.11-R0.1-SNAPSHOT"));
        assertFalse(WorldsModule.old("26.3.build.31-stable"));
    }

    @Test
    public void ruleNames() {
        assertTrue(Rules.names("keepInventory").contains("keep_inventory"));
        assertTrue(Rules.names("keep_inventory").contains("keepInventory"));
        assertTrue(Rules.names("doDaylightCycle").contains("advance_time"));
        assertTrue(Rules.names("minecraft:advance_time").contains("doDaylightCycle"));
    }

    @Test
    public void whatTheOwnerWritesByHand() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("farm:\n  world: farm\n  kind: flat\n  seed: 12\n  settings: {pvp: off, border: 300, time: moon}\n  rules: {keepInventory: true}\n");
        List<String> wrong = new ArrayList<>();
        Realm r = Realm.read("farm", y.getConfigurationSection("farm"), wrong::add);
        assertTrue(r.off(Setting.PVP));
        assertEquals("300", r.get(Setting.BORDER));
        assertEquals("true", r.rules.get("keepInventory"));
        assertEquals(1, wrong.size());
        YamlConfiguration out = new YamlConfiguration();
        r.write(out.createSection("farm"));
        YamlConfiguration again = new YamlConfiguration();
        again.loadFromString(out.saveToString());
        Realm b = Realm.read("farm", again.getConfigurationSection("farm"), wrong::add);
        assertEquals(r.settings, b.settings);
        assertEquals(r.rules, b.rules);
        assertEquals(Long.valueOf(12), b.seed);
        assertEquals(Kind.FLAT, b.kind);
        assertEquals(1, wrong.size());
    }

    @Test
    public void findsTheMap() throws IOException {
        put("old/level.dat", "x");
        put("old/region/r.0.0.mca", "x");
        put("old/DIM-1/region/r.0.0.mca", "x");
        put("nether/DIM-1/region/r.0.0.mca", "x");
        put("nether/level.dat", "x");
        put("new/dimensions/minecraft/overworld/region/r.0.0.mca", "x");
        put("none/readme.txt", "x");
        File root = dir.getRoot();
        assertEquals(new File(root, "old"), Folders.map(new File(root, "old")));
        assertEquals(new File(root, "nether/DIM-1"), Folders.map(new File(root, "nether")));
        assertEquals(new File(root, "new/dimensions/minecraft/overworld"), Folders.map(new File(root, "new")));
        assertNull(Folders.map(new File(root, "none")));
    }

    @Test
    public void choresAreDoneOnceAndSurviveTrouble() throws IOException {
        put("src/level.dat", "level");
        put("src/uid.dat", "uid");
        put("src/region/r.0.0.mca", "map");
        put("src/playerdata/p.dat", "player");
        put("src/data/scoreboard.dat", "board");
        put("dest/region/r.9.9.mca", "begun by the server");
        put("gone/region/r.0.0.mca", "old");
        File root = dir.getRoot();
        List<String> log = new ArrayList<>();
        Chores c = new Chores(new File(root, "plugin"));
        c.copy(new File(root, "src"), new File(root, "dest"));
        c.remove(new File(root, "gone"), true);
        c.copy(new File(root, "missing"), new File(root, "later"));
        c.work(log::add);
        assertEquals("map", text("dest/region/r.0.0.mca"));
        assertFalse("what the server had begun is not mixed in", new File(root, "dest/region/r.9.9.mca").exists());
        for (String own : new String[] {"uid.dat", "level.dat", "playerdata", "data"}) {
            assertFalse(own, new File(root, "dest/" + own).exists());
        }
        assertFalse(new File(root, "gone").exists());
        String[] kept = new File(root, "plugin/world-backup").list();
        assertNotNull(kept);
        assertEquals(2, kept.length);
        assertTrue("the source stays", new File(root, "src/region/r.0.0.mca").exists());
        assertFalse(new File(root, "later").exists());
        put("missing/region/r.1.1.mca", "now it is there");
        Files.write(new File(root, "dest/region/r.0.0.mca").toPath(), "played".getBytes("UTF-8"));
        c.work(log::add);
        assertEquals("a chore that failed is done later", "now it is there", text("later/region/r.1.1.mca"));
        assertEquals("a chore that was done is not done again", "played", text("dest/region/r.0.0.mca"));
    }

    @Test
    public void aCopyThatWasCutOffIsNotUsed() throws IOException {
        put("src/region/r.0.0.mca", "map");
        put("dest.part/region/half.mca", "half");
        File root = dir.getRoot();
        Folders.copy(new File(root, "src"), new File(root, "dest"), false);
        assertFalse(new File(root, "dest/region/half.mca").exists());
        assertFalse(new File(root, "dest.part").exists());
    }

    @Test
    public void thingsFollowTheLicence() throws IOException {
        java.util.UUID a = new java.util.UUID(1, 1);
        java.util.UUID b = new java.util.UUID(2, 2);
        put(a + "/main.yml", "mine");
        put(a + "/build.yml", "mine too");
        put(b + "/main.yml", "of the licence before");
        Groups.move(dir.getRoot(), a, b);
        Groups.move(dir.getRoot(), a, b);
        assertEquals("mine", text(b + "/main.yml"));
        assertEquals("mine too", text(b + "/build.yml"));
        assertEquals("of the licence before", text(b + "/main.yml.before"));
        assertFalse(new File(dir.getRoot(), a.toString()).exists());
        Groups.move(dir.getRoot(), b, a);
        assertEquals("back after the unlink", "mine", text(a + "/main.yml"));
        assertEquals("build", Setting.GROUP.parse("Build"));
        assertNull(Setting.GROUP.parse("../x"));
    }

    @Test
    public void aLinkIsRemovedNotFollowed() throws IOException {
        put("keep/precious.txt", "x");
        put("w/region/r.mca", "x");
        File root = dir.getRoot();
        Files.createSymbolicLink(new File(root, "w/link").toPath(), new File(root, "keep").toPath());
        Folders.delete(new File(root, "w"));
        assertFalse(new File(root, "w").exists());
        assertTrue(new File(root, "keep/precious.txt").exists());
    }
}
