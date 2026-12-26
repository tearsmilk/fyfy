package me.tearsmilk.startyfy.axe;

/** What a tool in the hand does at the block the player looks at. */
final class Brush {

    enum Kind { SPHERE, CYLINDER, SMOOTH, PASTE }

    final Kind kind;
    /** As typed, for the menu and the texts. */
    final String patternText;
    final Pattern pattern;
    int size;
    final int height;
    final boolean hollow;
    Mask mask = Mask.ALL;

    Brush(Kind kind, String patternText, Pattern pattern, int size, int height, boolean hollow) {
        this.kind = kind;
        this.patternText = patternText;
        this.pattern = pattern;
        this.size = size;
        this.height = height;
        this.hollow = hollow;
    }
}
