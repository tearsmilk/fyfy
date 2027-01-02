package me.tearsmilk.relogfy.action;

import org.bukkit.Location;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class ActionsTest {

    @Test
    public void documentedLinesAreAccepted() {
        for (String line : new String[] {"[console] tempban {player} 10m Leaving", "[player] help", "[message] text",
                "[title] a|b|5|30|10", "[potion] speed 2 10", "[money] +50", "[money] -50 playerpoints", "[money] -10%",
                "[money] {time}", "[money] %some_value%", "[opponent:message] {player} ran", "[ Sound ] block.note_block.bass 1 1"}) {
            assertNull(line, Actions.problem(line));
        }
    }

    @Test
    public void placeAndValuesAreFilled() {
        String[] values = Actions.place(new Location(null, 1.5, 64, -0.5), "player", "Ann");
        assertEquals("Ann at 1 64 -1", Actions.replace("{player} at {x} {y} {z}", values));
    }

    @Test
    public void typosAreNamed() {
        for (String line : new String[] {"say hello", "[consol] say hi", "[opponent:msg] hi", "[message]", "[money] fifty",
                "[money] +10%", "[money] --5", "[console say hi"}) {
            assertNotNull(line, Actions.problem(line));
        }
    }
}
