package me.tearsmilk.rainfy.action;

import me.tearsmilk.rainfy.api.ActionKind;
import me.tearsmilk.rainfy.api.Trigger;
import me.tearsmilk.rainfy.util.Conf;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertTrue;

/** Every built-in name is described in README.md, and the names used by the bundled rains exist. */
public class NamesTest {

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /** The names as they stand in the source: registering them for real needs a server. */
    private static ActionRegistry registry() throws Exception {
        ActionRegistry r = new ActionRegistry();
        for (String file : new String[] {"CoreActions", "CoreConditions", "MoreActions"}) {
            Matcher m = Pattern.compile("r\\.(action|condition)\\(\"([^\"]+)\"")
                    .matcher(read(new File("src/main/java/me/tearsmilk/rainfy/action/" + file + ".java")));
            while (m.find()) {
                if (m.group(1).equals("action")) {
                    r.action(m.group(2), ActionKind.SERVER, (c, args) -> { });
                } else {
                    r.condition(m.group(2), (c, args) -> true);
                }
            }
        }
        return r;
    }

    @Test
    public void bundledRainsUseExistingNames() throws Exception {
        ActionRegistry registry = registry();
        List<String> problems = new ArrayList<>();
        for (File file : new File("src/main/resources/rains").listFiles()) {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(file);
            Conf rain = Conf.of(yaml, t -> t);
            StepParser parser = new StepParser(problems::add);
            for (String trigger : rain.sub("triggers").map().keySet()) {
                for (Object block : rain.sub("triggers").list(trigger)) {
                    Conf c = Conf.from(block);
                    registry.validate(parser.list(c.has("every") || c.has("at") ? c.raw("do") : block, file.getName() + " " + trigger), problems::add);
                }
            }
            Conf types = rain.sub("drops").sub("types");
            for (String drop : types.map().keySet()) {
                for (String key : new String[] {"on-spawn", "on-land", "on-pickup", "on-hit"}) {
                    registry.validate(parser.list(types.sub(drop).raw(key), file.getName() + " " + drop + " " + key), problems::add);
                }
            }
        }
        assertTrue(problems.toString(), problems.isEmpty());
    }

    @Test
    public void readmeNamesEverything() throws Exception {
        String readme = read(new File("README.md"));
        List<String> names = new ArrayList<>(registry().actionNames());
        names.addAll(registry().conditionNames());
        for (Trigger t : Trigger.values()) {
            names.add(t.key());
        }
        for (String name : names) {
            assertTrue(name, readme.matches("(?s).*`" + name + "[` ].*"));
        }
        for (File event : new File("src/main/java/me/tearsmilk/rainfy/api/event").listFiles()) {
            String name = event.getName().replace(".java", "");
            assertTrue(name, name.equals("RainEvent") || readme.contains("`" + name + "`" + (read(event).contains("implements Cancellable") ? "*" : "")));
        }
    }
}
