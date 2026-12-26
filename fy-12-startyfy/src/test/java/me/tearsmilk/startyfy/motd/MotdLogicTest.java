package me.tearsmilk.startyfy.motd;

import me.tearsmilk.startyfy.util.Colors;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class MotdLogicTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private static Widths widths() throws IOException {
        return new Widths(new FileInputStream("src/main/resources/font-widths.txt"));
    }

    // ---------------------------------------------------------------- widths

    @Test
    public void widthsOfTheGame() throws IOException {
        Widths w = widths();
        assertEquals(6, w.of("A"));
        assertEquals("i 2, l 3, t 4, space 4", 13, w.of("ilt "));
        assertEquals("6 + 6 + 3 + 3 + 6", 24, w.of("Hello"));
        assertEquals("\u0428 8, \u0449 7, \u0410 6", 21, w.of("\u0428\u0449\u0410"));
        assertEquals("the arrow is not in the main font", 5, w.of("\u25ba"));
        assertEquals(2, w.of("\u00b7"));
        assertEquals(0, w.of(""));
    }

    @Test
    public void boldIsWiderUntilTheNextColour() throws IOException {
        Widths w = widths();
        assertEquals(14, w.of("\u00a7lAA"));
        assertEquals("a colour ends it", 13, w.of("\u00a7lA\u00a7cA"));
        assertEquals(13, w.of("\u00a7lA\u00a7x\u00a71\u00a72\u00a73\u00a74\u00a75\u00a76A"));
        assertEquals("the codes themselves are nothing", w.of("\u00a7lHollow"), w.of(Colors.parse("<gradient:#FFC400:#FF3D00><bold>Hollow</bold></gradient>")));
    }

    @Test
    public void middle() throws IOException {
        Widths w = widths();
        for (String text : new String[] {"A", "\u00a7lHello \u043c\u0438\u0440", Colors.parse("&l<gradient:#111111:#222222>\u0422\u0435\u0445\u0440\u0430\u0431\u043e\u0442\u044b")}) {
            String c = w.centre(text, 268);
            int left = (c.length() - text.length()) * 4;
            assertTrue(c.endsWith(text));
            assertTrue("at most half a space off: " + left, Math.abs(left - (268 - left - w.of(text))) <= 4);
        }
        String wide = String.join("", java.util.Collections.nCopies(60, "W"));
        assertEquals(wide, w.centre(wide, 268));
    }

    // ---------------------------------------------------------------- colours

    @Test
    public void oldColours() {
        assertEquals('6', Plain.near(0xFFAA00));
        assertEquals('6', Plain.near(0xFF8A00));
        assertEquals('f', Plain.near(0xFFFFFF));
        assertEquals('8', Plain.near(0x505050));
        assertEquals('b', Plain.near(0x55FFFF));
        assertEquals("\u00a76\u00a7lAB\u00a7fC", Plain.of(Colors.parse("{#FFAA00}&lA{#FFAC04}B&fC")));
        assertEquals("plain", Plain.of("plain"));
        assertEquals("\u00a7aA\u00a7lB", Plain.of("\u00a7aA\u00a7lB"));
        assertTrue(Plain.of(Colors.parse("<gradient:#FFC400:#FF3D00><bold>Hollow</bold></gradient>")).indexOf('x') < 0);
    }

    // ---------------------------------------------------------------- which one

    @Test
    public void turns() {
        Turns rotate = new Turns(Turns.Mode.ROTATE, 10, 1);
        assertEquals(rotate.pick(3, 1_000_000), rotate.pick(3, 1_009_999));
        assertEquals((rotate.pick(3, 1_000_000) + 1) % 3, rotate.pick(3, 1_010_000));
        Turns fixed = new Turns(Turns.Mode.FIXED, 10, 2);
        assertEquals(1, fixed.pick(3, 5));
        assertEquals("there is no second one", 0, fixed.pick(1, 5));
        assertEquals(0, new Turns(Turns.Mode.FIXED, 10, 0).pick(3, 5));
        Set<Integer> seen = new HashSet<>();
        Turns random = new Turns(Turns.Mode.RANDOM, 0, 0);
        for (int i = 0; i < 500; i++) {
            seen.add(random.pick(3, 5));
        }
        assertEquals(new HashSet<>(Arrays.asList(0, 1, 2)), seen);
        assertEquals(Turns.Mode.ROTATE, Turns.mode(" Rotate"));
        assertNull(Turns.mode("sometimes"));
    }

    // ---------------------------------------------------------------- the file

    @Test
    public void twoLines() {
        assertEquals(Arrays.asList("a", "b"), MotdModule.two(Arrays.asList("a", "b", "c")));
        assertEquals(Arrays.asList("a", "b"), MotdModule.two("a\nb"));
        assertEquals(Arrays.asList("a", ""), MotdModule.two(Arrays.asList("a", null)));
        assertTrue(MotdModule.two(null).isEmpty());
    }

    @Test
    public void theSwitchOfTheMaintenance() throws Exception {
        String text = new String(Files.readAllBytes(new File("src/main/resources/modules/motd.yml").toPath()), StandardCharsets.UTF_8);
        String on = MotdModule.switched(text, true);
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(on);
        assertTrue(y.getBoolean("maintenance.enabled"));
        assertTrue("the module itself is another switch", y.getBoolean("enabled"));
        assertEquals("one word is different", text, MotdModule.switched(on, false));
        assertEquals("windows", text.replace("\n", "\r\n"), MotdModule.switched(on.replace("\n", "\r\n"), false));
        assertNull(MotdModule.switched("enabled: true\n", true));
        assertNull("not the one of the next block", MotdModule.switched("maintenance:\n  motd: a\nother:\n  enabled: true\n", false));
        assertEquals("# a comment at the edge", "maintenance:\n# x\n\n  enabled: true\n", MotdModule.switched("maintenance:\n# x\n\n  enabled: false\n", true));
    }

    @Test
    public void bothLanguages() throws Exception {
        YamlConfiguration ru = new YamlConfiguration();
        ru.load(new File("src/main/resources/lang/ru_ru/motd.yml"));
        YamlConfiguration en = new YamlConfiguration();
        en.load(new File("src/main/resources/lang/en_en/motd.yml"));
        assertEquals(ru.getKeys(true), en.getKeys(true));
    }

    // ---------------------------------------------------------------- pictures

    /** A red disc with an empty margin, higher than wide. */
    private static BufferedImage logo(int width, int height, int margin) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setColor(new Color(255, 60, 0));
        g.fillRect(margin, margin, width - 2 * margin, height - 2 * margin);
        g.dispose();
        return out;
    }

    private static int alpha(BufferedImage i, int x, int y) {
        return i.getRGB(x, y) >>> 24;
    }

    @Test
    public void aBigPictureWithMargins() throws Exception {
        File file = dir.newFile("logo.png");
        ImageIO.write(logo(1254, 1254, 200), "png", file);
        BufferedImage i = IconFile.read(file);
        assertEquals(64, i.getWidth());
        assertEquals(64, i.getHeight());
        assertTrue("the margin is gone", alpha(i, 1, 1) > 200 && alpha(i, 62, 62) > 200);
        assertEquals("the colour stays", 0xFF3C00, i.getRGB(32, 32) & 0xFFFFFF);
    }

    @Test
    public void theShapeStays() {
        BufferedImage i = IconFile.fit(logo(500, 1000, 0));
        assertTrue(alpha(i, 32, 0) > 200 && alpha(i, 32, 63) > 200);
        assertTrue("half as wide, in the middle", alpha(i, 18, 32) > 200 && alpha(i, 45, 32) > 200);
        assertEquals(0, alpha(i, 14, 32));
        assertEquals(0, alpha(i, 49, 32));
    }

    /** White on nothing must not get a grey rim. */
    @Test
    public void softEdgesKeepTheirColour() {
        BufferedImage big = new BufferedImage(640, 640, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 640; x++) {
            for (int y = 0; y < 640; y++) {
                big.setRGB(x, y, Math.hypot(x - 320, y - 320) < 315 ? 0xFFFFFFFF : 0);
            }
        }
        BufferedImage i = IconFile.fit(big);
        int soft = 0;
        for (int x = 0; x < 64; x++) {
            for (int y = 0; y < 64; y++) {
                int a = alpha(i, x, y);
                if (a > 20 && a < 235) {
                    soft++;
                    assertTrue((i.getRGB(x, y) & 255) + " at " + a, (i.getRGB(x, y) & 255) > 230);
                }
            }
        }
        assertTrue("smooth", soft > 40);
    }

    @Test
    public void smallAndEmptyAndJpg() throws Exception {
        assertEquals(64, IconFile.fit(logo(16, 16, 0)).getWidth());
        assertEquals(64, IconFile.fit(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)).getWidth());
        assertEquals(64, IconFile.fit(logo(3000, 2, 0)).getHeight());
        BufferedImage flat = new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB);
        File jpg = dir.newFile("a.jpg");
        ImageIO.write(flat, "jpg", jpg);
        assertEquals("black, not empty", 255, alpha(IconFile.read(jpg), 32, 32));
    }

    @Test
    public void whatIsNoPicture() throws Exception {
        File webp = dir.newFile("a.webp");
        Files.write(webp.toPath(), "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1));
        File half = dir.newFile("half.png");
        ImageIO.write(logo(300, 300, 0), "png", half);
        Files.write(half.toPath(), Arrays.copyOf(Files.readAllBytes(half.toPath()), 60));
        for (File f : new File[] {webp, half, dir.newFile("empty.png")}) {
            try {
                IconFile.read(f);
                fail(f.getName());
            } catch (IOException e) {
                assertTrue(e.getMessage(), e.getMessage() != null);
            }
        }
    }
}
