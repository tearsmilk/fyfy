package me.tearsmilk.startyfy.api;

import java.util.Set;
import java.util.UUID;

/** What other plugins may know about a claim. A picture of the moment: it does not change later. */
public final class ClaimInfo {

    private final String name;
    private final String world;
    private final int[] min;
    private final int[] max;
    private final Set<UUID> owners;
    private final Set<UUID> members;
    private final double[] home;

    public ClaimInfo(String name, String world, int[] min, int[] max, Set<UUID> owners, Set<UUID> members) {
        this(name, world, min, max, owners, members, null);
    }

    public ClaimInfo(String name, String world, int[] min, int[] max, Set<UUID> owners, Set<UUID> members, double[] home) {
        this.name = name;
        this.world = world;
        this.min = min;
        this.max = max;
        this.owners = owners;
        this.members = members;
        this.home = home == null ? null : home.clone();
    }

    public String getName() {
        return name;
    }

    public String getWorld() {
        return world;
    }

    /** x, y, z of the lowest corner. */
    public int[] getMin() {
        return min.clone();
    }

    /** x, y, z of the highest corner, still inside. */
    public int[] getMax() {
        return max.clone();
    }

    public Set<UUID> getOwners() {
        return owners;
    }

    /** x, y, z, yaw, pitch of the place its owner has chosen for /rg home, or null. */
    public double[] getHome() {
        return home == null ? null : home.clone();
    }

    /** Without the owners. */
    public Set<UUID> getMembers() {
        return members;
    }
}
