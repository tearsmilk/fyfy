package me.tearsmilk.startyfy.axe;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Which blocks to touch. "stone,dirt" either of them; "!air" all but; "##wool" a group; "#solid", "#liquid", "#existing";
 * "oak_stairs" in any position, "oak_stairs[half=top]" only such ones; "%30" three of ten; ">grass_block" what lies on grass,
 * "<stone" what lies under stone. Several masks with & between them all have to match.
 */
public abstract class Mask {

    /** The blocks of one column. */
    public interface Column {
        State get(int y);
    }

    public static final Mask ALL = new Mask() {
        @Override
        public boolean test(Column c, int x, int y, int z) {
            return true;
        }
    };

    public abstract boolean test(Column c, int x, int y, int z);

    public Mask and(Mask other) {
        if (this == ALL) {
            return other;
        }
        if (other == null || other == ALL) {
            return this;
        }
        Mask one = this;
        return new Mask() {
            @Override
            public boolean test(Column c, int x, int y, int z) {
                return one.test(c, x, y, z) && other.test(c, x, y, z);
            }
        };
    }

    public static Mask parse(String text, Blocks blocks) throws Pattern.Wrong {
        Mask all = ALL;
        for (String part : text.split("[& ]+")) {
            if (!part.isEmpty()) {
                all = all.and(any(part, blocks));
            }
        }
        if (all == ALL) {
            throw new Pattern.Wrong("empty", text);
        }
        return all;
    }

    private static Mask any(String text, Blocks blocks) throws Pattern.Wrong {
        if (text.startsWith("!")) { // "!stone,dirt" is neither of them
            Mask not = any(text.substring(1), blocks);
            return new Mask() {
                @Override
                public boolean test(Column c, int x, int y, int z) {
                    return !not.test(c, x, y, z);
                }
            };
        }
        List<Mask> parts = new ArrayList<>();
        for (String word : Pattern.split(text)) {
            parts.add(one(word, blocks));
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        Mask[] all = parts.toArray(new Mask[0]);
        return new Mask() {
            @Override
            public boolean test(Column c, int x, int y, int z) {
                for (Mask m : all) {
                    if (m.test(c, x, y, z)) {
                        return true;
                    }
                }
                return false;
            }
        };
    }

    private static Mask one(String word, Blocks blocks) throws Pattern.Wrong {
        if (word.isEmpty()) {
            throw new Pattern.Wrong("empty", word);
        }
        if (word.startsWith("!")) {
            return any(word, blocks);
        }
        if (word.startsWith(">") || word.startsWith("<")) {
            Mask other = one(word.substring(1), blocks);
            int dy = word.startsWith(">") ? -1 : 1;
            return new Mask() {
                @Override
                public boolean test(Column c, int x, int y, int z) {
                    return other.test(c, x, y + dy, z);
                }
            };
        }
        if (word.startsWith("%")) {
            double part;
            try {
                part = Double.parseDouble(word.substring(1)) / 100;
            } catch (NumberFormatException e) {
                throw new Pattern.Wrong("percent", word);
            }
            if (!(part > 0 && part <= 1)) {
                throw new Pattern.Wrong("percent", word);
            }
            long seed = System.nanoTime();
            return new Mask() { // the same answer for the same block during one action
                @Override
                public boolean test(Column c, int x, int y, int z) {
                    return new SplittableRandom(seed ^ x * 341873128712L ^ z * 132897987541L ^ y * 42317861L).nextDouble() < part;
                }
            };
        }
        if (word.startsWith("##")) {
            String tag = word.substring(2);
            if (!blocks.isTag(tag)) {
                throw new Pattern.Wrong("tag", word);
            }
            return new Mask() {
                @Override
                public boolean test(Column c, int x, int y, int z) {
                    return Boolean.TRUE.equals(blocks.tagged(c.get(y), tag));
                }
            };
        }
        switch (word.toLowerCase(java.util.Locale.ROOT)) {
            case "#existing":
                return new Mask() {
                    @Override
                    public boolean test(Column c, int x, int y, int z) {
                        return !c.get(y).isAir();
                    }
                };
            case "#solid":
                return new Mask() {
                    @Override
                    public boolean test(Column c, int x, int y, int z) {
                        return blocks.solid(c.get(y));
                    }
                };
            case "#liquid":
                return new Mask() {
                    @Override
                    public boolean test(Column c, int x, int y, int z) {
                        return blocks.liquid(c.get(y));
                    }
                };
            case "air":
                return new Mask() {
                    @Override
                    public boolean test(Column c, int x, int y, int z) {
                        return c.get(y).isAir();
                    }
                };
            default:
        }
        if (word.startsWith("#")) {
            throw new Pattern.Wrong("tag", word);
        }
        State s = Pattern.found(word, blocks);
        Map<String, String> wanted;
        try {
            wanted = State.of(word).properties(); // only what was typed counts
        } catch (IllegalArgumentException e) {
            throw new Pattern.Wrong("block", word);
        }
        return new Mask() {
            @Override
            public boolean test(Column c, int x, int y, int z) {
                State now = c.get(y);
                if (!now.type.equals(s.type)) {
                    return false;
                }
                for (Map.Entry<String, String> e : wanted.entrySet()) {
                    if (!e.getValue().equals(now.get(e.getKey()))) {
                        return false;
                    }
                }
                return true;
            }
        };
    }
}
