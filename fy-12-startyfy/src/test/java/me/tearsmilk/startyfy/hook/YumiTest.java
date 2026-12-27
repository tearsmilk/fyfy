package me.tearsmilk.startyfy.hook;

import me.tearsmilk.yumi.api.YumiApi;
import org.junit.Test;

import java.util.Arrays;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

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
    }
}
