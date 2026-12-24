package me.tearsmilk.eventyfy.terrain;

import me.tearsmilk.eventyfy.util.Params;

/** The block "hill:" of a tree kind: sizes and blocks of the hill, the tree and the dome. Immutable. */
public final class TreeSpec implements TerrainSpec {

    private final TreePlan.Style style;

    private TreeSpec(TreePlan.Style style) {
        this.style = style;
    }

    /** Never throws; mistakes go to p.problem(). The caller calls p.finish(). */
    public static TreeSpec read(Params p) {
        TreePlan.Style s = new TreePlan.Style();
        s.radius = p.integer("radius", s.radius, 16, 32);
        s.field = p.integer("field", s.field, 0, 20);
        s.hill = p.integer("height", s.hill, 2, 16);
        s.tree = p.integer("tree", s.tree, 12, 32);
        s.foot = p.integer("foot", s.foot, 0, 12);
        s.ribs = p.integer("ribs", s.ribs, 4, 16);
        s.presents = p.integer("places", s.presents, 5, 80);
        s.decor = p.number("decor", s.decor, 0, 2);
        Params b = p.child("blocks");
        s.snow = MountainSpec.mix(b, "snow", s.snow);
        s.core = MountainSpec.mix(b, "core", s.core);
        s.path = MountainSpec.mix(b, "path", s.path);
        s.frame = MountainSpec.mix(b, "frame", s.frame);
        s.base = MountainSpec.mix(b, "base", s.base);
        s.glass = MountainSpec.mix(b, "glass", s.glass);
        s.trunk = MountainSpec.mix(b, "trunk", s.trunk);
        s.leaves = MountainSpec.mix(b, "leaves", s.leaves);
        s.balls = MountainSpec.mix(b, "balls", s.balls);
        s.lights = MountainSpec.mix(b, "lights", s.lights);
        s.dark = MountainSpec.mix(b, "lights-off", s.dark);
        s.star = MountainSpec.mix(b, "star", s.star);
        s.sweet = MountainSpec.mix(b, "candy", s.sweet);
        b.finish();
        return new TreeSpec(s);
    }

    /** What the lamps of the tree are made of while they are dark. */
    public Mix dark() {
        return style.dark;
    }

    @Override
    public Mix cold(Role role) {
        return role == Role.LIGHT ? style.dark : null;
    }

    /** Radius of the dome, without the snow outside. */
    public int radius() {
        return style.radius + style.field;
    }

    @Override
    public TreeSpec scaled(double scale) {
        return scale >= 1 ? this : new TreeSpec(style.scaled(Math.max(0.5, scale)));
    }

    @Override
    public Plan plan(Land land, long seed) {
        return TreePlan.of(style, land, seed);
    }

    @Override
    public int reach() {
        return radius() + style.foot;
    }

    @Override
    public int height() {
        return TreePlan.height(style);
    }
}
