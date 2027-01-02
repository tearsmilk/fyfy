package me.tearsmilk.totemsfy.hook;

import me.tearsmilk.totemsfy.TotemsFyPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds the bundled resource pack (textures, screen overlay and optionally the
 * core shaders) and hands it to Nexo, Oraxen or ItemsAdder to be merged.
 */
public final class PackExporter {

    private final TotemsFyPlugin plugin;
    private final File jar;

    public PackExporter(TotemsFyPlugin plugin, File jar) {
        this.plugin = plugin;
        this.jar = jar;
    }

    public File zip() throws IOException {
        File zip = new File(plugin.getDataFolder(), "pack/TotemsFy.zip");
        Files.createDirectories(zip.getParentFile().toPath());
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip.toPath()))) {
            copy((name, in) -> {
                out.putNextEntry(new ZipEntry(name));
                transfer(in, out);
                out.closeEntry();
            });
        }
        return zip;
    }

    /** @return where the pack was put; empty when no supported plugin is installed */
    public List<String> install() throws IOException {
        File zip = zip();
        List<String> done = new ArrayList<>();
        File plugins = plugin.getDataFolder().getParentFile();
        if (new File(plugins, "Nexo").isDirectory()) {
            File to = new File(plugins, "Nexo/pack/external_packs/TotemsFy.zip");
            Files.createDirectories(to.getParentFile().toPath());
            Files.copy(zip.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
            done.add("Nexo/pack/external_packs/TotemsFy.zip");
        }
        if (new File(plugins, "Oraxen").isDirectory()) {
            unpack(new File(plugins, "Oraxen/pack"));
            done.add("Oraxen/pack/assets");
        }
        if (new File(plugins, "ItemsAdder").isDirectory()) {
            unpack(new File(plugins, "ItemsAdder/contents/totemsfy/resourcepack"));
            done.add("ItemsAdder/contents/totemsfy/resourcepack");
        }
        return done;
    }

    private void unpack(File folder) throws IOException {
        copy((name, in) -> {
            if (name.equals("pack.mcmeta") || name.equals("pack.png")) {
                return; // the host plugin writes its own
            }
            File to = new File(folder, name);
            // Files other packs may also have (font, shaders, vanilla item model) are never overwritten.
            if (to.exists() && !name.contains("/totemsfy/")) {
                plugin.getLogger().warning("Kept the existing " + to.getPath() + "; merge the one from pack/TotemsFy.zip by hand");
                return;
            }
            Files.createDirectories(to.getParentFile().toPath());
            Files.copy(in, to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        });
    }

    private interface Sink {
        void accept(String name, InputStream in) throws IOException;
    }

    private void copy(Sink sink) throws IOException {
        boolean shaders = plugin.getConfig().getString("screen-effect.mode", "off").equalsIgnoreCase("shader");
        try (JarFile file = new JarFile(jar)) {
            List<JarEntry> entries = Collections.list(file.entries());
            for (JarEntry e : entries) {
                String name = e.getName();
                if (e.isDirectory() || !name.startsWith("pack/")) {
                    continue;
                }
                name = name.substring("pack/".length());
                if (name.startsWith("shader_") && !shaders) {
                    continue;
                }
                if (name.equals("pack.mcmeta") && shaders || name.equals("pack.shaders.mcmeta") && !shaders) {
                    continue;
                }
                try (InputStream in = file.getInputStream(e)) {
                    sink.accept(name.equals("pack.shaders.mcmeta") ? "pack.mcmeta" : name, in);
                }
            }
        }
    }

    private static void transfer(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) > 0; ) {
            out.write(buffer, 0, n);
        }
    }
}
