package me.tearsmilk.clanfy.core;

/** When somebody sees the armour of his clan in its colour. */
public enum Shown {

    OFF("false"),
    /** As long as the leader is in the game. */
    LEADER("leader"),
    ALWAYS("true");

    /** In the file; older versions only knew true and false. */
    final String word;

    Shown(String word) {
        this.word = word;
    }

    static Shown of(String word) {
        for (Shown s : values()) {
            if (s.word.equals(word)) {
                return s;
            }
        }
        throw new IllegalArgumentException(word);
    }
}
