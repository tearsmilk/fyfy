package me.tearsmilk.volcanofy.terrain;

import java.util.Locale;

/**
 * The outlines a mountain can have. Every shape answers one question: how high is the mountain at this
 * place, as a part of its full height, and how deep is a crater there.
 */
public enum Shape {

    /** The classic steep cone with a concave slope. */
    CONE,
    /** Low and wide with a big lake of lava. */
    SHIELD,
    /** A broken ring with a moat of lava and a small cone inside. */
    CALDERA,
    /** Two peaks of different height that share the slopes. */
    TWINS,
    /** A tall rocky needle over a skirt of rubble. */
    NEEDLE,
    /** A long ridge split by a crack. */
    RIFT,
    /** Six-sided stone columns of different height. */
    COLUMNS,
    /** Broad steps with small pools on them. */
    TERRACES,
    /** A cone with a part of the wall gone: the lava runs out there. */
    BREACH,
    /** A dome cut by deep furrows, a crown of teeth around the crater. */
    CROWN;

    static Shape of(String name) {
        for (Shape s : values()) {
            if (s.name().equals(name.trim().toUpperCase(Locale.ROOT))) {
                return s;
            }
        }
        return null;
    }
}
