package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.util.Vector;

/** A shape on the floor from the settings: shape, radius, inner, width, angle. */
final class Mark {

    private final String shape;
    final double radius;
    private final double inner;
    private final double width;
    private final double angle;

    Mark(Params p, String shape, double radius, double angle) {
        this.shape = p.choice("shape", shape, "circle", "ring", "cone", "line");
        this.radius = p.number("radius", radius, 1, 40);
        inner = p.number("inner", 0, 0, 39);
        width = p.number("width", 3, 0.5, 20);
        this.angle = p.number("angle", angle, 10, 360);
        if (inner >= this.radius) {
            p.problem("'inner' must be lower than 'radius', nobody could be hit");
        }
    }

    Area at(Location center, Vector way) {
        switch (shape) {
            case "ring": return Area.ring(center, inner, radius);
            case "cone": return Area.cone(center, way, radius, angle);
            case "line": return Area.line(center, way, radius, width);
            default: return Area.circle(center, radius);
        }
    }
}
