package me.tearsmilk.skillsfy.perk;

import me.tearsmilk.skillsfy.perk.Effect.Hook;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** All building blocks by the name they have in perks.yml. */
public final class Effects {

    private static final class Kind {
        final Function<Params, Effect> maker;
        final Hook[] hooks;

        Kind(Function<Params, Effect> maker, Hook... hooks) {
            this.maker = maker;
            this.hooks = hooks;
        }
    }

    private static final Map<String, Kind> ALL = new LinkedHashMap<>();

    private static void add(String type, Function<Params, Effect> maker, Hook... hooks) {
        ALL.put(type, new Kind(maker, hooks));
    }

    static {
        // blocks, creatures and fish
        add("extra-drop", BlockEffects.ExtraDrop::new, Hook.BREAK, Hook.KILL, Hook.FISH);
        add("bonus-item", BlockEffects.BonusItem::new, Hook.BREAK, Hook.KILL, Hook.FISH);
        add("exp", BlockEffects.Exp::new, Hook.EXP);
        add("chain", BlockEffects.Chained::new, Hook.BREAK);
        add("smelt", BlockEffects.Smelt::new, Hook.DROPS);
        add("magnet", BlockEffects.Magnet::new, Hook.DROPS);
        add("replant", BlockEffects.Replant::new, Hook.BREAK);
        add("keep-tool", BlockEffects.KeepTool::new, Hook.WEAR);
        add("bite", BlockEffects.Bite::new, Hook.FISH);
        // fighting
        add("damage", FightEffects.Damage::new, Hook.STRIKE);
        add("bleed", FightEffects.Bleed::new, Hook.HIT);
        add("hit-effect", FightEffects.HitEffect::new, Hook.HIT);
        add("cleave", FightEffects.Cleave::new, Hook.HIT);
        add("knock", FightEffects.Knock::new, Hook.HIT);
        add("dodge", FightEffects.Dodge::new, Hook.HURT);
        add("guard", FightEffects.Guard::new, Hook.HURT);
        add("reflect", FightEffects.Reflect::new, Hook.WOUND);
        add("last-stand", FightEffects.LastStand::new, Hook.DEATH);
        add("shock", FightEffects.Shock::new, Hook.USE);
        add("arrow-speed", FightEffects.ArrowSpeed::new, Hook.SHOOT);
        add("arrow-save", FightEffects.ArrowSave::new, Hook.SHOOT);
        add("volley", FightEffects.Volley::new, Hook.SHOOT);
        add("seek", FightEffects.Seek::new, Hook.SHOOT);
        // the player himself
        add("heal", BodyEffects.Heal::new, Hook.BREAK, Hook.HIT, Hook.KILL, Hook.USE);
        add("potion", BodyEffects.Potion::new, Hook.TICK, Hook.USE);
        add("attribute", BodyEffects.Attribute::new, Hook.OTHER);
        add("launch", BodyEffects.Launch::new, Hook.USE);
        add("cleanse", BodyEffects.Cleanse::new, Hook.USE);
        add("energy", BodyEffects.Energy::new, Hook.OTHER);
        add("hurry", BodyEffects.Hurry::new, Hook.KILL, Hook.HIT);
        add("food", BodyEffects.Food::new, Hook.OTHER);
        add("skill-xp", BodyEffects.SkillXp::new, Hook.OTHER);
        // the world around
        add("sense", WorldEffects.Sense::new, Hook.USE);
        add("pull", WorldEffects.Pull::new, Hook.USE);
        add("grow", WorldEffects.Grow::new, Hook.TICK);
        add("twins", WorldEffects.Twins::new, Hook.OTHER);
        // potions and books
        add("potion-time", WorldEffects.PotionTime::new, Hook.OTHER);
        add("potion-share", WorldEffects.PotionShare::new, Hook.OTHER);
        add("brew-save", WorldEffects.Chance::new, Hook.OTHER);
        add("enchant-refund", WorldEffects.EnchantRefund::new, Hook.OTHER);
        add("enchant-bonus", WorldEffects.EnchantBonus::new, Hook.OTHER);
        add("anvil-cost", WorldEffects.AnvilCost::new, Hook.OTHER);
    }

    private Effects() {
    }

    public static Set<String> types() {
        return ALL.keySet();
    }

    static Effect make(String type, Params p) {
        Kind k = ALL.get(type);
        if (k == null) {
            throw new IllegalArgumentException("type: there is no \"" + type + "\", possible: " + String.join(", ", ALL.keySet()));
        }
        return k.maker.apply(p);
    }

    static Hook[] hooks(String type, Params p) {
        return ALL.get(type).hooks;
    }
}
