package me.tearsmilk.relogfy;

import me.tearsmilk.relogfy.api.LeaveKind;
import me.tearsmilk.relogfy.api.LeaveMode;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The files that go out with the plugin agree with the code and with each other. */
public class ConfigTest {

    private static String text(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    private static YamlConfiguration yaml(String name) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + name));
    }

    /** Warnings given while this change of the bundled config is read. */
    private static List<String> warnings(String path, Object value) {
        YamlConfiguration own = new YamlConfiguration();
        own.setDefaults(yaml("config.yml"));
        if (path != null) {
            own.set(path, value);
        }
        List<String> out = new ArrayList<>();
        Logger log = Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        log.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                out.add(record.getMessage());
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        });
        new Settings(own, log);
        return out;
    }

    @Test
    public void bundledConfigIsClean() {
        assertEquals(Collections.emptyList(), warnings(null, null));
    }

    /** The first line of defence is the default of the bundled file, not of the code. */
    @Test
    public void deletedLinesKeepTheirBundledValue() {
        YamlConfiguration own = new YamlConfiguration();
        own.setDefaults(yaml("config.yml"));
        own.set("leave.quit.money", true);
        Settings s = new Settings(own, Logger.getAnonymousLogger());
        assertEquals(LeaveMode.KILL, s.leave.get(LeaveKind.QUIT).mode);
        assertEquals("10%", s.fine);
        assertEquals(3, s.cooldowns.size()); // the totem has no limit, the pearl is only an example
        assertFalse(s.elytra);
    }

    @Test
    public void typosAreReported() {
        String[][] typos = {{"tag.mobs", "all"}, {"tag.time-permissions", "biggest"}, {"leave.quit.mode", "kil"},
                {"leave.npc.after", "die"}, {"combat.commands.mode", "block"}, {"display.bossbar.style", "ROUND"},
                {"combat.regions.wall.material", "GLAS"}, {"combat.cooldowns.chorus.item", "CHORUS"}};
        for (String[] t : typos) {
            List<String> w = warnings(t[0], t[1]);
            assertEquals(t[0], 1, w.size());
        }
        assertEquals(1, warnings("combat.teleports.denied-causes", Collections.singletonList("COMAND")).size());
        assertEquals(1, warnings("combat.containers.denied", Collections.singletonList("CHESTS")).size());
        assertEquals(0, warnings("combat.teleports.denied-causes", Collections.singletonList("consumable_effect")).size());
    }

    @Test
    public void bothLanguagesHaveTheSameLines() {
        YamlConfiguration ru = yaml("messages_ru_ru.yml");
        YamlConfiguration en = yaml("messages_en_en.yml");
        assertEquals(ru.getKeys(true), en.getKeys(true));
        for (String key : ru.getKeys(true)) {
            Object r = ru.get(key);
            if (!(r instanceof ConfigurationSection)) {
                assertEquals(key, marks(String.valueOf(r)), marks(String.valueOf(en.get(key))));
            }
        }
    }

    private static List<String> marks(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("\\{[a-z-]+}").matcher(text);
        while (m.find()) {
            out.add(m.group());
        }
        Collections.sort(out);
        return out;
    }

    /** &8 cannot be read on a dark background: only for brackets, lines and dashes. */
    @Test
    public void darkGreyCarriesNoInformation() {
        for (String file : new String[] {"messages_ru_ru.yml", "messages_en_en.yml"}) {
            YamlConfiguration yaml = yaml(file);
            for (String key : yaml.getKeys(true)) {
                Matcher m = Pattern.compile("&8((?:&[lmnokr])*[^&<]*)").matcher(String.valueOf(yaml.get(key)));
                while (!(yaml.get(key) instanceof ConfigurationSection) && m.find()) {
                    String shown = m.group(1).replaceAll("&[lmnokr]", "").replace("{bar}", "");
                    assertTrue(file + " " + key + ": " + shown, shown.matches("[^\\p{L}\\p{N}{}]*"));
                }
            }
        }
    }

    @Test
    public void readmeNamesEveryPermissionPlaceholderAndEvent() throws Exception {
        String readme = text("README.md");
        YamlConfiguration plugin = new YamlConfiguration();
        plugin.options().pathSeparator('/'); // the names have dots
        plugin.loadFromString(text("src/main/resources/plugin.yml").replace("${project.version}", "test"));
        for (String node : plugin.getConfigurationSection("permissions").getKeys(false)) {
            String shown = node.startsWith("relogfy.bypass.") ? node.substring("relogfy.bypass".length()) : node;
            assertTrue(node, node.equals("relogfy.*") || readme.contains("`" + shown + "`"));
        }
        String code = text("src/main/java/me/tearsmilk/relogfy/hook/PapiExpansion.java");
        Matcher m = Pattern.compile("case \"([a-z_]+)\"").matcher(code);
        int count = 0;
        while (m.find()) {
            count++;
            assertTrue(m.group(1), readme.contains("%relogfy_" + m.group(1) + "%"));
        }
        assertTrue("placeholders found in the code", count > 8);
        for (File f : new File("src/main/java/me/tearsmilk/relogfy/api").listFiles()) {
            String name = f.getName().replace(".java", "");
            assertTrue(name, !name.endsWith("Event") || readme.contains("`" + name + "`"));
        }
    }

    @Test
    public void messagesUsedInTheCodeExist() throws IOException {
        YamlConfiguration ru = yaml("messages_ru_ru.yml");
        List<File> files = new ArrayList<>();
        collect(new File("src/main/java"), files);
        int count = 0;
        for (File f : files) {
            Matcher m = Pattern.compile("\"((?:command|leave|denied|tag|display|kill)\\.[a-z.-]*[a-z])\"").matcher(text(f.getPath()));
            while (m.find()) {
                boolean setting = yaml("config.yml").contains(m.group(1));
                assertTrue(f.getName() + " " + m.group(1), setting || ru.contains(m.group(1)));
                count++;
            }
        }
        assertTrue(count > 30);
    }

    private static void collect(File dir, List<File> out) {
        for (File f : dir.listFiles()) {
            if (f.isDirectory()) {
                collect(f, out);
            } else {
                out.add(f);
            }
        }
    }
}
