package me.tearsmilk.bossfy.ability.impl;

import me.tearsmilk.bossfy.ability.Ability;
import me.tearsmilk.bossfy.ability.AbilityContext;
import me.tearsmilk.bossfy.ability.Area;
import me.tearsmilk.bossfy.boss.BossType;
import me.tearsmilk.bossfy.boss.look.Veil;
import me.tearsmilk.bossfy.fight.Breakable;
import me.tearsmilk.bossfy.util.Compat;
import me.tearsmilk.bossfy.util.Items;
import me.tearsmilk.bossfy.util.Messages;
import me.tearsmilk.bossfy.util.Params;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** clones: copies stand around, the real one among them. A copy bursts when it is hit; hit the real one and they are gone. */
public final class Clones implements Ability {

    private final int count;
    private final int time;
    private final double radius;
    private final double health;
    private final int stun;
    private final double exposed;
    private final Blow blow;

    public Clones(Params p) {
        count = p.integer("count", 4, 1, 12);
        time = Math.max(20, p.ticks("time", 10, 120));
        radius = p.number("radius", 3, 1, 12);
        health = p.number("health", 1, 1, 1e6);
        stun = p.ticks("stun", 2, 60);
        exposed = p.number("exposed", 1.5, 1, 10);
        blow = new Blow(p, 9, 0.8);
    }

    @Override
    public void cast(AbilityContext ctx) {
        BossType type = ctx.fight().type;
        Location middle = Kit.middle(ctx);
        Location old = ctx.bossAt();
        String name = Messages.name(ctx.plugin().messages().raw("boss.nameplate", "{boss}"), ctx.fight().values());
        List<Breakable> all = new ArrayList<>();
        Blink.smoke(ctx, old);
        ctx.boss().teleport(spot(ctx, middle));
        LivingEntity real = ctx.boss().entity();
        Veil.put(real);
        ctx.onClose(() -> Veil.lift(real));
        ctx.hold(time);
        ctx.busy(time);
        for (int i = 0; i < count; i++) {
            Location at = spot(ctx, middle);
            Breakable b = ctx.breakable(at, type.entity, null, health, by -> burst(ctx, at));
            if (b != null) {
                dress(type, (LivingEntity) b.entity);
                b.entity.setCustomName(name);
                b.entity.setCustomNameVisible(true);
                all.add(b);
                Blink.smoke(ctx, at);
            }
        }
        boolean[] over = {false};
        ctx.filter(hit -> {
            if (!over[0] && hit.damage > 0) {
                over[0] = true;
                Veil.lift(real);
                ctx.later(1, () -> {
                    all.forEach(b -> {
                        Blink.smoke(ctx, b.entity.getLocation());
                        b.remove();
                    });
                    Kit.expose(ctx, stun, exposed);
                });
            }
        });
        ctx.repeat(20, time / 20, i -> { // the real one gives itself away
            if (!over[0]) {
                ctx.particle("enchanted_hit", ctx.boss().middle(), 5, 0.4, 0.05);
            }
        });
        ctx.later(time, () -> {
            if (!over[0]) {
                over[0] = true;
                for (Breakable b : all) {
                    if (b.alive()) {
                        burst(ctx, b.entity.getLocation());
                        b.remove();
                    }
                }
            }
        });
    }

    private Location spot(AbilityContext ctx, Location middle) {
        Location l = ctx.place(middle, 3, 11);
        return l == null ? middle : l;
    }

    private void burst(AbilityContext ctx, Location at) {
        Area area = Area.circle(at, radius);
        ctx.warn(area, 14, () -> {
            Kit.burst(ctx, area, "explosion", "entity.generic.explode");
            blow.hit(ctx, area);
        });
    }

    private static void dress(BossType type, LivingEntity e) {
        if (e instanceof Slime) {
            ((Slime) e).setSize(Math.max(1, (int) Math.round(type.size * 2)));
        } else {
            Compat.attribute(e, "SCALE", type.size);
        }
        e.setSilent(true);
        EntityEquipment q = e.getEquipment();
        if (q == null) {
            return;
        }
        q.clear();
        wear(type, q);
    }

    /** Put on everything the boss wears. */
    static void wear(BossType type, EntityEquipment q) {
        for (Map.Entry<String, String> slot : type.equipment.entrySet()) {
            ItemStack item = Items.parse(slot.getValue());
            switch (slot.getKey()) {
                case "hand": q.setItemInMainHand(item); break;
                case "off-hand": q.setItemInOffHand(item); break;
                case "head": q.setHelmet(item); break;
                case "chest": q.setChestplate(item); break;
                case "legs": q.setLeggings(item); break;
                default: q.setBoots(item);
            }
        }
    }
}
