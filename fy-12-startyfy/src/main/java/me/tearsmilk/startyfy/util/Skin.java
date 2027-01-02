package me.tearsmilk.startyfy.util;

/** A picture for a player: the "textures" property signed by the official service. */
public final class Skin {

    public final String value;
    public final String signature;

    public Skin(String value, String signature) {
        this.value = value;
        this.signature = signature;
    }
}
