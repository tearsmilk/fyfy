package me.tearsmilk.trophyfy.util;

import org.bukkit.Bukkit;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves resource-pack glyphs so any message can use a single, provider-agnostic
 * token: <code>{glyph:name}</code>. Supported back-ends, tried in this order:
 * Nexo, Oraxen, ItemsAdder. All are optional and reached by reflection, so the
 * plugin never hard-depends on any of them.
 */
public final class GlyphService {

    private static final Pattern TOKEN = Pattern.compile("\\{glyph:([^}]+)}");

    /** One resolver per detected plugin. */
    private interface Resolver {
        /** @return the glyph's character(s), or null if this back-end has no such glyph. */
        String resolve(String name);
    }

    private final List<Resolver> resolvers = new ArrayList<>();
    private final ConcurrentHashMap<String, String> cache = new ConcurrentHashMap<>();
    private final Logger logger;

    public GlyphService(Logger logger) {
        this.logger = logger;
        detect();
    }

    public boolean hasProvider() {
        return !resolvers.isEmpty();
    }

    private void detect() {
        if (Bukkit.getPluginManager().getPlugin("Nexo") != null) {
            addSafe(this::buildNexo, "Nexo");
        }
        if (Bukkit.getPluginManager().getPlugin("Oraxen") != null) {
            addSafe(this::buildOraxen, "Oraxen");
        }
        if (Bukkit.getPluginManager().getPlugin("ItemsAdder") != null) {
            addSafe(this::buildItemsAdder, "ItemsAdder");
        }
    }

    private void addSafe(ResolverFactory factory, String label) {
        try {
            Resolver r = factory.build();
            if (r != null) {
                resolvers.add(r);
                logger.info("Glyph provider hooked: " + label);
            }
        } catch (Throwable t) {
            logger.warning("Could not hook glyph provider " + label + ": " + t.getMessage());
        }
    }

    private interface ResolverFactory {
        Resolver build() throws Exception;
    }

    /** Replace every {glyph:name} token in the text. Unknown glyphs become empty. */
    public String apply(String input) {
        if (input == null || input.indexOf("{glyph:") < 0 || resolvers.isEmpty()) {
            return input;
        }
        Matcher m = TOKEN.matcher(input);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String name = m.group(1).trim();
            String replacement = resolve(name);
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement == null ? "" : replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String resolve(String name) {
        return cache.computeIfAbsent(name, n -> {
            for (Resolver r : resolvers) {
                try {
                    String value = r.resolve(n);
                    if (value != null && !value.isEmpty()) {
                        return value;
                    }
                } catch (Throwable ignored) {
                    // try the next provider
                }
            }
            return "";
        });
    }

    // ---- Nexo (com.nexomc.nexo) --------------------------------------------
    private Resolver buildNexo() throws Exception {
        Class<?> fonts = Class.forName("com.nexomc.nexo.api.NexoFonts");
        Method glyphFromName = fonts.getMethod("glyphFromName", String.class);
        return name -> {
            try {
                Object glyph = glyphFromName.invoke(null, name);
                return charOf(glyph);
            } catch (Throwable t) {
                return null;
            }
        };
    }

    // ---- Oraxen (io.th0rgal.oraxen) ----------------------------------------
    private Resolver buildOraxen() throws Exception {
        Class<?> oraxenPlugin = Class.forName("io.th0rgal.oraxen.OraxenPlugin");
        Object instance = oraxenPlugin.getMethod("get").invoke(null);
        Object fontManager = oraxenPlugin.getMethod("getFontManager").invoke(instance);
        Method getGlyph = fontManager.getClass().getMethod("getGlyphFromName", String.class);
        return name -> {
            try {
                Object glyph = getGlyph.invoke(fontManager, name);
                return charOf(glyph);
            } catch (Throwable t) {
                return null;
            }
        };
    }

    // ---- ItemsAdder (dev.lone.itemsadder) ----------------------------------
    private Resolver buildItemsAdder() throws Exception {
        Class<?> wrapper = Class.forName("dev.lone.itemsadder.api.FontImages.FontImageWrapper");
        Constructor<?> ctor = wrapper.getConstructor(String.class);
        Method exists = wrapper.getMethod("exists");
        Method getString = wrapper.getMethod("getString");
        return name -> {
            try {
                Object fi = ctor.newInstance(name);
                Object ok = exists.invoke(fi);
                if (ok instanceof Boolean && !((Boolean) ok)) {
                    return null;
                }
                Object s = getString.invoke(fi);
                return s == null ? null : s.toString();
            } catch (Throwable t) {
                return null;
            }
        };
    }

    /** Read the character out of a Glyph object (getCharacter / character / getGlyph). */
    private static String charOf(Object glyph) throws Exception {
        if (glyph == null) {
            return null;
        }
        for (String method : new String[] {"getCharacter", "character", "getChar", "getGlyph"}) {
            try {
                Method m = glyph.getClass().getMethod(method);
                Object value = m.invoke(glyph);
                if (value != null) {
                    String s = value.toString();
                    if (!s.isEmpty()) {
                        return s;
                    }
                }
            } catch (NoSuchMethodException ignored) {
                // try the next accessor
            }
        }
        return null;
    }
}
