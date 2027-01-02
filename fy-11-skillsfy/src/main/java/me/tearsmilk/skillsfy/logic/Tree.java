package me.tearsmilk.skillsfy.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The rules for taking perks: what it needs, what it costs, whether it can be done now. */
public final class Tree {

    /** One perk as far as the rules are concerned. */
    public static final class Node {
        public final String id;
        public final String skill;
        public final int max;
        /** Skill level for the first level of the perk, and what every next one adds. */
        public final int level;
        public final int levelStep;
        public final Scale cost;
        /** Other perks and the level they need. */
        public final Map<String, Integer> requires;

        public Node(String id, String skill, int max, int level, int levelStep, Scale cost, Map<String, Integer> requires) {
            this.id = id;
            this.skill = skill;
            this.max = max;
            this.level = level;
            this.levelStep = levelStep;
            this.cost = cost;
            this.requires = Collections.unmodifiableMap(new LinkedHashMap<>(requires));
        }

        public int cost(int perkLevel) {
            return (int) Math.max(0, Math.round(cost.at(perkLevel, max)));
        }

        public int levelFor(int perkLevel) {
            return level + levelStep * (perkLevel - 1);
        }

        /** Points for all levels up to this one. */
        public int spent(int perkLevel) {
            int sum = 0;
            for (int i = 1; i <= Math.min(max, perkLevel); i++) {
                sum += cost(i);
            }
            return sum;
        }
    }

    public enum State { FULL, CAN, LOCKED }

    /** What the player sees about a perk. */
    public static final class View {
        public final Node node;
        public final int taken;
        public final State state;
        /** What is missing, 0 and empty when nothing. */
        public final int needLevel;
        public final int needPoints;
        public final Map<String, Integer> needPerks;
        /** Price of the next level, 0 at the end. */
        public final int cost;

        View(Node node, int taken, int needLevel, int needPoints, Map<String, Integer> needPerks, int cost) {
            this.node = node;
            this.taken = taken;
            this.needLevel = needLevel;
            this.needPoints = needPoints;
            this.needPerks = needPerks;
            this.cost = cost;
            this.state = taken >= node.max ? State.FULL : needLevel == 0 && needPoints == 0 && needPerks.isEmpty() ? State.CAN : State.LOCKED;
        }
    }

    private Tree() {
    }

    /** @param taken levels of the perks of the player @param skillLevel level of the skill of this perk @param points free points */
    public static View view(Node node, Map<String, Integer> taken, int skillLevel, int points) {
        int have = Math.max(0, taken.getOrDefault(node.id, 0));
        if (have >= node.max) {
            return new View(node, have, 0, 0, Collections.emptyMap(), 0);
        }
        int cost = node.cost(have + 1);
        int level = node.levelFor(have + 1);
        Map<String, Integer> missing = new LinkedHashMap<>();
        node.requires.forEach((id, n) -> {
            if (taken.getOrDefault(id, 0) < n) {
                missing.put(id, n);
            }
        });
        return new View(node, have, skillLevel < level ? level : 0, points < cost ? cost - points : 0, missing, cost);
    }

    /** Points spent on the perks of a skill. */
    public static int spent(Map<String, Node> all, Map<String, Integer> taken, String skill) {
        int sum = 0;
        for (Map.Entry<String, Integer> e : taken.entrySet()) {
            Node n = all.get(e.getKey());
            if (n != null && n.skill.equals(skill)) {
                sum += n.spent(e.getValue());
            }
        }
        return sum;
    }

    /**
     * Mistakes that would make a perk impossible to take.
     * @return one line for each
     */
    public static List<String> check(Map<String, Node> all) {
        List<String> out = new ArrayList<>();
        for (Node n : all.values()) {
            n.requires.forEach((id, level) -> {
                Node other = all.get(id);
                if (other == null) {
                    out.add(n.id + ": requires \"" + id + "\", there is no such perk");
                } else if (level > other.max || level < 1) {
                    out.add(n.id + ": requires level " + level + " of \"" + id + "\", it has " + other.max);
                }
            });
            if (circle(all, n.id, n.id, 0)) {
                out.add(n.id + ": requires itself through other perks");
            }
        }
        return out;
    }

    private static boolean circle(Map<String, Node> all, String start, String at, int depth) {
        Node n = all.get(at);
        if (n == null || depth > all.size()) {
            return false;
        }
        for (String id : n.requires.keySet()) {
            if (id.equals(start) || circle(all, start, id, depth + 1)) {
                return true;
            }
        }
        return false;
    }
}
