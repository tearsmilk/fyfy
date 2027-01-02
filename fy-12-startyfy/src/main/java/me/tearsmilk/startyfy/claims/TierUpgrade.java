package me.tearsmilk.startyfy.claims;

import me.tearsmilk.startyfy.util.SafeFile;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.logging.Logger;
import java.util.ArrayList;
import java.util.List;

/**
 * Brings modules/claims.yml of an older version to the six claim blocks: they are written into its list, the blocks the
 * owner had stay (their claims keep working); the three old default blocks, if still unchanged, are no longer sold. Once.
 * No Bukkit.
 */
final class TierUpgrade {

    static final String MARK = "  tiers-version: 4";
    /** Files of the time when every claim block reached from the bottom of the world to the sky. */
    static final String MARK3 = "  tiers-version: 3";
    /** Files from the first version of the six blocks: the protected one was stronger then. */
    static final String MARK2 = "  tiers-version: 2";

    /** The blocks as the bundled file has them (a test keeps both the same). */
    static final String TIERS = ""
            + "    # 1. Крошечный: крафт\n"
            + "    tiny:\n"
            + "      item: IRON_BLOCK\n"
            + "      size: 5\n"
            + "      height: 2\n"
            + "      recipe: {shape: [\"III\", \"IBI\", \"III\"], keys: {I: IRON_INGOT, B: IRON_BLOCK}}\n"
            + "    # 2. Маленький: крафт\n"
            + "    little:\n"
            + "      item: GOLD_BLOCK\n"
            + "      size: 7\n"
            + "      height: 3\n"
            + "      recipe: {shape: [\"GGG\", \"GBG\", \"GGG\"], keys: {G: GOLD_INGOT, B: GOLD_BLOCK}}\n"
            + "    # 3. Средний: крафт\n"
            + "    medium:\n"
            + "      item: DIAMOND_BLOCK\n"
            + "      size: 11\n"
            + "      height: 5\n"
            + "      recipe: {shape: [\"DDD\", \"DBD\", \"DDD\"], keys: {D: DIAMOND, B: DIAMOND_BLOCK}}\n"
            + "    # 4. Большой: изумрудная руда, добытая киркой с шёлковым касанием\n"
            + "    large:\n"
            + "      item: EMERALD_ORE\n"
            + "      size: 21\n"
            + "      height: 10\n"
            + "      silk-touch: [EMERALD_ORE, DEEPSLATE_EMERALD_ORE]\n"
            + "    # 5. Защищённый: крафт из 9 незеритовых слитков вместо обычного незеритового блока (replaces-vanilla: [] - вернуть его)\n"
            + "    protected:\n"
            + "      item: NETHERITE_BLOCK\n"
            + "      recipe: {shape: [\"NNN\", \"NNN\", \"NNN\"], keys: {N: NETHERITE_INGOT}}\n"
            + "      replaces-vanilla: [netherite_block]\n"
            + "      size: 31\n"
            + "      height: 15\n"
            + "      durability: 1\n"
            + "    # 6. Уникальный: пока скрыт, игрокам не выдаётся (потом магазин). Прочность чинит /ps unhide\n"
            + "    unique:\n"
            + "      item: ANCIENT_DEBRIS  # пока скрыт\n"
            + "      hidden: true\n"
            + "      no-base-search: true\n"
            + "      size: 31\n"
            + "      height: 15\n"
            + "      durability: 4\n";

    /** The background of the claim block texts, added once to files that lack it (the bundled file has the same). */
    static final String HOLOGRAM = ""
            + "# Голограмма над блоком привата. background: фон текста \"#AARRGGBB\" (AA - прозрачность: 00 - нет фона, FF - сплошной),\n"
            + "# \"#20000000\" - почти прозрачный, default - как у игры. Тень у текста остаётся.\n"
            + "hologram:\n"
            + "  background: \"#20000000\"\n";

        /** Sections of newer versions, added once at the end of an older file (a test keeps the bundled file the same). */
    static final String EXTRA = ""
            + "# Магазин улучшений: ПКМ по блоку привата (хозяин или свой). ЛКМ - купить за уровни опыта, ПКМ - за аметисты.\n"
            + "# Покупка на minutes минут, повторная прибавляет время. tiers: для каких блоков. for: members (свои) или strangers (чужие).\n"
            + "# effect + level: эффект тем, кто в привате; damage-percent: урон своих больше; xp-percent: опыта своим больше; notice: хозяевам пишет, кто вошёл.\n"
            + "# Названия и описания: gui.claim-upgrades в lang/.../claims.yml\n"
            + "upgrades:\n"
            + "  minutes: 60\n"
            + "  # На сколько тиков ставится эффект; обновляется каждую секунду, после выхода из привата снимается.\n"
            + "  pulse-ticks: 140\n"
            + "  list:\n"
            + "    damage: {item: IRON_SWORD, slot: 1, levels: 50, amethysts: 25, tiers: [tiny, little, medium, large, protected, unique], damage-percent: 10}\n"
            + "    invisibility: {item: POTION, slot: 3, levels: 100, amethysts: 169, tiers: [medium, large, protected, unique], effect: invisibility, level: 1, for: members}\n"
            + "    experience: {item: EXPERIENCE_BOTTLE, slot: 5, levels: 100, amethysts: 169, tiers: [large, protected, unique], xp-percent: 10}\n"
            + "    haste: {item: GOLDEN_PICKAXE, slot: 7, levels: 100, amethysts: 169, tiers: [large, protected, unique], effect: haste, level: 2, for: members}\n"
            + "    slowness: {item: COBWEB, slot: 11, levels: 100, amethysts: 169, tiers: [protected, unique], effect: slowness, level: 1, for: strangers}\n"
            + "    resistance: {item: \"TURTLE_SCUTE|SCUTE\", slot: 13, levels: 75, amethysts: 99, tiers: [protected, unique], effect: resistance, level: 1, for: members}\n"
            + "    health: {item: RED_DYE, slot: 15, levels: 100, amethysts: 169, tiers: [protected, unique], effect: health_boost, level: 1, for: members}\n"
            + "    wither: {item: WITHER_ROSE, slot: 21, levels: 150, amethysts: 299, tiers: [unique], effect: wither, level: 1, for: strangers}\n"
            + "    notice: {item: BELL, slot: 23, levels: 150, amethysts: 299, tiers: [unique], notice: true}\n"
            + "\n"
            + "# Прочность региона (/ps upgrade): больше прочности за незеритовые слитки. costs: слитков от прочности блока до этой,\n"
            + "# с большей прочности платится разница (3 -> 5 = 39 - 18 = 21). Наибольшая прочность - последняя в таблице.\n"
            + "strength:\n"
            + "  tiers: [protected, unique]\n"
            + "  item: NETHERITE_INGOT\n"
            + "  costs:\n"
            + "    protected: {2: 9, 3: 18, 4: 27, 5: 39, 6: 54}\n"
            + "    unique: {5: 12, 6: 27, 7: 45, 8: 66, 9: 90}\n"
            + "\n"
            + "# /ps unhide: починка прочности блоком того же вида (+1 за блок, не выше наибольшей).\n"
            + "repair:\n"
            + "  tiers: [unique]\n"
            ;

    private static final String[][] OLD = {
            {"    small: {item: \"COAL_BLOCK glow\", radius: 5, height: 10, price: 500}", "    small: {item: \"COAL_BLOCK glow\", radius: 5, height: 10, price: 0, hidden: true}"},
            {"    middle: {item: \"IRON_BLOCK glow\", radius: 10, height: 20, price: 2000}", "    middle: {item: \"IRON_BLOCK glow\", radius: 10, height: 20, price: 0, hidden: true}"},
            {"    big: {item: \"DIAMOND_BLOCK glow\", radius: 20, height: 0, price: 10000}", "    big: {item: \"DIAMOND_BLOCK glow\", radius: 20, height: 0, price: 0, hidden: true}"}};

    private TierUpgrade() {}

    /** The text with the six blocks and the newer sections, or the same object when it has them already. */
    /** The three first claim blocks (coal, iron, diamond) are gone: their lines leave the list, whatever they say. */
    static final java.util.regex.Pattern OLD_KIND = java.util.regex.Pattern.compile("(?m)^    (small|middle|big): \\{.*}[ \\t]*(#.*)?\\r?\\n?");

    /** Which of the three old blocks the file still has. */
    static List<String> oldKinds(String text) {
        List<String> out = new ArrayList<>();
        java.util.regex.Matcher m = OLD_KIND.matcher(text);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    static String apply(String text) {
        String out = tiers(cube(lower(OLD_KIND.matcher(text).replaceAll(""))));
        if (out.equals(text)) {
            return text;
        }
        if (!out.matches("(?s)(.*\\n)?hologram:.*")) { // the look of the texts over the blocks
            String nl = out.contains("\r\n") ? "\r\n" : "\n";
            out = out + (out.isEmpty() || out.endsWith("\n") ? "" : nl) + nl + HOLOGRAM.replace("\n", nl);
        }
        if (!out.matches("(?s)(.*\\n)?upgrades:.*")) {
            String nl = out.contains("\r\n") ? "\r\n" : "\n";
            out = out + (out.isEmpty() || out.endsWith("\n") ? "" : nl) + nl + EXTRA.replace("\n", nl);
        }
        return out.equals(text) ? text : out;
    }

    /**
     * The protected block starts at durability 1 now, it was 2. A file of that time gets 1 and former-durability: 2, so that
     * claims and items of that time keep what they had (see ClaimsModule). Once: the file is version 3 then.
     */
    static String lower(String text) {
        if (!text.contains(MARK2)) {
            return text;
        }
        String nl = text.contains("\r\n") ? "\r\n" : "\n";
        String[] lines = text.split("\r?\n", -1);
        StringBuilder out = new StringBuilder();
        boolean prot = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.equals(MARK2)) {
                line = MARK3;
            } else if (line.startsWith("    ") && !line.startsWith("     ") && !line.trim().startsWith("#")) {
                prot = line.trim().equals("protected:");
            } else if (prot && line.equals("      durability: 2")) {
                line = "      durability: 1" + nl + "      former-durability: 2";
            }
            out.append(line);
            if (i < lines.length - 1) {
                out.append(nl);
            }
        }
        return out.toString();
    }

    /** Whether the protected block got weaker with this change: the claims of that time must keep their durability. */
    static boolean lowered(String before, String after) {
        return before.contains(MARK2) && !before.contains("former-durability: 2") && after.contains("      former-durability: 2");
    }

    /** The claim blocks are cubes now: the six blocks of the plugin with height 0 (whole world) get their cube. */
    static final java.util.Map<String, Integer> CUBE = new java.util.LinkedHashMap<>();

    static {
        CUBE.put("tiny", 2);
        CUBE.put("little", 3);
        CUBE.put("medium", 5);
        CUBE.put("large", 10);
        CUBE.put("protected", 15);
        CUBE.put("unique", 15);
    }

    static String cube(String text) {
        if (!text.contains(MARK3)) {
            return text;
        }
        String nl = text.contains("\r\n") ? "\r\n" : "\n";
        String[] lines = text.split("\r?\n", -1);
        StringBuilder out = new StringBuilder();
        String tier = null;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.equals(MARK3)) {
                line = MARK;
            } else if (line.startsWith("    ") && !line.startsWith("     ") && !line.trim().startsWith("#")) {
                String key = line.trim();
                tier = key.endsWith(":") ? key.substring(0, key.length() - 1) : null;
            } else if (tier != null && CUBE.containsKey(tier) && line.equals("      height: 0")) {
                line = "      height: " + CUBE.get(tier);
            }
            out.append(line);
            if (i < lines.length - 1) {
                out.append(nl);
            }
        }
        return out.toString();
    }

    private static String tiers(String text) {
        if (text.contains(MARK) || text.contains(MARK2) || text.contains(MARK3)) {
            return text;
        }
        String nl = text.contains("\r\n") ? "\r\n" : "\n";
        String[] lines = text.split("\r?\n", -1);
        StringBuilder out = new StringBuilder();
        boolean section = false;
        boolean done = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            for (String[] o : OLD) {
                if (line.equals(o[0])) {
                    line = o[1];
                }
            }
            if (line.startsWith("private-blocks:")) {
                section = true;
                out.append("private-blocks:").append(nl).append(MARK).append(nl);
                if (line.trim().endsWith("{}")) { // private-blocks: {}
                    out.append("  list:").append(nl).append(TIERS.replace("\n", nl));
                    done = true;
                    section = false;
                }
                continue;
            }
            if (section && !done && line.matches("  list:\\s*(\\{\\s*})?\\s*")) {
                out.append("  list:").append(nl).append(TIERS.replace("\n", nl));
                done = true;
                continue;
            }
            if (section && !done && !line.isEmpty() && !line.startsWith(" ") && !line.startsWith("#")) { // the section ends without a list
                out.append("  list:").append(nl).append(TIERS.replace("\n", nl));
                done = true;
                section = false;
            }
            out.append(line);
            if (i < lines.length - 1) {
                out.append(nl);
            }
        }
        if (!done) {
            if (!section) {
                out.append(out.length() > 0 && !out.toString().endsWith(nl) ? nl : "").append("private-blocks:").append(nl).append(MARK).append(nl);
            } else if (!out.toString().endsWith(nl)) {
                out.append(nl);
            }
            out.append("  list:").append(nl).append(TIERS.replace("\n", nl));
        }
        return out.toString();
    }

    /** What upgrade() did. */
    enum Done { NOTHING, CHANGED, LOWERED }

    static Done upgrade(File file, Logger logger) {
        if (!file.isFile()) {
            return Done.NOTHING;
        }
        try {
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            String next = apply(text);
            if (next == text) {
                return Done.NOTHING;
            }
            SafeFile.write(file, next);
            if (text.contains(MARK3) || text.contains(MARK2)) {
                logger.info("modules/claims.yml: the claim blocks are cubes now (height 0 of the six blocks became their cube)");
            }
            List<String> gone = oldKinds(text);
            if (!gone.isEmpty()) {
                logger.info("modules/claims.yml: the old claim blocks " + gone + " are taken out; their claims stay, their items become the new blocks");
            }
            logger.info("modules/claims.yml: the claim blocks and the shop sections are brought up to date, your own settings are kept");
            return lowered(text, next) ? Done.LOWERED : Done.CHANGED;
        } catch (IOException e) {
            logger.warning("modules/claims.yml could not get the claim blocks: " + e.getMessage());
            return Done.NOTHING;
        }
    }
}
