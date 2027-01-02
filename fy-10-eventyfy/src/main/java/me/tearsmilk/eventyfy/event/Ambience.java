package me.tearsmilk.eventyfy.event;

import me.tearsmilk.eventyfy.EventyFyPlugin;
import me.tearsmilk.eventyfy.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.concurrent.ThreadLocalRandom;

/** Shaking ground, smoke and rumble around the place. What the eruption itself shows belongs to Eruptions. */
public final class Ambience {

    private final EventyFyPlugin plugin;

    public Ambience(EventyFyPlugin plugin) {
        this.plugin = plugin;
    }

    /** Every second on the global thread. */
    public void second(Volcano v) {
        Phase phase = v.phase();
        double force = phase == Phase.COUNTDOWN ? 0 : phase == Phase.TREMOR ? 0.4 + 0.6 * v.progress() : phase == Phase.GROWTH ? 0.8
                : phase == Phase.RUMBLE ? 1 : phase == Phase.SINKING ? 0.6 : -1;
        if (force < 0) {
            return;
        }
        Place p = v.place();
        plugin.sched().regionLater(p.at(0), () -> smoke(v, phase, force), 1L);
        if (force > 0) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                plugin.sched().entity(player, () -> shake(v, player, force));
            }
        }
    }

    private void smoke(Volcano v, Phase phase, double force) {
        if (v.phase() != phase) {
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Place p = v.place();
        Particle smoke = Compat.particle("campfire_signal_smoke");
        Location middle = v.mountain() != null && phase == Phase.RUMBLE ? v.mountain().crater() : p.at(1.2);
        for (int i = 0; i < 2 + 8 * force; i++) { // rises by itself: count 0 makes the offset a speed
            Location at = middle.clone().add(r.nextGaussian() * 1.5, 0, r.nextGaussian() * 1.5);
            p.world.spawnParticle(smoke, at, 0, 0, 0.09 + r.nextDouble() * 0.05, 0, 1, null, true);
        }
        if (phase == Phase.COUNTDOWN || phase == Phase.TREMOR) { // cracks smoke where the mountain will stand
            for (int i = 0; i < 4 + 20 * force; i++) {
                double angle = r.nextDouble() * Math.PI * 2;
                double far = Math.sqrt(r.nextDouble()) * p.radius;
                int x = (int) Math.floor(p.x + Math.cos(angle) * far);
                int z = (int) Math.floor(p.z + Math.sin(angle) * far);
                int y = p.groundAt(x, z);
                if (y != Place.NO_GROUND) {
                    Location at = new Location(p.world, x + 0.5, y + 1.1, z + 0.5);
                    Compat.spawn(p.world, Compat.particle(r.nextInt(3) == 0 ? "lava" : "large_smoke"), at, 2, 0.3, 0.02, v.kind.color);
                }
            }
        }
        if (phase == Phase.TREMOR && !plugin.getConfig().getString("sounds.steam").isEmpty()) {
            Compat.sound(p.at(1), plugin.getConfig().getString("sounds.steam"), 2f, 0.6f);
        }
    }

    /** Thread of the player. */
    private void shake(Volcano v, Player player, double force) {
        if (!v.inZone(player.getLocation()) || player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        String sound = plugin.getConfig().getString("sounds.rumble-near");
        if (sound != null && !sound.isEmpty()) {
            player.playSound(player.getLocation(), sound, (float) (0.4 + force * 0.6), 0.5f + r.nextFloat() * 0.2f);
        }
        Block under = player.getLocation().getBlock().getRelative(BlockFace.DOWN);
        if (under.getType() != Material.AIR && under.getType().isBlock() && under.getType().isSolid()) {
            player.getWorld().spawnParticle(Compat.particle("BLOCK") != null ? Compat.particle("BLOCK") : Compat.particle("BLOCK_CRACK"),
                    player.getLocation(), (int) (10 + 20 * force), 1.2, 0.1, 1.2, 0, under.getBlockData());
            if (plugin.getConfig().getBoolean("tremor.shake") && !player.isInsideVehicle() && !player.isFlying() && !player.isSneaking()) {
                player.setVelocity(player.getVelocity().add(new Vector((r.nextDouble() - 0.5) * 0.12 * force, 0.12 * force, (r.nextDouble() - 0.5) * 0.12 * force)));
            }
        }
    }
}
