package me.tearsmilk.startyfy;

import me.tearsmilk.startyfy.auth.AuthModule;
import me.tearsmilk.startyfy.axe.AxeModule;
import me.tearsmilk.startyfy.base.BaseModule;
import me.tearsmilk.startyfy.chat.ChatModule;
import me.tearsmilk.startyfy.claims.ClaimsModule;
import me.tearsmilk.startyfy.custom.CustomModule;
import me.tearsmilk.startyfy.holo.HoloModule;
import me.tearsmilk.startyfy.module.Modules;
import me.tearsmilk.startyfy.motd.MotdModule;
import me.tearsmilk.startyfy.npc.NpcModule;
import me.tearsmilk.startyfy.premium.PremiumModule;
import me.tearsmilk.startyfy.rubies.RubiesModule;
import me.tearsmilk.startyfy.skins.SkinsModule;
import me.tearsmilk.startyfy.stats.StatsModule;
import me.tearsmilk.startyfy.tab.TabModule;
import me.tearsmilk.startyfy.worlds.WorldsModule;

/** The order matters: a module may use the ones above it. */
final class ModuleList {

    private ModuleList() {}

    static void fill(StartyFyPlugin plugin, Modules to) {
        to.add(new AuthModule(plugin));
        to.add(new PremiumModule(plugin));
        to.add(new WorldsModule(plugin)); // homes, warps and the rest need the worlds
        to.add(new BaseModule(plugin));
        to.add(new SkinsModule(plugin));
        to.add(new ChatModule(plugin));
        to.add(new ClaimsModule(plugin));
        to.add(new AxeModule(plugin));
        to.add(new HoloModule(plugin));
        to.add(new NpcModule(plugin));
        to.add(new TabModule(plugin));
        to.add(new MotdModule(plugin));
        to.add(new RubiesModule(plugin));
        to.add(new StatsModule(plugin));
        to.add(new CustomModule(plugin)); // its menus show the words of all the others
    }
}
