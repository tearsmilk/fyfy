package me.tearsmilk.systematic.trap;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class JournalTest {

    @Test
    public void roundTrip() throws Exception {
        UUID owner = UUID.randomUUID();
        Trap a = new Trap("ab12cd34", "world", owner, Box.around(0, -60, 0, 7, 7), 1234567890123L,
                List.of(new Trap.Placed(-3, -61, 0, "minecraft:air", "minecraft:obsidian"), new Trap.Placed(1, -60, 3, "minecraft:tall_grass[half=lower]", "minecraft:oak_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]"),
                        new Trap.Placed(1, -59, 3, "minecraft:tall_grass[half=upper]", "minecraft:obsidian")),
                List.of(new Trap.Near(4, -60, 0, "minecraft:oak_fence[east=false,north=false,south=false,waterlogged=false,west=false]")));
        Trap b = new Trap("ffff0000", "world_nether", owner, Box.around(100, 70, 100, 7, 7), 5L, List.of(), List.of());
        String text = Journal.write(List.of(a, b));
        List<String> problems = new ArrayList<>();
        List<Trap> back = Journal.read(text, problems);
        assertTrue(problems.toString(), problems.isEmpty());
        assertEquals(List.of(a, b), back);
    }

    @Test
    public void aBrokenTrapIsLeftOutTheOthersStay() throws Exception {
        String text = "traps:\n  x:\n    world: w\n    owner: nope\n    box: 0 0 0 1 1 1\n  y:\n    world: w\n    owner: " + UUID.randomUUID()
                + "\n    box: 0 0 0 6 6 6\n    until: 1\n    placed: ['1 2 3 minecraft:air minecraft:obsidian']\n";
        List<String> problems = new ArrayList<>();
        List<Trap> back = Journal.read(text, problems);
        assertEquals(1, back.size());
        assertEquals("y", back.get(0).id());
        assertEquals(1, problems.size());
        assertEquals(0, Journal.read("", problems).size());
    }
}
