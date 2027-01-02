package me.tearsmilk.startyfy.hook;

import me.tearsmilk.yumi.api.YumiApi;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

public class YumiTest {

    @Test
    public void namesOfTheApi() {
        assertEquals("me.tearsmilk.yumi.api.YumiApi", Yumi.API);
        assertEquals("me.tearsmilk.yumi.api.GroupChangeEvent", Yumi.EVENT);
        assertEquals(YumiApi.class.getName(), Yumi.API);
    }

    @Test
    public void readsGroupPrefixWeight() throws Exception {
        Yumi.Api a = new Yumi.Api(null, getClass().getClassLoader());
        UUID hype = new UUID(1, 1);
        UUID plain = new UUID(1, 2);
        YumiApi.GROUP.put(hype, "hype");
        YumiApi.PREFIX.put(hype, "\u00a7x\u00a7f\u00a7f\u00a70\u00a70\u00a7a\u00a7aH \u00a7f");
        Ranks r = Yumi.read(a, hype);
        assertEquals("hype", r.group);
        assertEquals("\u00a7dHYPE", r.title);
        assertEquals("\u00a7x\u00a7f\u00a7f\u00a70\u00a70\u00a7a\u00a7aH \u00a7f", r.prefix);
        assertEquals(70, r.weight);
        assertEquals(Ranks.Source.YUMI, r.source);
        assertNull("default without a prefix: the next source decides", Yumi.read(a, plain));
        assertEquals(Arrays.asList("hype", "succub", "demon", "wizard", "crystal", "holly", "aura", "default"), Yumi.groups(a));
        YumiApi.ready = false;
        try {
            assertEquals(false, Yumi.ready(a));
        } finally {
            YumiApi.ready = true;
        }
        assertNull(Yumi.read(null, hype));
        Map<String, Long> owned = new HashMap<>();
        owned.put("qwerty", 0L);
        owned.put("crystal", 5000L);
        owned.put("aura", 1000L);
        YumiApi.OWNED.put(hype, owned);
        assertTrue("for ever", Yumi.has(a, hype, "qwerty", 2000));
        assertTrue("timed, not over", Yumi.has(a, hype, "Crystal", 2000));
        assertFalse("over", Yumi.has(a, hype, "aura", 2000));
        assertFalse(Yumi.has(a, hype, "hype", 2000));
        assertFalse(Yumi.has(null, hype, "qwerty", 2000));
    }

    /** qwerty has the most weight (its prefix wins), but its tab place puts it between demon and succub. */
    @Test
    public void theTabOrder() throws Exception {
        java.util.List<String> all = Arrays.asList("qwerty", "hype", "succub", "demon", "wizard", "crystal", "holly", "wipe", "aura", "chaos", "default");
        java.util.Map<String, Integer> tab = new java.util.HashMap<>();
        int[] places = {55, 70, 60, 50, 40, 30, 20, 15, 10, 5, 0};
        for (int i = 0; i < all.size(); i++) {
            tab.put(all.get(i), places[i]);
        }
        assertEquals(Arrays.asList("hype", "succub", "qwerty", "demon", "wizard", "crystal", "holly", "wipe", "aura", "chaos", "default"), Yumi.byTab(all, tab::get));
        assertEquals("without places the order stays", all, Yumi.byTab(all, g -> 0));
        assertEquals("a Yumi without tab places", null, new Yumi.Api(null, getClass().getClassLoader()).tab);
    }
}
