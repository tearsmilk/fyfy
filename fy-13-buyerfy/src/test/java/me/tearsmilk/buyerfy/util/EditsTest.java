package me.tearsmilk.buyerfy.util;

import org.junit.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class EditsTest {

    @Test
    public void valuesLookLikeWrittenByHand() {
        Map<String, Object> all = new LinkedHashMap<>();
        all.put("item", "saved:blade");
        all.put("match", "name");
        all.put("price", "50");
        all.put("other", "1.5-2");
        all.put("limit", 7);
        all.put("factor", 1.0);
        all.put("must", true);
        all.put("group", "no");
        assertEquals("{item: \"saved:blade\", match: name, price: 50, other: 1.5-2, limit: 7, factor: 1, must: true, group: \"no\"}", Edits.flow(all));
        assertEquals("[a, \"b c\"]", Edits.flow(Arrays.asList("a", "b c")));
    }
}
