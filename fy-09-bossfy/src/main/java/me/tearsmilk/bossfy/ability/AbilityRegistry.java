package me.tearsmilk.bossfy.ability;

import me.tearsmilk.bossfy.util.Params;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** Names of abilities for bosses.yml. */
public final class AbilityRegistry {

    private final Map<String, Function<Params, Ability>> known = new LinkedHashMap<>();

    /**
     * @param reader makes the ability from its settings. It must not throw for wrong settings:
     *               {@link Params} reports them and gives the default.
     */
    public void register(String type, Function<Params, Ability> reader) {
        if (known.put(type.toLowerCase(Locale.ROOT), reader) != null) {
            throw new IllegalArgumentException("The ability " + type + " is registered twice");
        }
    }

    public List<String> types() {
        return new ArrayList<>(known.keySet());
    }

    /** Null when the type is unknown; that is reported. */
    public Ability create(String type, Params p) {
        Function<Params, Ability> reader = known.get(type);
        if (reader == null) {
            p.problem("unknown ability type '" + type + "', known: " + String.join(", ", known.keySet()));
            return null;
        }
        try {
            return reader.apply(p);
        } catch (RuntimeException | LinkageError e) {
            p.problem("the ability is left out: " + e);
            return null;
        }
    }
}
