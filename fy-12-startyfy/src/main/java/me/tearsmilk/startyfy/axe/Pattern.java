package me.tearsmilk.startyfy.axe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * What to put. "stone", "70%stone,30%dirt", "3%stone,1%dirt", "oak_log[axis=x]", "wool" of a group: "##wool",
 * "^birch_stairs" changes the block and keeps its facing and other properties, "^[half=top]" changes properties only,
 * "#copy" repeats the copied blocks, "hand" is the block in the hand.
 */
public abstract class Pattern {

    /** @param now what is there */
    public abstract State at(int x, int y, int z, State now, Random random);

    /** What the parser cannot know by itself. */
    public static class Extra {
        /** The copied blocks, or null. */
        public Clip clip;
        /** The block in the hand, or null. */
        public State hand;
        /** All blocks of a group, for "##wool". */
        public java.util.function.Function<String, Collection<State>> group = tag -> null;
    }

    /** The word that could not be understood is the message. */
    public static final class Wrong extends Exception {

        private static final long serialVersionUID = 1L;
        /** Key of the text: "block", "tag", "percent", "copy", "hand", "properties", "empty". */
        public final String kind;

        public Wrong(String kind, String word) {
            super(word, null, false, false);
            this.kind = kind;
        }
    }

    public static Pattern of(State s) {
        return new Pattern() {
            @Override
            public State at(int x, int y, int z, State now, Random random) {
                return s;
            }
        };
    }

    public static Pattern parse(String text, Blocks blocks, Extra extra) throws Wrong {
        List<Pattern> parts = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        double sum = 0;
        for (String word : split(text)) {
            double weight = 1;
            int percent = word.indexOf('%');
            if (percent >= 0) {
                try {
                    weight = Double.parseDouble(word.substring(0, percent));
                } catch (NumberFormatException e) {
                    throw new Wrong("percent", word);
                }
                if (!(weight > 0 && weight < 1e9)) {
                    throw new Wrong("percent", word);
                }
                word = word.substring(percent + 1);
            }
            parts.add(one(word, blocks, extra));
            weights.add(weight);
            sum += weight;
        }
        if (parts.isEmpty()) {
            throw new Wrong("empty", text);
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        double[] upTo = new double[parts.size()];
        double run = 0;
        for (int i = 0; i < upTo.length; i++) {
            run += weights.get(i) / sum;
            upTo[i] = run;
        }
        Pattern[] all = parts.toArray(new Pattern[0]);
        return new Pattern() {
            @Override
            public State at(int x, int y, int z, State now, Random random) {
                double r = random.nextDouble();
                int i = 0;
                while (i < all.length - 1 && r >= upTo[i]) {
                    i++;
                }
                return all[i].at(x, y, z, now, random);
            }
        };
    }

    private static Pattern one(String word, Blocks blocks, Extra extra) throws Wrong {
        if (word.isEmpty()) {
            throw new Wrong("empty", word);
        }
        if (word.equalsIgnoreCase("hand")) {
            if (extra.hand == null) {
                throw new Wrong("hand", word);
            }
            return of(extra.hand);
        }
        if (word.equalsIgnoreCase("#copy") || word.equalsIgnoreCase("#clipboard")) {
            Clip c = extra.clip;
            if (c == null) {
                throw new Wrong("copy", word);
            }
            return new Pattern() {
                @Override
                public State at(int x, int y, int z, State now, Random random) {
                    State s = c.get(Math.floorMod(x, c.width), Math.floorMod(y, c.height), Math.floorMod(z, c.length));
                    return s == null ? now : s;
                }
            };
        }
        if (word.startsWith("##")) {
            Collection<State> group = extra.group.apply(word.substring(2));
            if (group == null || group.isEmpty()) {
                throw new Wrong("tag", word);
            }
            State[] all = group.toArray(new State[0]);
            return new Pattern() {
                @Override
                public State at(int x, int y, int z, State now, Random random) {
                    return all[random.nextInt(all.length)];
                }
            };
        }
        if (word.startsWith("^")) {
            String rest = word.substring(1);
            if (rest.startsWith("[")) {
                Map<String, String> wanted;
                try {
                    wanted = State.of("any" + rest).properties();
                } catch (IllegalArgumentException e) {
                    throw new Wrong("properties", word);
                }
                if (wanted.isEmpty()) {
                    throw new Wrong("properties", word);
                }
                return new Pattern() {
                    @Override
                    public State at(int x, int y, int z, State now, Random random) {
                        State s = now;
                        for (Map.Entry<String, String> e : wanted.entrySet()) {
                            s = s.with(e.getKey(), e.getValue());
                        }
                        // a value the block does not know would not exist in the game
                        return s == now ? now : valid(blocks, s, now);
                    }
                };
            }
            State base = found(rest, blocks);
            return new Pattern() {
                @Override
                public State at(int x, int y, int z, State now, Random random) {
                    State s = base;
                    for (Map.Entry<String, String> e : now.properties().entrySet()) {
                        State t = s.with(e.getKey(), e.getValue());
                        s = t == s ? s : valid(blocks, t, s);
                    }
                    return s;
                }
            };
        }
        return of(found(word, blocks));
    }

    private static State valid(Blocks blocks, State s, State otherwise) {
        State real = blocks.find(s.text);
        return real == null ? otherwise : real;
    }

    static State found(String word, Blocks blocks) throws Wrong {
        State s = blocks.find(word);
        if (s == null) {
            throw new Wrong("block", word);
        }
        return s;
    }

    /** At commas that are not inside of [ ]. */
    static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        int from = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
            } else if (c == ',' && depth <= 0) {
                out.add(text.substring(from, i).trim());
                from = i + 1;
            }
        }
        out.add(text.substring(from).trim());
        return out;
    }
}
