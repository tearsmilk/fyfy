package me.tearsmilk.startyfy.chat;

import me.tearsmilk.startyfy.StartyFyPlugin;
import me.tearsmilk.startyfy.api.PlayerReadyEvent;
import me.tearsmilk.startyfy.api.PrivateMessageEvent;
import me.tearsmilk.startyfy.brand.Brand;
import me.tearsmilk.startyfy.hook.Ranks;
import me.tearsmilk.startyfy.module.Module;
import me.tearsmilk.startyfy.util.Clicks;
import me.tearsmilk.startyfy.util.Compat;
import me.tearsmilk.startyfy.util.Messages;
import me.tearsmilk.startyfy.util.Problems;
import me.tearsmilk.startyfy.util.Times;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.TranslatableComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** How the chat looks, who hears it, what may not be written, and the lines about joins and deaths. */
public final class ChatModule extends Module implements Listener {

    /** The look for one group. */
    private static final class Look {
        final String group;
        final String local;
        final String global;

        Look(String group, String local, String global) {
            this.group = group;
            this.local = local;
            this.global = global;
        }
    }

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{2,16}");

    private Mutes mutes;
    private final Filter filter = new Filter(System::currentTimeMillis);
    private final NamespacedKey spy;
    private final Set<UUID> spies = ConcurrentHashMap.newKeySet();
    /** those who have been announced, so that the quit of one who never logged in is not */
    private final Set<UUID> here = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> calls = new ConcurrentHashMap<>();
    private volatile List<Look> looks = Collections.emptyList();
    private volatile boolean locals;
    private volatile String shout;
    private volatile double distance;
    private volatile List<String> hover = Collections.emptyList();
    private volatile String nameClick;
    private volatile boolean mentions;
    private volatile String mentionSound;
    private volatile Set<String> talkCommands = Collections.emptySet();
    private volatile boolean closed;
    private volatile List<List<String>> notes = Collections.emptyList();
    private volatile int noteSeconds;
    private volatile int noteLeast;
    private volatile boolean noteRandom;
    private int noteNext;
    private long noteAt;

    public ChatModule(StartyFyPlugin plugin) {
        super(plugin, "chat", "EssentialsChat", "ChatControl", "ChatControlRed", "VentureChat", "CarbonChat", "LPC");
        spy = Brand.key("spy");
    }

    @Override
    protected void reload(Problems problems) {
        YamlConfiguration c = conf();
        List<Look> list = new ArrayList<>();
        ConfigurationSection groups = c.getConfigurationSection("formats");
        String local = null;
        String global = null;
        for (String g : groups == null ? Collections.<String>emptySet() : groups.getKeys(false)) {
            String l = groups.getString(g + ".local");
            String a = groups.getString(g + ".global");
            for (String f : new String[] {l, a}) {
                if (f != null && (!f.contains("{text}") || !f.contains("{name}"))) {
                    problems.add("modules/chat.yml", "formats." + g + ": {name} / {text}");
                }
            }
            if (g.equals("default")) {
                local = l;
                global = a;
            } else {
                list.add(new Look(g, l, a));
            }
        }
        list.add(new Look(null, local == null ? "&7{name}: &f{text}" : local, global == null ? "&7{name}: &f{text}" : global));
        looks = list;
        locals = c.getBoolean("local.enabled");
        distance = Math.max(1, c.getDouble("local.blocks"));
        shout = c.getString("local.shout");
        hover = c.getStringList("name.hover");
        nameClick = c.getString("name.click");
        mentions = c.getBoolean("mentions.enabled");
        mentionSound = c.getString("mentions.sound");
        filter.pauseMillis = (long) (c.getDouble("filter.pause-seconds") * 1000);
        filter.repeatMillis = c.getInt("filter.repeat-seconds") * 1000L;
        filter.perHalfMinute = c.getInt("filter.lines-per-30-seconds");
        filter.capsPercent = c.getInt("filter.caps-percent");
        filter.capsFrom = c.getInt("filter.caps-from-letters");
        filter.stretch = c.getBoolean("filter.shorten-stretched");
        filter.ads = c.getBoolean("filter.block-addresses");
        List<String> allowed = new ArrayList<>();
        c.getStringList("filter.allowed-addresses").forEach(a -> allowed.add(a.toLowerCase(Locale.ROOT)));
        filter.allowed = allowed;
        List<Pattern> words = new ArrayList<>();
        c.getStringList("filter.words").stream().filter(w -> !w.replace("*", "").isEmpty()).forEach(w -> words.add(Filter.word(w)));
        filter.words = words;
        Set<String> talk = new HashSet<>();
        c.getStringList("commands-for-talking").forEach(w -> talk.add(w.toLowerCase(Locale.ROOT).replaceFirst("^/", "")));
        talkCommands = talk;
        List<List<String>> all = new ArrayList<>();
        List<?> written = c.getList("notes.list");
        for (Object o : written == null ? Collections.emptyList() : written) {
            all.add(o instanceof List ? toText((List<?>) o) : Collections.singletonList(String.valueOf(o)));
        }
        notes = c.getBoolean("notes.enabled") ? all : Collections.emptyList();
        noteSeconds = Math.max(5, c.getInt("notes.every-seconds"));
        noteLeast = c.getInt("notes.least-players");
        noteRandom = c.getBoolean("notes.random");
    }

    private static List<String> toText(List<?> list) {
        List<String> out = new ArrayList<>();
        list.forEach(o -> out.add(String.valueOf(o)));
        return out;
    }

    @Override
    protected void enable() {
        try {
            mutes = new Mutes(plugin);
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        identity("mutes", mutes::move);
        closed = false;
        noteAt = System.currentTimeMillis();
        listen(this);
        plugin.mayTalk(this::mayTalk);
        every(20L, this::note);
        command("mute").min(1).run(this::mute).complete((s, a) -> a.length == 1 ? null : a.length == 2 ? Arrays.asList("10m", "1h", "1d", "30d") : Collections.emptyList());
        command("unmute").perm("startyfy.mute").min(1).run((s, a) -> {
            OfflinePlayer o = plugin.names().find(a[0]);
            boolean was = o != null && mutes.remove(o.getUniqueId());
            plugin.messages().send(s, was ? "chat.unmuted" : "chat.not-muted", "player", Messages.literal(a[0]));
        }).complete((s, a) -> a.length == 1 ? null : Collections.emptyList());
        command("clearchat", "cc").run((s, a) -> {
            StringBuilder empty = new StringBuilder();
            for (int i = 0; i < 100; i++) {
                empty.append(" \n");
            }
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!p.hasPermission("startyfy.clearchat.keep")) {
                    p.sendMessage(empty.toString());
                }
                plugin.messages().send(p, "chat.cleared", "player", s.getName());
            }
        });
        command("chatlock").run((s, a) -> {
            closed = !closed;
            Bukkit.getOnlinePlayers().forEach(p -> plugin.messages().send(p, closed ? "chat.closed" : "chat.opened"));
            if (!(s instanceof Player)) {
                plugin.messages().send(s, closed ? "chat.closed" : "chat.opened");
            }
        });
        command("chatspy", "socialspy").player((p, a) -> {
            boolean on = spies.add(p.getUniqueId());
            if (on) {
                p.getPersistentDataContainer().set(spy, PersistentDataType.BYTE, (byte) 1);
            } else {
                spies.remove(p.getUniqueId());
                p.getPersistentDataContainer().remove(spy);
            }
            plugin.messages().send(p, on ? "chat.spy-on" : "chat.spy-off");
        });
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.logins().passed(p)) {
                here.add(p.getUniqueId());
            }
            plugin.sched().entity(p, () -> spyAgain(p));
        }
        plugin.placeholders().add("chat", (p, rest) -> p != null && rest.equals("muted") ? mutes.of(p.getUniqueId()) == null ? "no" : "yes" : null);
    }

    @Override
    protected void disable() {
        plugin.mayTalk((java.util.function.Predicate<Player>) null);
        here.clear();
        spies.clear();
    }

    private void spyAgain(Player p) {
        if (p.getPersistentDataContainer().has(spy, PersistentDataType.BYTE) && p.hasPermission("startyfy.chatspy")) {
            spies.add(p.getUniqueId());
        }
    }

    // ---------------------------------------------------------------- who may write

    private boolean mayTalk(Player p) {
        Mutes.Mute m = mutes.of(p.getUniqueId());
        if (m != null) {
            plugin.messages().send(p, m.until == Long.MAX_VALUE ? "chat.muted-forever" : "chat.muted",
                    "time", plugin.messages().time((m.until - System.currentTimeMillis()) / 1000 + 1), "why", why(m.why), "by", m.by);
            return false;
        }
        if (closed && !p.hasPermission("startyfy.chatlock")) {
            plugin.messages().send(p, "chat.closed");
            return false;
        }
        return true;
    }

    private String why(String text) {
        return text.isEmpty() ? plugin.messages().raw("chat.no-reason", "-") : Messages.literal(text);
    }

    private void mute(CommandSender s, String[] a) {
        OfflinePlayer o = plugin.names().find(a[0]);
        if (o == null) {
            plugin.messages().send(s, "chat.never-seen", "player", Messages.literal(a[0]));
            return;
        }
        if (o.isOnline() && o.getPlayer().hasPermission("startyfy.mute.exempt") && s instanceof Player) {
            plugin.messages().send(s, "chat.mute-exempt", "player", Messages.literal(plugin.names().name(o, a[0])));
            return;
        }
        long seconds = a.length > 1 ? Times.parse(a[1]) : -1;
        String why = String.join(" ", Arrays.copyOfRange(a, Math.min(a.length, seconds >= 0 ? 2 : 1), a.length));
        long until = seconds > 0 ? System.currentTimeMillis() + seconds * 1000 : Long.MAX_VALUE;
        mutes.put(o.getUniqueId(), new Mutes.Mute(until, s.getName(), why));
        String time = seconds > 0 ? plugin.messages().time(seconds) : plugin.messages().raw("chat.forever", "");
        plugin.messages().send(s, "chat.mute-done", "player", Messages.literal(plugin.names().name(o, a[0])), "time", time, "why", why(why));
        if (o.isOnline()) {
            mayTalk(o.getPlayer());
        }
    }

    /** /me, /say and the like go around the chat. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String word = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        if (talkCommands.contains(word) || talkCommands.contains(word.substring(word.indexOf(':') + 1))) {
            if (!mayTalk(event.getPlayer())) {
                event.setCancelled(true);
                return;
            }
            String[] parts = event.getMessage().split(" ", 2);
            if (parts.length > 1 && !event.getPlayer().hasPermission("startyfy.chat.bypass")) {
                Filter.Result r = filter.check(event.getPlayer().getUniqueId(), parts[1], event.getPlayer().hasPermission("startyfy.chat.links"));
                if (r.why != null) {
                    plugin.messages().send(event.getPlayer(), r.why);
                    event.setCancelled(true);
                } else {
                    event.setMessage(parts[0] + " " + r.text);
                }
            }
        }
    }

    // ---------------------------------------------------------------- the chat

    /** The event itself is not cancelled, so that other plugins (bridges to messengers) see the line; only nobody gets it from the server. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        Player p = event.getPlayer();
        if (!mayTalk(p)) {
            event.setCancelled(true);
            return;
        }
        String text = event.getMessage().trim();
        boolean all = !locals;
        if (locals && !shout.isEmpty() && text.startsWith(shout) && text.length() > shout.length()) {
            all = true;
            text = text.substring(shout.length()).trim();
        }
        if (!p.hasPermission("startyfy.chat.bypass")) {
            Filter.Result r = filter.check(p.getUniqueId(), text, p.hasPermission("startyfy.chat.links"));
            if (r.why != null) {
                event.setCancelled(true);
                plugin.messages().send(p, r.why);
                if (r.why.equals("chat.ad")) {
                    String line = text;
                    staff("chat.ad-staff", p.getName(), line);
                }
                return;
            }
            text = r.text;
        }
        if (text.isEmpty()) {
            event.setCancelled(true);
            return;
        }
        Set<Player> readers = new HashSet<>();
        Location at = p.getLocation();
        boolean heard = false;
        for (Player o : event.getRecipients()) {
            if (o != p && (!plugin.logins().passed(o) || plugin.ignores(o.getUniqueId(), p.getUniqueId()) && !p.hasPermission("startyfy.msg.force"))) {
                continue;
            }
            Location l = o.getLocation();
            boolean near = all || l.getWorld() == at.getWorld() && l.distanceSquared(at) <= distance * distance;
            if (near || o.hasPermission("startyfy.chat.hear-all")) {
                readers.add(o);
                heard |= near && o != p && p.canSee(o);
            }
        }
        List<Player> called = new ArrayList<>();
        BaseComponent[] line = line(p, all, text, readers, called);
        readers.add(p);
        for (Player o : readers) {
            o.spigot().sendMessage(line);
        }
        for (Player o : called) {
            plugin.sched().entity(o, () -> {
                if (!mentionSound.isEmpty()) {
                    o.playSound(o.getLocation(), mentionSound, 1f, 1.2f);
                }
                Compat.actionBar(o, plugin.messages().line(o, "chat.called", "player", p.getName()));
            });
        }
        if (!all && !heard && Bukkit.getOnlinePlayers().size() > 1 && !shout.isEmpty()) {
            plugin.messages().send(p, "chat.nobody-near", "shout", shout);
        }
        event.setMessage(text);
        event.setFormat((all && locals ? "[!] " : "") + "%1$s: %2$s"); // the console
        try {
            event.getRecipients().clear();
        } catch (UnsupportedOperationException e) { // another plugin has given a fixed list
            event.setCancelled(true);
            plugin.getLogger().info("[chat] " + p.getName() + ": " + text);
        }
    }

    private Look look(Player p, String group) {
        for (Look l : looks) {
            if (l.group == null || l.group.equalsIgnoreCase(group) || p.isPermissionSet("startyfy.chat.format." + l.group) && p.hasPermission("startyfy.chat.format." + l.group)) {
                return l;
            }
        }
        return looks.get(looks.size() - 1);
    }

    /** The words of the format, {clan_tag}, {clan_name}, {clan_level}, {clan_points}, {clan_treasury} ("" without ClanFy or a clan), {credits}, {title}, {title_after}, {title_before} ("" without a title). */
    private static String[] with(String[] values, Player p) {
        String[] clan = me.tearsmilk.startyfy.hook.Clans.values(p.getUniqueId());
        String[] title = me.tearsmilk.startyfy.hook.Titles.values(p.getUniqueId());
        String[] out = java.util.Arrays.copyOf(values, values.length + clan.length + title.length + 2);
        System.arraycopy(clan, 0, out, values.length, clan.length);
        System.arraycopy(title, 0, out, values.length + clan.length, title.length);
        out[out.length - 2] = "credits";
        out[out.length - 1] = me.tearsmilk.startyfy.hook.Credits.value(p.getUniqueId());
        return out;
    }

    private BaseComponent[] line(Player p, boolean all, String text, Collection<Player> readers, List<Player> called) {
        Ranks r = Ranks.of(p);
        Look look = look(p, r.group);
        Look usual = looks.get(looks.size() - 1);
        String format = all ? look.global == null ? usual.global : look.global : look.local == null ? usual.local : look.local;
        String[] values = with(new String[] {"prefix", r.prefix, "suffix", r.suffix, "group", r.title, "world", p.getWorld().getName()}, p);
        String whole = Messages.format(p, format.replace("{name}", "\u0002").replace("{text}", "\u0003"), values);
        String typed = Painter.typed(text, p.hasPermission("startyfy.chat.color"), p.hasPermission("startyfy.chat.format"), p.hasPermission("startyfy.chat.hex"));
        StringBuilder tip = new StringBuilder();
        for (String h : hover) {
            tip.append(tip.length() == 0 ? "" : "\n").append(Messages.format(p, h, with(new String[] {"name", p.getName(), "prefix", r.prefix, "suffix", r.suffix, "group", r.title, "world", p.getWorld().getName()}, p)));
        }
        List<BaseComponent> out = new ArrayList<>();
        StringBuilder before = new StringBuilder();
        StringBuilder piece = new StringBuilder();
        for (int i = 0; i <= whole.length(); i++) {
            char c = i == whole.length() ? '\u0002' : whole.charAt(i);
            if (c != '\u0002' && c != '\u0003') {
                piece.append(c);
                continue;
            }
            if (piece.length() > 0) {
                out.add(Clicks.part(Painter.tail(before.toString()) + piece, null, null));
                before.append(piece);
                piece.setLength(0);
            }
            if (i == whole.length()) {
                break;
            }
            String style = Painter.tail(before.toString());
            if (c == '\u0002') {
                out.add(Clicks.part(style + p.getName(), nameClick.isEmpty() ? null : nameClick.replace("{name}", p.getName()), tip.toString()));
            } else {
                text(p, style, typed, readers, called, out);
            }
        }
        return out.toArray(new BaseComponent[0]);
    }

    /** What he typed: names of players shine, addresses open. */
    private void text(Player p, String style, String typed, Collection<Player> readers, List<Player> called, List<BaseComponent> out) {
        boolean links = p.hasPermission("startyfy.chat.links");
        StringBuilder done = new StringBuilder(style);
        for (String word : typed.split("(?<= )|(?= )")) {
            Player who = mentions ? mentioned(word, readers) : null;
            if (who != null) {
                String plain = Painter.plain(word);
                Matcher m = NAME.matcher(plain);
                m.find();
                out.add(Clicks.part(Painter.tail(done.toString()) + plain.substring(0, m.start()).replace("@", ""), null, null));
                out.add(Clicks.part(plugin.messages().get("chat.mention", "name", who.getName()), null, null));
                out.add(Clicks.part(Painter.tail(done.toString()) + plain.substring(m.end()), null, null));
                if (who != p && !called.contains(who) && call(p)) {
                    called.add(who);
                }
            } else {
                TextComponent c = Clicks.part(Painter.tail(done.toString()) + word, null, null);
                if (links && Filter.SITE.matcher(Painter.plain(word)).matches()) {
                    String url = Painter.plain(word);
                    c.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url.toLowerCase(Locale.ROOT).startsWith("http") ? url : "https://" + url));
                }
                out.add(c);
            }
            done.append(word);
        }
    }

    /** A sound for others at most every few seconds. */
    private boolean call(Player p) {
        long now = System.currentTimeMillis();
        Long last = calls.get(p.getUniqueId());
        if (last != null && now - last < 5000 && now - last > 50) { // several names in one line are one call
            return false;
        }
        calls.put(p.getUniqueId(), now);
        return true;
    }

    private static Player mentioned(String word, Collection<Player> readers) {
        Matcher m = NAME.matcher(Painter.plain(word));
        if (!m.find()) {
            return null;
        }
        for (Player o : readers) {
            if (o.getName().equalsIgnoreCase(m.group())) {
                return o;
            }
        }
        return null;
    }

    private void staff(String key, String name, String text) {
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.hasPermission("startyfy.mute") && plugin.logins().passed(o)) {
                plugin.messages().send(o, key, "player", name, "text", Messages.literal(text));
            }
        }
    }

    // ---------------------------------------------------------------- private messages

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLetter(PrivateMessageEvent event) {
        if (event.getSender() instanceof Player && !event.getSender().hasPermission("startyfy.chat.bypass")) {
            Player p = (Player) event.getSender();
            Filter.Result r = filter.check(p.getUniqueId(), event.getText(), p.hasPermission("startyfy.chat.links"));
            if (r.why != null) {
                plugin.messages().send(p, r.why);
                event.setCancelled(true);
            } else {
                event.setText(r.text);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLetterSent(PrivateMessageEvent event) {
        for (UUID id : spies) {
            Player o = Bukkit.getPlayer(id);
            if (o != null && o != event.getSender() && o != event.getReceiver() && o.hasPermission("startyfy.chatspy")) {
                o.sendMessage(plugin.messages().line(o, "chat.spy", "from", event.getSender().getName(), "to", event.getReceiver().getName(), "text", Messages.literal(event.getText())));
            }
        }
    }

    // ---------------------------------------------------------------- joins, quits, deaths

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        if (conf().getBoolean("join.enabled")) {
            event.setJoinMessage(null); // it comes when he has logged in
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onReady(PlayerReadyEvent event) {
        Player p = event.getPlayer();
        here.add(p.getUniqueId());
        spyAgain(p);
        boolean silent = p.isPermissionSet("startyfy.chat.silent") && p.hasPermission("startyfy.chat.silent");
        if (conf().getBoolean("join.enabled") && !silent) {
            announce(p, event.isFirst() && !plugin.messages().raw("chat.first-join", "").isEmpty() ? "chat.first-join" : "chat.join");
        }
        for (String line : plugin.messages().rawList("chat.welcome")) {
            p.sendMessage(Messages.format(p, line, "name", p.getName(), "online", String.valueOf(Bukkit.getOnlinePlayers().size())));
        }
    }

    private void announce(Player p, String key) {
        Ranks r = Ranks.of(p);
        String text = plugin.messages().raw(key, "");
        if (!text.isEmpty()) {
            String line = Messages.format(p, text, "name", p.getName(), "prefix", r.prefix, "suffix", r.suffix);
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (plugin.logins().passed(o)) {
                    o.sendMessage(line);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        filter.forget(p.getUniqueId());
        calls.remove(p.getUniqueId());
        spies.remove(p.getUniqueId());
        boolean was = here.remove(p.getUniqueId());
        if (conf().getBoolean("join.enabled")) {
            event.setQuitMessage(null);
            if (was && !(p.isPermissionSet("startyfy.chat.silent") && p.hasPermission("startyfy.chat.silent"))) {
                announce(p, "chat.quit");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        if (!conf().getBoolean("deaths") || event.getDeathMessage() == null || event.getDeathMessage().isEmpty()) {
            return; // switched off, or by the rule of the world
        }
        Player p = event.getEntity();
        EntityDamageEvent hurt = p.getLastDamageCause();
        Entity by = null;
        if (hurt instanceof EntityDamageByEntityEvent) {
            by = ((EntityDamageByEntityEvent) hurt).getDamager();
            if (by instanceof Projectile) { // an arrow of long ago may be in another region too
                Object shooter = plugin.sched().owns(by) ? ((Projectile) by).getShooter() : null;
                by = shooter instanceof Entity ? (Entity) shooter : plugin.sched().owns(by) ? by : null;
            }
        }
        if (by == null || by == p) {
            by = p.getKiller() == p ? null : p.getKiller();
        }
        // Folia: he hit long ago and is in another region by now, then only the kind of mob may be asked
        String name = by == null || !(by instanceof Player) && !plugin.sched().owns(by) ? null : by instanceof Player ? by.getName() : by.getCustomName();
        String cause = hurt == null ? "other" : hurt.getCause().name().toLowerCase(Locale.ROOT);
        String key = by instanceof Player ? "chat.death.player" : by != null ? "chat.death.mob" : "chat.death." + cause;
        String text = plugin.messages().raw(key, null);
        text = text == null ? plugin.messages().raw("chat.death.other", "") : text;
        if (text.isEmpty()) {
            return;
        }
        String full = Messages.format(p, text.replace("{killer}", "\u0002"), "name", p.getName());
        int cut = full.indexOf('\u0002');
        List<BaseComponent> out = new ArrayList<>();
        out.add(Clicks.part(cut < 0 ? full : full.substring(0, cut), null, null));
        if (cut >= 0 && by != null) {
            String style = Painter.tail(full.substring(0, cut));
            if (name != null) {
                out.add(Clicks.part(style + name, null, null));
            } else { // the client writes the name of the animal in its own language
                TextComponent box = Clicks.part(style + " ", null, null);
                box.setText("");
                BaseComponent look = box.getExtra() == null || box.getExtra().isEmpty() ? box : box.getExtra().get(0);
                TranslatableComponent mob = new TranslatableComponent("entity.minecraft." + by.getType().name().toLowerCase(Locale.ROOT));
                mob.setColor(look.getColor());
                out.add(mob);
            }
            out.add(Clicks.part(style + full.substring(cut + 1), null, null));
        }
        BaseComponent[] line = out.toArray(new BaseComponent[0]);
        event.setDeathMessage(null);
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (plugin.logins().passed(o)) {
                o.spigot().sendMessage(line);
            }
        }
        plugin.getLogger().info(p.getName() + " died: " + cause + (by == null ? "" : ", " + (name == null ? by.getType().name().toLowerCase(Locale.ROOT) : name)));
    }

    // ---------------------------------------------------------------- notes

    private void note() {
        List<List<String>> all = notes;
        if (all.isEmpty() || System.currentTimeMillis() - noteAt < noteSeconds * 1000L) {
            return;
        }
        noteAt = System.currentTimeMillis();
        if (Bukkit.getOnlinePlayers().size() < noteLeast) {
            return;
        }
        List<String> lines = all.get(noteRandom ? java.util.concurrent.ThreadLocalRandom.current().nextInt(all.size()) : noteNext++ % all.size());
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.logins().passed(p)) {
                for (String line : lines) { // "text || /command || what the mouse shows"
                    String[] f = line.split("\\s*\\|\\|\\s*", 3);
                    p.spigot().sendMessage(Clicks.part(Messages.format(p, f[0]), f.length > 1 && !f[1].isEmpty() ? f[1] : null, f.length > 2 ? Messages.format(p, f[2]) : null));
                }
            }
        }
    }
}
