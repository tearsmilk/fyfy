package me.tearsmilk.volcanofy.terrain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** A weighted list of blocks. A name may be "NEW|OLD": the first one the server knows is used. */
public final class Mix {

    private final List<String> names = new ArrayList<>();
    private final List<Double> upTo = new ArrayList<>();
    private double total;

    /** Lines like "BASALT 3" or "CALCITE|DIORITE 2"; without a number the weight is 1. */
    public static Mix of(Collection<String> lines) {
        Mix m = new Mix();
        for (String line : lines) {
            String text = line.trim();
            double weight = 1;
            int space = text.lastIndexOf(' ');
            if (space > 0) {
                try {
                    weight = Double.parseDouble(text.substring(space + 1).replace(',', '.'));
                    text = text.substring(0, space).trim();
                } catch (NumberFormatException e) {
                    text = text.replace(" ", "");
                }
            }
            if (!text.isEmpty() && weight > 0 && weight < 1e6) {
                m.names.add(text.toUpperCase(Locale.ROOT));
                m.total += weight;
                m.upTo.add(m.total);
            }
        }
        return m;
    }

    public boolean isEmpty() {
        return names.isEmpty();
    }

    public List<String> names() {
        return Collections.unmodifiableList(names);
    }

    /** @param roll 0..1 */
    public String pick(double roll) {
        double at = roll * total;
        for (int i = 0; i < upTo.size(); i++) {
            if (at < upTo.get(i)) {
                return names.get(i);
            }
        }
        return names.get(names.size() - 1);
    }
}
