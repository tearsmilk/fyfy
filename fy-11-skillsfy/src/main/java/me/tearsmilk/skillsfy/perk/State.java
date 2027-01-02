package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.logic.Pool;
import org.bukkit.Material;

import java.util.HashMap;
import java.util.Map;

/** What a player is doing with his perks now. Nothing of it is saved. Kept for an hour after he left, so that going out does not end a cooldown. */
final class State {

    final Pool pool;
    volatile long seen = System.currentTimeMillis();
    /** Block he broke last, for the wear of the tool that follows. */
    Material broken;
    /** Crops that go back into the earth: place and whether the seed is paid. */
    final Map<String, Boolean> replant = new HashMap<>();
    /** The right to fly was given by the double jump and must be taken back. */
    boolean flight;
    /** Attribute and what is added now. */
    final Map<String, Double> attributes = new HashMap<>();

    State(double energy) {
        pool = new Pool(energy, System.currentTimeMillis());
    }
}
