package me.tearsmilk.meteorfy.meteor;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The original blocks of one crater, as written to craters/ID.yml. */
public final class Journal {

    public final String id;
    public final String world;
    public final UUID worldId;
    /** Cells per chunk, the lowest first. The key is {@link #chunk}. */
    public final Map<Long, List<Cell>> chunks = new LinkedHashMap<>();
    /** When the blocks were last put back; 0 while the crater is in the world. */
    public volatile long restoredAt;

    public Journal(String id, String world, UUID worldId, Collection<Cell> cells) {
        this.id = id;
        this.world = world;
        this.worldId = worldId;
        List<Cell> sorted = new ArrayList<>(cells);
        sorted.sort((a, b) -> Integer.compare(a.y, b.y));
        for (Cell c : sorted) {
            chunks.computeIfAbsent(chunk(c.x >> 4, c.z >> 4), k -> new ArrayList<>()).add(c);
        }
    }

    public static long chunk(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }

    public static int chunkX(long key) {
        return (int) (key >> 32);
    }

    public static int chunkZ(long key) {
        return (int) key;
    }

    public String write() {
        Map<String, Integer> palette = new LinkedHashMap<>();
        StringBuilder cells = new StringBuilder("cells:\n");
        for (List<Cell> list : chunks.values()) {
            for (Cell c : list) {
                cells.append("- ").append(c.x).append(' ').append(c.y).append(' ').append(c.z).append(' ')
                        .append(index(palette, c.original)).append(' ').append(index(palette, c.placed)).append('\n');
            }
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().header("Original blocks under a meteorite. Do not edit or delete: the terrain is restored from this file.");
        yaml.set("world", world);
        yaml.set("world-id", worldId.toString());
        yaml.set("restored-at", restoredAt);
        yaml.set("palette", new ArrayList<>(palette.keySet()));
        return yaml.saveToString() + (palette.isEmpty() ? "cells: []\n" : cells); // by hand: the library is slow with thousands of lines
    }

    private static int index(Map<String, Integer> palette, String data) {
        Integer i = palette.get(data);
        if (i == null) {
            i = palette.size();
            palette.put(data, i);
        }
        return i;
    }

    public static Journal read(File file) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
            List<String> palette = yaml.getStringList("palette");
            List<Cell> cells = new ArrayList<>();
            for (String line : yaml.getStringList("cells")) {
                String[] p = line.split(" ");
                Cell c = new Cell(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]),
                        palette.get(Integer.parseInt(p[4])), Cell.Kind.AIR);
                c.original = palette.get(Integer.parseInt(p[3]));
                cells.add(c);
            }
            Journal j = new Journal(file.getName().replace(".yml", ""), yaml.getString("world", ""),
                    UUID.fromString(yaml.getString("world-id", "")), cells);
            j.restoredAt = yaml.getLong("restored-at", 0);
            return j;
        } catch (InvalidConfigurationException | RuntimeException e) {
            throw new IOException(e.getMessage(), e);
        }
    }
}
