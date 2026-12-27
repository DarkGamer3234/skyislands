package dev.skyislands;

import org.bukkit.Material;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Builds natural-looking floating islands: a wobbly outline, a gently bumpy flat top and a tapered
 * underside with the odd stalactite, instead of a perfect pyramid.
 */
final class IslandShaper {

    interface Palette {
        /**
         * @param layer 0 is the surface, higher is deeper
         * @param depth total thickness of this column
         * @param edge  0 at the centre of the island, 1 at its rim
         */
        Material pick(int layer, int depth, double edge, Random rnd);
    }

    record Spot(int x, int y, int z, double dist) {
    }

    static final class Shape {
        final int cx;
        final int y;
        final int cz;
        final List<Spot> surface;
        /** The lowest block of each column (hang roots, blossoms etc. one block below). */
        final List<Spot> bottoms;

        Shape(int cx, int y, int cz, List<Spot> surface, List<Spot> bottoms) {
            this.cx = cx;
            this.y = y;
            this.cz = cz;
            this.surface = surface;
            this.bottoms = bottoms;
        }

        /** Removes and returns a random underside spot between the two rim distances, or null. */
        Spot takeBottom(Random rnd, double minDist, double maxDist) {
            List<Integer> candidates = new ArrayList<>();
            for (int i = 0; i < bottoms.size(); i++) {
                double d = bottoms.get(i).dist();
                if (d >= minDist && d <= maxDist) {
                    candidates.add(i);
                }
            }
            if (candidates.isEmpty()) {
                return null;
            }
            return bottoms.remove(candidates.get(rnd.nextInt(candidates.size())).intValue());
        }

        /** Removes and returns a random surface spot between the two rim distances, or null. */
        Spot take(Random rnd, double minDist, double maxDist) {
            List<Integer> candidates = new ArrayList<>();
            for (int i = 0; i < surface.size(); i++) {
                double d = surface.get(i).dist();
                if (d >= minDist && d <= maxDist) {
                    candidates.add(i);
                }
            }
            if (candidates.isEmpty()) {
                return null;
            }
            return surface.remove(candidates.get(rnd.nextInt(candidates.size())).intValue());
        }

        /** Like take(), but only spots at least {@code minCheb} blocks (square distance) from the centre. */
        Spot takeOutside(Random rnd, int minCheb) {
            List<Integer> candidates = new ArrayList<>();
            for (int i = 0; i < surface.size(); i++) {
                Spot s = surface.get(i);
                if (Math.max(Math.abs(s.x() - cx), Math.abs(s.z() - cz)) >= minCheb && s.dist() < 0.92) {
                    candidates.add(i);
                }
            }
            if (candidates.isEmpty()) {
                return null;
            }
            return surface.remove(candidates.get(rnd.nextInt(candidates.size())).intValue());
        }
    }

    private IslandShaper() {
    }

    static Shape build(World w, Random rnd, int cx, int y, int cz, int radius, int maxDepth, Palette palette) {
        double p1 = rnd.nextDouble() * Math.PI * 2;
        double p2 = rnd.nextDouble() * Math.PI * 2;
        double ph = rnd.nextDouble() * Math.PI * 2;
        double a1 = 0.16 + rnd.nextDouble() * 0.10;
        double a2 = 0.08 + rnd.nextDouble() * 0.08;
        int reach = (int) Math.ceil(radius * (1 + a1 + a2)) + 1;
        List<Spot> surface = new ArrayList<>();
        List<Spot> bottoms = new ArrayList<>();

        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                double th = Math.atan2(dz, dx);
                double edge = radius * (1 + a1 * Math.sin(3 * th + p1) + a2 * Math.sin(5 * th + p2));
                if (d > edge) {
                    continue;
                }
                double f = d / edge;
                double bump = 0.5 + 0.5 * Math.sin(dx * 0.9 + ph) * Math.cos(dz * 0.8 + p2);
                int depth = 1 + (int) Math.round((1 - f * f) * maxDepth * (0.55 + 0.45 * bump));
                int top = y + ((f < 0.45 && bump > 0.85) ? 1 : 0);
                for (int i = 0; i < depth; i++) {
                    put(w, cx + dx, top - i, cz + dz, palette.pick(i, depth, f, rnd));
                }
                if (f > 0.2 && f < 0.75 && rnd.nextInt(12) == 0) {
                    int extra = 1 + rnd.nextInt(3);
                    for (int k = 0; k < extra; k++) {
                        put(w, cx + dx, top - depth - k, cz + dz, palette.pick(depth + k, depth + k + 1, f, rnd));
                    }
                }
                surface.add(new Spot(cx + dx, top, cz + dz, f));
                bottoms.add(new Spot(cx + dx, top - depth + 1, cz + dz, f));
            }
        }
        return new Shape(cx, y, cz, surface, bottoms);
    }

    static void put(World w, int x, int y, int z, Material m) {
        w.getBlockAt(x, y, z).setType(m, false);
    }
}
