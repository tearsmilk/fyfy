package me.tearsmilk.relogfy.util;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class SystematicTest {

    @Test
    public void withoutTheServerNothingIsATag() {
        assertFalse(Systematic.isTitleTag(null));
        assertFalse(Systematic.isPebble(null));
    }

    @Test
    public void tagsStayWhenHeLosesHisItems() {
        String[] inv = {"sword", null, "tag:king", "bread", "tag:loli"};
        assertEquals(Arrays.asList(0, 3), Systematic.lost(inv, s -> s.startsWith("tag:")));
        assertEquals(Collections.emptyList(), Systematic.lost(new String[] {null, "tag:x"}, s -> s.startsWith("tag:")));
    }

    @Test
    public void aBodyNeverDropsTags() {
        List<String> copied = Arrays.asList("sword", "tag:king", "pebble", "bread");
        // Systematic has dropped the pebbles at the quit: the body does not drop them again
        assertEquals(Arrays.asList("sword", "bread"), Systematic.drops(copied, s -> s.startsWith("tag:"), s -> s.startsWith("pebble"), Collections.emptyList()));
        // they are still in his inventory (drop-on-quit is off): the body drops what is there
        assertEquals(Arrays.asList("sword", "bread", "pebble2"), Systematic.drops(copied, s -> s.startsWith("tag:"), s -> s.startsWith("pebble"), Collections.singletonList("pebble2")));
    }
}
