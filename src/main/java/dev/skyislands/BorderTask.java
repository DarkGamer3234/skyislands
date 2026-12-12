package dev.skyislands;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Draws each island's border in its owner's colour and shows enter/leave messages. */
public final class BorderTask extends BukkitRunnable {

    private static final UUID NONE = new UUID(0L, 0L);

    private final SkyIslandsPlugin plugin;
    private final IslandManager manager;
    private final Set<UUID> hidden = ConcurrentHashMap.newKeySet();
    private final Map<UUID, UUID> lastIsland = new HashMap<>();

    public BorderTask(SkyIslandsPlugin plugin, IslandManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    /** @return true if borders are now hidden for this player. */
    public boolean toggleHidden(UUID id) {
        if (!hidden.remove(id)) {
            hidden.add(id);
            return true;
        }
        return false;
    }

    @Override
    public void run() {
        FileConfiguration cfg = plugin.getConfig();
        boolean particles = cfg.getBoolean("border.particles", true);
        double range = cfg.getDouble("border.view-range", 24.0);
        double step = Math.max(0.5, cfg.getDouble("border.spacing", 2.0));
        float size = (float) cfg.getDouble("border.particle-size", 1.4);

        lastIsland.keySet().removeIf(id -> plugin.getServer().getPlayer(id) == null);

        for (Player p : manager.world().getPlayers()) {
            Location pl = p.getLocation();
            handleEnterLeave(p, manager.islandAt(pl));
            if (!particles || hidden.contains(p.getUniqueId())) {
                continue;
            }
            for (Island is : manager.islandsAround(pl)) {
                drawBorder(p, pl, is, range, step, size);
            }
        }
    }

    private void handleEnterLeave(Player p, Island at) {
        UUID current = at == null ? NONE : at.owner;
        UUID prev = lastIsland.put(p.getUniqueId(), current);
        if (current.equals(prev == null ? NONE : prev)) {
            return;
        }
        if (at != null) {
            TextColor c = TextColor.color(at.color);
            if (at.isMember(p.getUniqueId())) {
                p.sendActionBar(Component.text("Your island", c));
            } else {
                p.sendActionBar(Component.text("Entering ", NamedTextColor.GRAY)
                        .append(Component.text(at.ownerName + "'s island", c)));
            }
        } else if (prev != null && !prev.equals(NONE)) {
            p.sendActionBar(Component.text("Leaving the island", NamedTextColor.GRAY));
        }
    }

    private void drawBorder(Player p, Location pl, Island is, double range, double step, float size) {
        int r = manager.radius();
        double minX = is.centerX - r;
        double maxX = is.centerX + r + 1;
        double minZ = is.centerZ - r;
        double maxZ = is.centerZ + r + 1;
        double px = pl.getX();
        double pz = pl.getZ();

        if (px < minX - range || px > maxX + range || pz < minZ - range || pz > maxZ + range) {
            return;
        }

        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(is.color), size);
        double y0 = Math.floor((pl.getY() - 3) / 2.0) * 2.0;
        double y1 = y0 + 10;

        // Edges running along X (constant Z)
        double xs = Math.max(minX, px - range);
        double xe = Math.min(maxX, px + range);
        for (double z : new double[]{minZ, maxZ}) {
            if (Math.abs(z - pz) > range) {
                continue;
            }
            for (double x = alignUp(xs, minX, step); x <= xe; x += step) {
                column(p, x, z, y0, y1, dust);
            }
        }

        // Edges running along Z (constant X)
        double zs = Math.max(minZ, pz - range);
        double ze = Math.min(maxZ, pz + range);
        for (double x : new double[]{minX, maxX}) {
            if (Math.abs(x - px) > range) {
                continue;
            }
            for (double z = alignUp(zs, minZ, step); z <= ze; z += step) {
                column(p, x, z, y0, y1, dust);
            }
        }
    }

    private static double alignUp(double value, double origin, double step) {
        return origin + Math.ceil((value - origin) / step) * step;
    }

    private static void column(Player p, double x, double z, double y0, double y1, Particle.DustOptions dust) {
        for (double y = y0; y <= y1; y += 2.0) {
            p.spawnParticle(Particle.DUST, x, y, z, 1, 0, 0, 0, 0, dust);
        }
    }
}
