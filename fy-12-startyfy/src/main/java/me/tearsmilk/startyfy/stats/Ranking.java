package me.tearsmilk.startyfy.stats;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** Everybody in the order of one number, the most first. Never changes. No Bukkit. */
final class Ranking {

    static final Ranking EMPTY = new Ranking(Collections.emptyList());

    static final class Place {
        final UUID id;
        final String name;
        final long value;
        /** From 1; equal numbers share the place of the first of them: 1, 2, 2, 4. */
        int rank;

        Place(UUID id, String name, long value) {
            this.id = id;
            this.name = name;
            this.value = value;
        }
    }

    final List<Place> places;
    private final Map<UUID, Integer> of = new HashMap<>();

    private Ranking(List<Place> places) {
        this.places = places;
        for (int i = 0; i < places.size(); i++) {
            Place p = places.get(i);
            p.rank = i > 0 && places.get(i - 1).value == p.value ? places.get(i - 1).rank : i + 1;
            of.put(p.id, p.rank);
        }
    }

    /** Who has nothing, has no name or is not wanted is left out. Equal ones stand in the order of their names. */
    static Ranking of(Map<UUID, Long> values, Function<UUID, String> names, Set<String> without) {
        List<Place> all = new ArrayList<>();
        values.forEach((id, value) -> {
            String name = value > 0 ? names.apply(id) : null;
            if (name != null && !without.contains(name.toLowerCase(java.util.Locale.ROOT))) {
                all.add(new Place(id, name, value));
            }
        });
        all.sort((a, b) -> a.value != b.value ? Long.compare(b.value, a.value) : a.name.compareToIgnoreCase(b.name) != 0 ? a.name.compareToIgnoreCase(b.name) : a.id.compareTo(b.id));
        return new Ranking(all);
    }

    /** From 1, shared by equal numbers; 0 = not in it. */
    int rank(UUID id) {
        return of.getOrDefault(id, 0);
    }

    /** By line from 1 (not by shared place); null when nobody is there. */
    Place at(int place) {
        return place >= 1 && place <= places.size() ? places.get(place - 1) : null;
    }

    int pages(int size) {
        return Math.max(1, (places.size() + size - 1) / size);
    }
}
