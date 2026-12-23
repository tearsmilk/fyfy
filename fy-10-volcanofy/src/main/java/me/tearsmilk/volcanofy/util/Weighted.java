package me.tearsmilk.volcanofy.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Random;

/** Random choice by weight. */
public final class Weighted<T> {

    private final List<T> items = new ArrayList<>();
    private final List<Double> weights = new ArrayList<>();
    private double total;

    /** Entries with a weight of zero or less are never picked and are not stored. */
    public Weighted<T> add(T item, double weight) {
        if (weight > 0 && !Double.isInfinite(weight)) {
            items.add(item);
            weights.add(weight);
            total += weight;
        }
        return this;
    }

    public T pick(Random random) {
        double roll = random.nextDouble() * total;
        for (int i = 0; i < items.size(); i++) {
            roll -= weights.get(i);
            if (roll < 0) {
                return items.get(i);
            }
        }
        return items.isEmpty() ? null : items.get(items.size() - 1);
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    public Collection<T> items() {
        return items;
    }

    public double share(T item) {
        int i = items.indexOf(item);
        return i < 0 || total <= 0 ? 0 : weights.get(i) / total;
    }
}
