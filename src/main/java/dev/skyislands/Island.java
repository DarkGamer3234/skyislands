package dev.skyislands;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

public final class Island {

    public final UUID owner;
    public String ownerName;
    public final int centerX;
    public final int centerZ;
    public int color;
    public double homeX;
    public double homeY;
    public double homeZ;
    public float homeYaw;
    public int level;
    /** True while the island is being wiped; not saved. */
    public boolean resetting;
    /** Members other than the owner. */
    public final Set<UUID> members = new LinkedHashSet<>();

    public Island(UUID owner, String ownerName, int centerX, int centerZ, int color) {
        this.owner = owner;
        this.ownerName = ownerName;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.color = color;
    }

    public boolean isMember(UUID uuid) {
        return owner.equals(uuid) || members.contains(uuid);
    }

    public int size() {
        return 1 + members.size();
    }
}
