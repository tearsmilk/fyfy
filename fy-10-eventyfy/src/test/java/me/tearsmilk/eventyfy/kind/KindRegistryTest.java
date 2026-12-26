package me.tearsmilk.eventyfy.kind;

import me.tearsmilk.eventyfy.event.EventType;
import me.tearsmilk.eventyfy.util.Problems;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class KindRegistryTest {

    private static final String V = "volcanoes:\n  a: {weight: 1}\n  b: {weight: 3}\n";
    private static final String T = "trees:\n  fir: {weight: 1}\n";

    private final Problems problems = new Problems("en_en");

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return y;
    }

    private KindRegistry registry(String volcanoes, String trees, String events) throws Exception {
        Map<EventType, ConfigurationSection> files = new EnumMap<>(EventType.class);
        files.put(EventType.VOLCANO, yaml(volcanoes));
        files.put(EventType.TREE, yaml(trees));
        KindRegistry r = new KindRegistry(e -> null);
        r.load(files, events == null ? null : yaml(events), problems);
        return r;
    }

    @Test
    public void bothEventsAndTheirKinds() throws Exception {
        KindRegistry r = registry(V, T, null);
        assertEquals(Arrays.asList(EventType.VOLCANO, EventType.TREE), r.events());
        assertEquals(3, r.all().size());
        assertEquals(EventType.TREE, r.get("FIR").event);
        assertNull(r.get("fir").eruption);
        assertNotNull(r.get("fir").presents);
        assertNull(r.get("a").presents);
        assertTrue(problems.list().toString(), problems.list().isEmpty());
    }

    @Test
    public void anEventThatIsOffDoesNotExist() throws Exception {
        KindRegistry r = registry(V, T, "tree: {enabled: false}");
        assertEquals(Collections.singletonList(EventType.VOLCANO), r.events());
        assertNull(r.get("fir"));
        assertNull(r.random(EventType.TREE, new Random(1)));
    }

    @Test
    public void theEventIsChosenByItsOwnWeight() throws Exception {
        KindRegistry r = registry(V, T, "volcano: {weight: 1}\ntree: {weight: 3}");
        Random random = new Random(7);
        int trees = 0;
        for (int i = 0; i < 4000; i++) {
            trees += r.random((LocalDate) null, random).event == EventType.TREE ? 1 : 0;
        }
        assertEquals(3000, trees, 150);
    }

    @Test
    public void datesOverNewYear() throws Exception {
        KindRegistry r = registry(V, T, "tree: {from: \"12-15\", to: \"01-15\"}\nvolcano: {weight: 0}");
        for (String day : new String[] {"2026-12-15", "2026-12-31", "2027-01-01", "2027-01-15"}) {
            assertEquals(day, "fir", r.random(LocalDate.parse(day), new Random(1)).id);
        }
        for (String day : new String[] {"2026-12-14", "2027-01-16", "2027-07-01"}) {
            assertNull(day, r.random(LocalDate.parse(day), new Random(1)));
        }
        assertEquals("fir", r.random((LocalDate) null, new Random(1)).id);
    }

    @Test
    public void datesInsideOneYear() {
        assertTrue(KindRegistry.within(LocalDate.parse("2026-06-01"), MonthDay.of(6, 1), MonthDay.of(6, 1)));
        assertFalse(KindRegistry.within(LocalDate.parse("2026-06-02"), MonthDay.of(6, 1), MonthDay.of(6, 1)));
        assertTrue(KindRegistry.within(LocalDate.parse("2026-06-02"), null, null));
    }

    @Test
    public void mistakesAreToldAndHarmNothing() throws Exception {
        KindRegistry r = registry(V + "  random: {}\n  tree: {}\n", "trees:\n  a: {}\n  fir: {}\n", "tree: {from: \"15 december\", to: \"01-15\"}");
        List<String> list = problems.list();
        assertEquals(list.toString(), 5, list.size()); // random, tree, a twice, a bad date, only one date
        assertEquals(EventType.VOLCANO, r.get("a").event);
        assertEquals("fir", r.random(EventType.TREE, new Random(1)).id);
    }

    @Test
    public void theBundledFilesHaveNoMistakes() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        Map<EventType, ConfigurationSection> files = new EnumMap<>(EventType.class);
        for (EventType e : EventType.values()) {
            files.put(e, YamlConfiguration.loadConfiguration(new File("src/main/resources/" + e.file)));
        }
        KindRegistry r = new KindRegistry(e -> null);
        r.load(files, config.getConfigurationSection("events"), problems);
        assertTrue(problems.list().toString(), problems.list().isEmpty());
        assertEquals(10, r.all(EventType.VOLCANO).size());
        assertFalse(r.all(EventType.TREE).isEmpty());
        assertEquals(2, r.events().size());
    }
}
