package me.tearsmilk.bossfy.content;

import me.tearsmilk.bossfy.BossFyPlugin;
import me.tearsmilk.bossfy.ability.AbilityRegistry;
import me.tearsmilk.bossfy.ability.impl.*;
import me.tearsmilk.bossfy.boss.BossRegistry;
import me.tearsmilk.bossfy.boss.look.Aura;
import me.tearsmilk.bossfy.boss.look.Parts;
import me.tearsmilk.bossfy.module.Module;

/** Abilities and looks that bosses.yml may use. */
public final class ContentModule implements Module {

    private final BossFyPlugin plugin;

    public ContentModule(BossFyPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void load() {
        abilities(plugin.abilities());
        looks(plugin, plugin.bosses());
    }

    public static void abilities(AbilityRegistry a) {
        // blows on marked places
        a.register("slam", Slam::new);
        a.register("combo", Combo::new);
        a.register("rain", Rain::new);
        a.register("tiles", Tiles::new);
        a.register("safe", Safe::new);
        a.register("burden", Burden::new);
        a.register("wave", Wave::new);
        a.register("curtain", Curtain::new);
        // moves of the boss
        a.register("charge", Charge::new);
        a.register("leap", Leap::new);
        a.register("blink", Blink::new);
        a.register("burrow", Burrow::new);
        a.register("swap", Swap::new);
        a.register("frenzy", Frenzy::new);
        a.register("trail", Trail::new);
        // shots
        a.register("volley", Volley::new);
        a.register("spiral", Spiral::new);
        a.register("beam", Beam::new);
        a.register("disc", Disc::new);
        a.register("arc", Arc::new);
        a.register("turrets", Turrets::new);
        // things on the arena
        a.register("pools", Pools::new);
        a.register("mines", Mines::new);
        a.register("saws", Saws::new);
        a.register("rampart", Rampart::new);
        a.register("glare", Glare::new);
        // defence, healing, helpers
        a.register("guards", Guards::new);
        a.register("bombers", Bombers::new);
        a.register("clones", Clones::new);
        a.register("pylons", Pylons::new);
        a.register("totem", Totem::new);
        a.register("motes", Motes::new);
        a.register("bulwark", Bulwark::new);
        a.register("plating", Plating::new);
        a.register("mirror", Mirror::new);
        a.register("parry", Parry::new);
        a.register("channel", Channel::new);
        // rules for players
        a.register("pull", Pull::new);
        a.register("cage", Cage::new);
        a.register("tether", Tether::new);
        a.register("bond", Bond::new);
        a.register("brand", Brand::new);
        a.register("hush", Hush::new);
        a.register("gaze", Gaze::new);
    }

    public static void looks(BossFyPlugin plugin, BossRegistry b) {
        b.registerLook("aura", Aura::reader);
        b.registerLook("orbit", p -> Parts.orbit(plugin, p));
        b.registerLook("part", p -> Parts.fixed(plugin, p));
    }
}
