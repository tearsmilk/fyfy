package me.tearsmilk.skillsfy.gui;

import me.tearsmilk.skillsfy.SkillsFyPlugin;
import me.tearsmilk.skillsfy.core.Features;
import me.tearsmilk.skillsfy.data.Booster;
import me.tearsmilk.skillsfy.data.Claim;
import me.tearsmilk.skillsfy.data.Data;
import me.tearsmilk.skillsfy.data.Profile;
import me.tearsmilk.skillsfy.data.Tops;
import me.tearsmilk.skillsfy.economy.Economy;
import me.tearsmilk.skillsfy.engine.Skill;
import me.tearsmilk.skillsfy.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/** All menus. Every one is built from the newest data and built again after each action. On the thread of the viewer. */
final class Menus {

    private static final int SCREEN = 21;
    /** The first is what a player has who never chose. */
    static final String[] BARS = {"boss", "action", "none"};

    private final SkillsFyPlugin plugin;
    private final Icons icons;
    private final MenuListener listener;

    Menus(SkillsFyPlugin plugin, Icons icons, MenuListener listener) {
        this.plugin = plugin;
        this.icons = icons;
        this.listener = listener;
    }

    // ---------------------------------------------------------------- small things

    private Features features() {
        return plugin.features();
    }

    private Data data(Player player) {
        return plugin.data().get(player).view();
    }

    private String text(String path) {
        return plugin.messages().raw("gui." + path, "");
    }

    static String name(Skill skill) {
        return "<gradient:" + skill.color + ":" + skill.colorTo + ">" + skill.name + "</gradient>";
    }

    /** Descriptions are grey unless they say something else. */
    private static String lines(List<String> lines) {
        List<String> out = new ArrayList<>();
        lines.forEach(l -> out.add("&7" + l));
        return String.join("\n", out);
    }

    private String bar(double have, double need) {
        int parts;
        try {
            parts = Math.max(1, Math.min(60, Integer.parseInt(text("bar.parts"))));
        } catch (NumberFormatException e) {
            parts = 20;
        }
        return Look.bar(have, need, parts, text("bar.full"), text("bar.empty"));
    }

    private String time(double seconds) {
        return plugin.messages().time((long) Math.ceil(seconds));
    }

    private static int points(Data data) {
        return Math.max(0, data.points); // may be below zero after a crash was put right
    }

    private int spent(Data data, String skill) {
        int n = 0;
        for (Map.Entry<String, Integer> e : data.spent.entrySet()) {
            Features.Perk perk = features().perk(e.getKey());
            if (skill == null || perk != null && perk.skill().equals(skill)) {
                n += e.getValue();
            }
        }
        return n;
    }

    /** Everything about a skill as values of a text. */
    private String[] about(Skill skill, Data data, String... more) {
        double xp = data.xp(skill.id);
        int level = skill.level(xp);
        double have = skill.inLevel(xp);
        double need = skill.needed(level);
        List<String> v = new ArrayList<>();
        String[] own = {"skill", name(skill), "level", String.valueOf(level), "bar", bar(have, need),
                "percent", String.valueOf(Look.percent(have, need)), "xp", Look.number(have), "need", Look.number(need),
                "description", lines(skill.description)};
        v.addAll(java.util.Arrays.asList(own));
        v.addAll(java.util.Arrays.asList(more));
        return v.toArray(new String[0]);
    }

    private ItemStack icon(String line, Material def) {
        return Icons.item(line, def);
    }

    private void back(Menu menu, int slot, Player player, Menu.Click click) {
        menu.put(slot, icons.button(player, "common", "back", Material.ARROW), click);
    }

    private void turn(Menu menu, Player player, int page, int pages, java.util.function.IntConsumer open) {
        if (page > 0) {
            menu.put(menu.size() - 9, icons.button(player, "common", "previous", Material.ARROW, "page", String.valueOf(page)), (p, c) -> open.accept(page - 1));
        }
        if (page + 1 < pages) {
            menu.put(menu.size() - 1, icons.button(player, "common", "next", Material.ARROW, "page", String.valueOf(page + 2)), (p, c) -> open.accept(page + 1));
        }
    }

    // ---------------------------------------------------------------- profile

    void profile(Player player, int wanted) {
        Data data = data(player);
        List<Skill> skills = new ArrayList<>(plugin.engine().skills());
        int page = Look.page(wanted, skills.size(), SCREEN);
        List<Skill> here = skills.subList(page * SCREEN, Math.min(skills.size(), (page + 1) * SCREEN));
        Menu menu = icons.menu(player, "profile", 6);
        int place = plugin.data().tops().place(player.getUniqueId(), null);
        menu.put(4, Icons.face(icons.text(new ItemStack(Material.PLAYER_HEAD), player, "profile", "me",
                "player", player.getName(), "power", String.valueOf(plugin.engine().power(data)),
                "rank", place == 0 ? text("tops.no-place") : "#" + place, "points", String.valueOf(points(data)), "boosters", boosters(player)), player), null);
        int[] slots = Look.spread(here.size(), 3);
        for (int i = 0; i < here.size(); i++) {
            Skill skill = here.get(i);
            menu.put(slots[i], skillIcon(player, data, skill), (p, c) -> tree(p, skill.id, 0));
        }
        if (here.isEmpty()) {
            menu.put(22, icons.button(player, "profile", "no-skills", Material.BARRIER), null);
        }
        menu.put(47, icons.button(player, "profile", "tops", Material.GOLDEN_HELMET), (p, c) -> tops(p, null, 0));
        if (player.hasPermission("skillsfy.shop")) {
            menu.put(48, icons.button(player, "profile", "shop", Material.EMERALD), (p, c) -> shop(p, 0));
        }
        ItemStack claims = icons.button(player, "profile", "claims", Material.CHEST, "count", String.valueOf(data.claims.size()));
        menu.put(50, data.claims.isEmpty() ? claims : Icons.glow(claims), (p, c) -> claims(p, 0));
        menu.put(51, icons.button(player, "profile", "settings", Material.COMPARATOR), (p, c) -> settings(p));
        turn(menu, player, page, Look.pages(skills.size(), SCREEN), n -> profile(player, n));
        listener.open(player, menu);
    }

    private ItemStack skillIcon(Player player, Data data, Skill skill) {
        int taken = 0;
        int all = 0;
        int can = 0;
        for (Features.Perk perk : features().perks(skill.id)) {
            all++;
            taken += data.perk(perk.id()) > 0 ? 1 : 0;
            can += features().why(player, data, perk).isEmpty() ? 1 : 0;
        }
        int level = skill.level(data.xp(skill.id));
        ItemStack item = icons.text(icon(skill.icon, Material.BOOK), player, "profile", level >= skill.maxLevel ? "skill-max" : "skill",
                about(skill, data, "taken", String.valueOf(taken), "perks", String.valueOf(all),
                        "available", can == 0 ? "" : text("profile.available").replace("{count}", String.valueOf(can))));
        return can > 0 ? Icons.glow(item) : item;
    }

    /** Own and common boosters, a line each, or nothing. */
    private String boosters(Player player) {
        List<Booster> all = new ArrayList<>(features().boosters(player));
        all.addAll(features().globalBoosters());
        List<String> out = new ArrayList<>();
        for (Booster b : all) {
            Skill skill = plugin.engine().skill(b.skill);
            out.add(text("profile.booster").replace("{multiplier}", plugin.messages().number(b.multiplier))
                    .replace("{skill}", skill == null ? text("all-skills") : name(skill))
                    .replace("{time}", time((b.until - System.currentTimeMillis()) / 1000.0)));
        }
        return String.join("\n", out);
    }

    // ---------------------------------------------------------------- tree

    void tree(Player player, String skillId, int wanted) {
        Skill skill = plugin.engine().skill(skillId);
        if (skill == null) {
            profile(player, 0);
            return;
        }
        Data data = data(player);
        List<TreeLayout.Page> pages = layout(skill);
        int page = Math.max(0, Math.min(wanted, pages.size() - 1));
        Map<String, List<Features.Reason>> why = new LinkedHashMap<>();
        for (Features.Perk perk : features().perks(skill.id)) {
            why.put(perk.id(), features().why(player, data, perk));
        }
        Menu menu = draw(player, "tree", skill, data, pages, page, player.getName(), why, (perk, type) -> {
            List<Features.Reason> left = features().take(player, perk.id());
            player.playSound(player.getLocation(), left.isEmpty() ? "minecraft:entity.experience_orb.pickup" : "minecraft:block.note_block.bass", left.isEmpty() ? 1f : 0.6f, left.isEmpty() ? 1.2f : 0.7f);
            tree(player, skill.id, page);
        }, n -> tree(player, skill.id, n));
        back(menu, 46, player, (p, c) -> profile(p, 0));
        int level = skill.level(data.xp(skill.id));
        List<String> rewards = new ArrayList<>();
        features().nextRewards(skill, level, 5).forEach(l -> rewards.add(Look.wrap(l, 45)));
        menu.put(48, icons.text(icon(skill.icon, Material.BOOK), player, "tree", "skill",
                about(skill, data, "progress", level >= skill.maxLevel ? text("tree.max") : progress(skill, data),
                        "rewards", rewards.isEmpty() ? "" : text("tree.rewards") + "\n" + String.join("\n", rewards))), null);
        menu.put(49, icons.button(player, "tree", "points", Material.NETHER_STAR, "points", String.valueOf(points(data)), "spent", String.valueOf(spent(data, skill.id))), null);
        int spent = spent(data, skill.id);
        if (spent > 0 && player.hasPermission("skillsfy.reset")) {
            menu.put(50, icons.button(player, "tree", "reset", Material.TNT, "spent", String.valueOf(spent), "price", price(player, skill.id)), (p, c) -> confirm(p, skill, page));
        }
        menu.put(52, icons.button(player, "tree", "top", Material.GOLDEN_HELMET), (p, c) -> tops(p, skill.id, 0));
        listener.open(player, menu);
    }

    private String progress(Skill skill, Data data) {
        double xp = data.xp(skill.id);
        return text("tree.xp").replace("{xp}", Look.number(skill.inLevel(xp))).replace("{need}", Look.number(skill.needed(skill.level(xp))));
    }

    private String price(Player player, String skill) {
        String price = features().resetPrice(player, skill);
        return price == null || price.isEmpty() ? text("free") : price;
    }

    private List<TreeLayout.Page> layout(Skill skill) {
        Map<String, Collection<String>> requires = new LinkedHashMap<>();
        for (Features.Perk perk : features().perks(skill.id)) {
            requires.put(perk.id(), perk.requires().keySet());
        }
        return TreeLayout.of(requires);
    }

    private interface OnPerk {
        void on(Features.Perk perk, ClickType type);
    }

    /** @param why what is in the way of every perk; null = the editor, where nothing is */
    private Menu draw(Player viewer, String key, Skill skill, Data data, List<TreeLayout.Page> pages, int page, String owner,
                      Map<String, List<Features.Reason>> why, OnPerk press, java.util.function.IntConsumer turn) {
        Menu menu = icons.bare(viewer, key, why == null ? "title-skill" : pages.size() > 1 ? "title-pages" : "title", 6,
                "skill", name(skill), "page", String.valueOf(page + 1), "pages", String.valueOf(pages.size()), "player", owner);
        menu.key = key + "|" + skill.id + "|" + owner + "|" + (why == null || pages.size() == 1 ? "" : page);
        ItemStack bottom = Icons.pane(icons.line("tree", "bottom", ""), Material.BLACK_STAINED_GLASS_PANE);
        for (int slot = 45; slot < 54; slot++) {
            menu.put(slot, bottom, null);
        }
        TreeLayout.Page tree = pages.get(page);
        tree.lines.forEach((slot, to) -> {
            boolean taken = to.stream().anyMatch(id -> data.perk(id) > 0);
            boolean open = why == null || to.stream().anyMatch(id -> why.containsKey(id) && why.get(id).isEmpty());
            menu.put(slot, taken ? Icons.pane(icons.line("tree", "line-taken", ""), Material.LIME_STAINED_GLASS_PANE)
                    : open ? Icons.pane(icons.line("tree", "line-open", ""), Material.YELLOW_STAINED_GLASS_PANE)
                    : Icons.pane(icons.line("tree", "line-locked", ""), Material.GRAY_STAINED_GLASS_PANE), null);
        });
        tree.perks.forEach((slot, spot) -> {
            Features.Perk perk = features().perk(spot.perk);
            if (perk == null || why != null && !why.containsKey(perk.id())) {
                return; // the files were read again a moment ago
            }
            int home = spot.copy ? TreeLayout.pageOf(pages, spot.perk) : page;
            ItemStack item = perkIcon(viewer, data, perk, why == null ? null : why.get(perk.id()),
                    spot.copy ? text("tree.copy").replace("{page}", String.valueOf(home + 1)) : null);
            menu.put(slot, item, spot.copy && home != page ? (p, c) -> turn.accept(home) : (p, c) -> press.on(perk, c));
        });
        if (tree.perks.isEmpty()) {
            menu.put(22, icons.button(viewer, "tree", "no-perks", Material.BARRIER), null);
        }
        turn(menu, viewer, page, pages.size(), turn);
        return menu;
    }

    private ItemStack perkIcon(Player viewer, Data data, Features.Perk perk, List<Features.Reason> why, String copy) {
        int have = Math.min(data.perk(perk.id()), perk.maxLevel());
        boolean full = have >= perk.maxLevel();
        boolean open = why == null || why.isEmpty();
        String state = why == null ? text("editor.perk-state")
                : copy != null ? copy
                : full ? text("tree.state.full")
                : text(open ? have > 0 ? "tree.state.upgrade" : "tree.state.open" : "tree.state.locked").replace("{cost}", String.valueOf(perk.cost(have + 1)));
        List<String> reasons = new ArrayList<>();
        if (why != null && !full && copy == null) {
            why.forEach(r -> reasons.add(reason(perk, r)));
        }
        int shown = Math.max(1, have);
        String locked = icons.line("tree", "locked", "");
        ItemStack item = icon(have > 0 || open || locked.isEmpty() ? perk.icon() : locked, Material.PAPER);
        icons.text(item, viewer, "tree", "perk",
                "colour", text("tree.colour." + (have > 0 ? "taken" : open ? "open" : "locked")),
                "perk", perk.name(), "level", text("tree.level").replace("{have}", String.valueOf(have)).replace("{max}", String.valueOf(perk.maxLevel())),
                "description", lines(have > 0 && !full ? perk.lore(have, have + 1) : perk.lore(shown)),
                "active", !perk.active() ? "" : text("tree.active").replace("{gesture}", perk.gesture()).replace("{cooldown}", time(perk.cooldown(shown))).replace("{energy}", plugin.messages().number(perk.energy(shown))),
                "state", state, "why", String.join("\n", reasons));
        if (have > 0) {
            Icons.amount(item, have);
            Icons.glow(item);
        }
        return item;
    }

    private String reason(Features.Perk perk, Features.Reason r) {
        String path = "tree.why." + r.why.name().toLowerCase(java.util.Locale.ROOT);
        Features.Perk other = r.id == null ? null : features().perk(r.id);
        Skill skill = plugin.engine().skill(perk.skill());
        return text(r.why == Features.Why.PERK && r.need > 1 ? path + "-level" : path)
                .replace("{skill}", skill == null ? perk.skill() : skill.name)
                .replace("{perk}", other == null ? String.valueOf(r.id) : other.name())
                .replace("{have}", String.valueOf(Math.max(0, r.have))).replace("{need}", String.valueOf(r.need));
    }

    private void confirm(Player player, Skill skill, int page) {
        Menu menu = icons.menu(player, "confirm", 3);
        menu.put(11, icons.button(player, "confirm", "accept", Material.LIME_DYE, "skill", name(skill),
                "spent", String.valueOf(spent(data(player), skill.id)), "price", price(player, skill.id)), (p, c) -> {
            features().reset(p, skill.id, false, ok -> {
                if (listener.sees(p, menu.key)) {
                    tree(p, skill.id, page);
                }
            });
        });
        menu.put(15, icons.button(player, "confirm", "deny", Material.ARROW), (p, c) -> tree(p, skill.id, page));
        listener.open(player, menu);
    }

    // ---------------------------------------------------------------- shop

    void shop(Player player, int wanted) {
        List<Features.Offer> offers = new ArrayList<>(features().offers(player));
        int page = Look.page(wanted, offers.size(), SCREEN);
        List<Features.Offer> here = offers.subList(page * SCREEN, Math.min(offers.size(), (page + 1) * SCREEN));
        int lines = Math.max(1, Math.min(3, (here.size() + 6) / 7));
        Menu menu = icons.menu(player, "shop", offers.size() > SCREEN ? 6 : lines + 3);
        int[] slots = Look.spread(here.size(), lines);
        for (int i = 0; i < here.size(); i++) {
            Features.Offer offer = here.get(i);
            String missing = offer.missing();
            ItemStack item = icons.text(icon(offer.icon(), Material.CHEST), player, "shop", missing == null ? "offer" : "offer-poor",
                    "offer", offer.name(), "description", lines(offer.lore()), "price", offer.price(), "why", missing == null ? "" : missing);
            menu.put(slots[i], item, (p, c) -> features().buy(p, offer.id(), ok -> {
                if (listener.sees(p, menu.key)) {
                    shop(p, page);
                }
            }));
        }
        if (here.isEmpty()) {
            menu.put(13, icons.button(player, "shop", "empty", Material.BARRIER), null);
        }
        int low = menu.size() - 9;
        Economy economy = plugin.economy().resolve(null);
        if (economy != null) {
            menu.put(low + 3, Icons.face(icons.button(player, "shop", "balance", Material.PLAYER_HEAD, "balance", money(economy, player)), player), null);
        }
        String boosters = boosters(player);
        back(menu, low + 4, player, (p, c) -> profile(p, 0));
        menu.put(low + 5, icons.button(player, "shop", "active", Material.CLOCK, "boosters", boosters.isEmpty() ? text("shop.no-boosters") : boosters), null);
        turn(menu, player, page, Look.pages(offers.size(), SCREEN), n -> shop(player, n));
        listener.open(player, menu);
    }

    private String money(Economy economy, Player player) {
        String format = plugin.getConfig().getString("economy.format." + economy.id());
        String amount = plugin.messages().number(economy.balance(player));
        return format == null ? amount : format.replace("{amount}", amount);
    }

    // ---------------------------------------------------------------- tops

    void tops(Player player, String skillId, int wanted) {
        Skill skill = plugin.engine().skill(skillId);
        String id = skill == null ? null : skill.id;
        Tops tops = plugin.data().tops();
        int size = Math.min(tops.size(id), SCREEN * 5);
        int page = Look.page(wanted, size, SCREEN);
        String what = text(skill == null ? "tops.what-power" : "tops.what-level");
        Menu menu = icons.menu(player, "tops", 6, "skill", skill == null ? text("tops.power") : name(skill));
        List<Tops.Row> rows = tops.top(id, page * SCREEN, SCREEN);
        for (int i = 0; i < rows.size(); i++) {
            Tops.Row row = rows.get(i);
            int place = page * SCREEN + i + 1;
            boolean me = row.id.equals(player.getUniqueId());
            ItemStack head = icons.text(new ItemStack(Material.PLAYER_HEAD), player, "tops", me ? "place-me" : "place",
                    "place", String.valueOf(place), "player", row.name, "what", what, "value", String.valueOf(row.level));
            Player online = Bukkit.getPlayer(row.id);
            menu.put((1 + i / 7) * 9 + 1 + i % 7, online == null ? head : Icons.face(head, online), null); // a face of somebody offline would ask the network
        }
        if (rows.isEmpty()) {
            menu.put(22, icons.button(player, "tops", "nobody", Material.PAPER), null);
        }
        int place = tops.place(player.getUniqueId(), id);
        Data data = data(player);
        menu.put(4, Icons.face(icons.button(player, "tops", "me", Material.PLAYER_HEAD, "place", place == 0 ? text("tops.no-place") : "#" + place, "what", what,
                "value", String.valueOf(id == null ? plugin.engine().power(data) : plugin.engine().level(data, id))), player), null);
        List<Skill> skills = new ArrayList<>(plugin.engine().skills());
        int at = skill == null ? -1 : skills.indexOf(skill);
        // the lists one after another: power, then every skill
        Skill before = at < 0 ? skills.isEmpty() ? null : skills.get(skills.size() - 1) : at == 0 ? null : skills.get(at - 1);
        Skill after = at + 1 < skills.size() ? skills.get(at + 1) : null;
        menu.put(48, list(player, before), (p, c) -> tops(p, before == null ? null : before.id, 0));
        back(menu, 49, player, (p, c) -> {
            if (id == null) {
                profile(p, 0);
            } else {
                tree(p, id, 0);
            }
        });
        menu.put(50, list(player, after), (p, c) -> tops(p, after == null ? null : after.id, 0));
        turn(menu, player, page, Look.pages(size, SCREEN), n -> tops(player, id, n));
        listener.open(player, menu);
    }

    private ItemStack list(Player player, Skill skill) {
        return skill == null ? icons.button(player, "tops", "all", Material.NETHER_STAR)
                : icons.text(icon(skill.icon, Material.BOOK), player, "tops", "by", "skill", name(skill));
    }

    // ---------------------------------------------------------------- claims

    void claims(Player player, int wanted) {
        List<Claim> claims = data(player).claims;
        int page = Look.page(wanted, claims.size(), SCREEN);
        Menu menu = icons.menu(player, "claims", 5);
        for (int i = 0; i < SCREEN && page * SCREEN + i < claims.size(); i++) {
            Claim claim = claims.get(page * SCREEN + i);
            ItemStack item = features().claimItem(claim);
            int slot = (1 + i / 7) * 9 + 1 + i % 7;
            if (item == null) {
                menu.put(slot, icons.button(player, "claims", "unreadable", Material.BARRIER), null);
            } else {
                menu.put(slot, marked(player, item.clone(), claim), (p, c) -> {
                    features().claim(p, claim.id);
                    claims(p, page);
                });
            }
        }
        if (claims.isEmpty()) {
            menu.put(22, icons.button(player, "claims", "nothing", Material.BARRIER), null);
        } else {
            menu.put(41, icons.button(player, "claims", "all", Material.HOPPER), (p, c) -> {
                features().claim(p, null);
                claims(p, page);
            });
        }
        back(menu, 39, player, (p, c) -> profile(p, 0));
        turn(menu, player, page, Look.pages(claims.size(), SCREEN), n -> claims(player, n));
        listener.open(player, menu);
    }

    /** The item as it is, with what it is for below. */
    private ItemStack marked(Player player, ItemStack item, Claim claim) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        List<String> lore = meta.getLore() == null ? new ArrayList<>() : new ArrayList<>(meta.getLore());
        lore.add("");
        String[] why = claim.reason.split(":");
        Skill skill = why.length == 3 && why[0].equals("level") ? plugin.engine().skill(why[1]) : null;
        if (skill != null) {
            lore.add(Messages.format(player, text("claims.from"), "skill", name(skill), "level", why[2]));
        }
        if (why[0].equals("shop")) {
            lore.add(Messages.format(player, text("claims.from-shop")));
        }
        lore.add(Messages.format(player, text("claims.claim")));
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    // ---------------------------------------------------------------- settings

    /** What he chose, or what the config says. */
    String barOf(Data data) {
        String v = data.settings.get("bar");
        return java.util.Arrays.asList(BARS).contains(v) ? v : GuiModule.bar(plugin.getConfig().getString("bars.default"));
    }

    void settings(Player player) {
        Data data = data(player);
        Menu menu = icons.menu(player, "settings", 3);
        String bar = barOf(data);
        menu.put(10, icons.button(player, "settings", "bar", Material.EXPERIENCE_BOTTLE, "value", text("settings.bar-values." + bar)), (p, c) -> {
            int i = java.util.Arrays.asList(BARS).indexOf(barOf(data(p)));
            set(p, "bar", BARS[(i + (c == ClickType.RIGHT ? BARS.length - 1 : 1)) % BARS.length]);
        });
        toggle(menu, 12, player, data, "level-title", "level", Material.FIREWORK_ROCKET);
        toggle(menu, 14, player, data, "sounds", "sound", Material.NOTE_BLOCK);
        toggle(menu, 16, player, data, "gestures", "gestures", Material.BLAZE_ROD);
        back(menu, 22, player, (p, c) -> profile(p, 0));
        listener.open(player, menu);
    }

    private void toggle(Menu menu, int slot, Player player, Data data, String key, String button, Material def) {
        boolean on = data.setting(key, true);
        menu.put(slot, icons.button(player, "settings", button, def, "value", text("settings." + (on ? "on-text" : "off-text"))),
                (p, c) -> set(p, key, String.valueOf(!data(p).setting(key, true))));
    }

    private void set(Player player, String key, String value) {
        if (!plugin.data().get(player).edit(d -> {
            d.settings.put(key, value);
            return true;
        })) {
            plugin.messages().send(player, "gui.broken");
        }
        settings(player);
    }

    // ---------------------------------------------------------------- editor

    /** The profile is asked for anew by every action: that of an offline player leaves the memory after a while, and changes of an old one would be lost. */
    private void with(Player admin, UUID id, Consumer<Profile> then) {
        plugin.data().with(id, admin, p -> {
            if (!admin.isOnline() || !admin.hasPermission("skillsfy.admin")) {
                return;
            }
            if (p.isBroken()) {
                admin.closeInventory();
                plugin.messages().send(admin, "gui.broken");
                return;
            }
            then.accept(p);
        });
    }

    private String nameOf(Profile target) {
        String name = target.view().name;
        if (!name.isEmpty()) {
            return name;
        }
        OfflinePlayer known = Bukkit.getOfflinePlayer(target.id);
        return known.getName() == null ? target.id.toString().substring(0, 8) : known.getName();
    }

    void editor(Player admin, UUID id, int wanted) {
        with(admin, id, target -> {
            Data data = target.view();
            List<Skill> skills = new ArrayList<>(plugin.engine().skills());
            int page = Look.page(wanted, skills.size(), SCREEN);
            List<Skill> here = skills.subList(page * SCREEN, Math.min(skills.size(), (page + 1) * SCREEN));
            Menu menu = icons.menu(admin, "editor", 6, "player", nameOf(target));
            menu.key = "editor|" + id;
            int[] slots = Look.spread(here.size(), 3);
            for (int i = 0; i < here.size(); i++) {
                Skill skill = here.get(i);
                menu.put(slots[i], icons.text(icon(skill.icon, Material.BOOK), admin, "editor", "skill", about(skill, data)), (p, c) -> {
                    if (c.isRightClick()) {
                        editTree(p, id, skill.id, 0);
                    } else {
                        editSkill(p, id, skill.id);
                    }
                });
            }
            menu.put(48, icons.button(admin, "editor", "points", Material.NETHER_STAR, "points", String.valueOf(data.points)), (p, c) -> step(p, c,
                    n -> with(p, id, t -> {
                        features().adminPoints(p, t, (int) Math.min(n, 1_000_000), c.isShiftClick());
                        editor(p, id, page);
                    }), () -> editor(p, id, page)));
            menu.put(50, icons.button(admin, "editor", "reset", Material.TNT), (p, c) -> {
                if (c.isShiftClick()) {
                    with(p, id, t -> {
                        features().adminReset(p, t, null);
                        editor(p, id, page);
                    });
                } else {
                    editor(p, id, page);
                }
            });
            turn(menu, admin, page, Look.pages(skills.size(), SCREEN), n -> editor(admin, id, n));
            listener.open(admin, menu);
        });
    }

    /** Left +1, right -1, with shift a number from the chat. */
    private void step(Player admin, ClickType type, DoubleConsumer then, Runnable again) {
        if (type.isShiftClick()) {
            number(admin, then, again);
        } else {
            then.accept(type == ClickType.RIGHT ? -1 : 1);
        }
    }

    private void number(Player admin, DoubleConsumer then, Runnable again) {
        listener.ask(admin, "gui.editor.ask", line -> {
            double n;
            try {
                n = Double.parseDouble(line.replace(',', '.').replace(" ", ""));
            } catch (NumberFormatException e) {
                n = Double.NaN;
            }
            if (Double.isNaN(n) || n < 0 || n > 1e12) {
                plugin.messages().send(admin, "gui.ask.number");
                again.run();
            } else {
                then.accept(n);
            }
        });
    }

    private void editSkill(Player admin, UUID id, String skillId) {
        with(admin, id, target -> {
            Skill skill = plugin.engine().skill(skillId);
            if (skill == null) {
                editor(admin, id, 0);
                return;
            }
            Data data = target.view();
            int level = skill.level(data.xp(skill.id));
            Menu menu = icons.menu(admin, "editor", "title-skill", 3, "skill", name(skill), "player", nameOf(target));
            menu.key = "editor|" + id + "|" + skill.id;
            Runnable again = () -> editSkill(admin, id, skill.id);
            menu.put(11, icons.button(admin, "editor", "level", Material.ANVIL, "level", String.valueOf(level)), (p, c) -> step(p, c, n -> with(p, id, t -> {
                int now = skill.level(t.view().xp(skill.id));
                features().adminLevel(p, t, skill.id, (int) Math.max(0, Math.min(skill.maxLevel, c.isShiftClick() ? n : now + n)));
                again.run();
            }), again));
            menu.put(13, icons.text(icon(skill.icon, Material.BOOK), admin, "editor", "skill-info", about(skill, data)), (p, c) -> editTree(p, id, skill.id, 0));
            menu.put(15, icons.button(admin, "editor", "xp", Material.EXPERIENCE_BOTTLE, "xp", plugin.messages().number(data.xp(skill.id))),
                    (p, c) -> number(p, n -> with(p, id, t -> {
                        features().adminXp(p, t, skill.id, c.isRightClick() ? -n : n, false);
                        again.run();
                    }), again));
            back(menu, 22, admin, (p, c) -> editor(p, id, 0));
            listener.open(admin, menu);
        });
    }

    private void editTree(Player admin, UUID id, String skillId, int wanted) {
        with(admin, id, target -> {
            Skill skill = plugin.engine().skill(skillId);
            if (skill == null) {
                editor(admin, id, 0);
                return;
            }
            Data data = target.view();
            List<TreeLayout.Page> pages = layout(skill);
            int page = Math.max(0, Math.min(wanted, pages.size() - 1));
            Menu menu = draw(admin, "editor", skill, data, pages, page, nameOf(target), null, (perk, type) -> with(admin, id, t -> {
                int now = t.view().perk(perk.id());
                features().adminPerk(admin, t, perk.id(), Math.max(0, Math.min(perk.maxLevel(), now + (type.isRightClick() ? -1 : 1))));
                editTree(admin, id, skill.id, page);
            }), n -> editTree(admin, id, skill.id, n));
            menu.key = "editor|" + id + "|" + skill.id + "|tree";
            back(menu, 46, admin, (p, c) -> editor(p, id, 0));
            menu.put(49, icons.button(admin, "editor", "points-info", Material.NETHER_STAR, "points", String.valueOf(data.points)), null);
            menu.put(52, icons.button(admin, "editor", "reset", Material.TNT), (p, c) -> {
                if (c.isShiftClick()) {
                    with(p, id, t -> {
                        features().adminReset(p, t, skill.id);
                        editTree(p, id, skill.id, page);
                    });
                } else {
                    editTree(p, id, skill.id, page);
                }
            });
            listener.open(admin, menu);
        });
    }
}
