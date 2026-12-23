package me.tearsmilk.bossfy.service;

import me.tearsmilk.bossfy.boss.DamageLedger;
import me.tearsmilk.bossfy.util.Params;
import me.tearsmilk.bossfy.util.Problems;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ServiceTest {

    private static Params yaml(String text, Problems problems) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return new Params(y, "test", problems);
    }

    @Test
    public void halfAWriteIsNotRead() throws IOException {
        File f = File.createTempFile("bossfy", ".log");
        assertTrue(f.delete());
        Journal j = new Journal(f);
        j.append(Arrays.asList("a", "b"));
        Files.write(f.toPath(), "c\nd".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        assertEquals(Arrays.asList("a", "b"), j.read());
        j.rewrite(j.read());
        j.append(Collections.singletonList("e"));
        assertEquals(Arrays.asList("a", "b", "e"), j.read());
        assertTrue(f.delete());
    }

    @Test
    public void fieldsSurviveTabsAndLineBreaks() {
        String[] in = {"+", "a\tb", "c\nd", "back\\slash\\t", "", "Маршал"};
        assertArrayEquals(in, Journal.fields(Journal.line((Object[]) in)));
        assertEquals(-1, Journal.line((Object[]) in).indexOf('\n'));
    }

    @Test
    public void claimSurvivesTheFile() {
        Claim c = new Claim("id", UUID.randomUUID(), Claim.Kind.MONEY, "12.5", "vault", "&cBoss", 42, "l\tx");
        Claim r = Claim.read(Journal.fields(c.line()));
        assertEquals(c.line(), r.line());
        assertEquals(12.5, r.amount(), 0);
    }

    @Test
    public void everythingIsSharedByDamage() throws InvalidConfigurationException {
        Problems problems = new Problems("en_en");
        Loot l = new Loot(n -> null, yaml("money: {pool: 1000, per-fighter: 100, max: 1150}\nitems: {rolls: 9, per-fighter: 3, list: [{money: 1}]}\n"
                + "top: {1: [{command: first}], 3: [{command: third}]}\nlast-hit: [{command: last}]\neveryone: [{command: never, chance: 0}]", problems));
        assertEquals(problems.list().toString(), 0, problems.list().size());
        DamageLedger d = new DamageLedger(1000);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        d.hit(a, "A", 600);
        d.hit(b, "B", 300);
        d.hit(c, "C", 100);
        double sum = 0;
        double rolls = 0;
        for (int i = 0; i < 400; i++) {
            Map<UUID, List<Loot.Prize>> got = l.roll(d.ranking(), c, new Random(i));
            assertEquals(690, got.get(a).get(0).amount, 0.011); // 1200 is cut to 1150
            sum = 0;
            for (List<Loot.Prize> mine : got.values()) {
                sum += mine.get(0).amount;
                rolls += mine.stream().filter(p -> p.entry != null && p.entry.money != null).count();
            }
            assertTrue("sum " + sum, sum <= 1150.0001 && sum > 1149.9);
            assertEquals("first", got.get(a).get(got.get(a).size() - 1).entry.command);
            assertEquals("last", got.get(c).get(got.get(c).size() - 1).entry.command);
            assertEquals("third", got.get(c).get(got.get(c).size() - 2).entry.command);
            assertTrue(got.get(b).stream().allMatch(p -> p.entry == null || p.entry.money != null));
        }
        assertEquals(15, rolls / 400, 0.2);
    }

    @Test
    public void theFirstSourceThatHasABlockWins() throws InvalidConfigurationException {
        Problems problems = new Problems("en_en");
        Loot l = new Loot(n -> null, yaml("money: {pool: 5}", problems), yaml("money: {pool: 9, per-fighter: 9}\nlast-hit: [{money: 3}]\nlat-hit: []", problems));
        assertEquals(5, l.pool(4), 0);
        assertEquals(1, l.lastHit.size());
        assertEquals(problems.list().toString(), 1, problems.list().size());
        assertTrue(problems.list().get(0).contains("last-hit"));
    }

    @Test
    public void mistakesAreReported() throws InvalidConfigurationException {
        Problems problems = new Problems("en_en");
        new Loot(n -> null, yaml("everyone: [{money: 5, command: x}, {money: \"9-2\"}, {amount: 3}]", problems));
        assertEquals(problems.list().toString(), 3, problems.list().size());
    }

    /** Both languages have the same keys, and none of them was read as true or false. */
    @Test
    public void languagesMatch() throws IOException {
        YamlConfiguration ru = text("messages_ru_ru.yml");
        YamlConfiguration en = text("messages_en_en.yml");
        assertEquals(ru.getKeys(true), en.getKeys(true));
        assertTrue(ru.getKeys(true).stream().noneMatch(k -> k.contains("true") || k.contains("false")));
        for (YamlConfiguration y : Arrays.asList(ru, en)) {
            assertTrue("dark grey text", !y.saveToString().contains("&8"));
        }
    }

    private static YamlConfiguration text(String name) throws IOException {
        try (InputStreamReader in = new InputStreamReader(ServiceTest.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(in);
        }
    }
}
