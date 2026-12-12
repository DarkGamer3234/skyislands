package dev.skyislands;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** A camera path: timed frames that are smoothed with a Catmull-Rom spline on playback. */
public final class Cinematic {

    public record Frame(int tick, double x, double y, double z, double yaw, double pitch) {
    }

    public final String name;
    public final String worldName;
    public final List<Frame> frames = new ArrayList<>();

    public Cinematic(String name, String worldName) {
        this.name = name;
        this.worldName = worldName;
    }

    /** Length in ticks. */
    public int length() {
        return frames.isEmpty() ? 0 : frames.get(frames.size() - 1).tick();
    }

    public void addFrame(int tick, Location l) {
        double yaw = l.getYaw();
        if (!frames.isEmpty()) {
            double prev = frames.get(frames.size() - 1).yaw();
            yaw = prev + wrap(yaw - prev);
        }
        frames.add(new Frame(tick, l.getX(), l.getY(), l.getZ(), yaw, l.getPitch()));
    }

    private static double wrap(double d) {
        d = d % 360.0;
        if (d >= 180.0) {
            d -= 360.0;
        } else if (d < -180.0) {
            d += 360.0;
        }
        return d;
    }

    /** Camera position at the given tick (clamped to the first/last frame). */
    public Location at(World w, double t) {
        int n = frames.size();
        if (n == 0) {
            return null;
        }
        if (n == 1 || t <= frames.get(0).tick()) {
            return toLoc(w, frames.get(0));
        }
        if (t >= frames.get(n - 1).tick()) {
            return toLoc(w, frames.get(n - 1));
        }
        int i = 0;
        while (i < n - 2 && frames.get(i + 1).tick() <= t) {
            i++;
        }
        Frame f1 = frames.get(i);
        Frame f2 = frames.get(i + 1);
        Frame f0 = frames.get(Math.max(i - 1, 0));
        Frame f3 = frames.get(Math.min(i + 2, n - 1));
        double span = Math.max(1, f2.tick() - f1.tick());
        double u = (t - f1.tick()) / span;
        double pitch = cr(f0.pitch(), f1.pitch(), f2.pitch(), f3.pitch(), u);
        return new Location(w,
                cr(f0.x(), f1.x(), f2.x(), f3.x(), u),
                cr(f0.y(), f1.y(), f2.y(), f3.y(), u),
                cr(f0.z(), f1.z(), f2.z(), f3.z(), u),
                (float) cr(f0.yaw(), f1.yaw(), f2.yaw(), f3.yaw(), u),
                (float) Math.max(-90.0, Math.min(90.0, pitch)));
    }

    private static Location toLoc(World w, Frame f) {
        return new Location(w, f.x(), f.y(), f.z(), (float) f.yaw(), (float) f.pitch());
    }

    private static double cr(double p0, double p1, double p2, double p3, double u) {
        double u2 = u * u;
        double u3 = u2 * u;
        return 0.5 * ((2 * p1) + (-p0 + p2) * u
                + (2 * p0 - 5 * p1 + 4 * p2 - p3) * u2
                + (-p0 + 3 * p1 - 3 * p2 + p3) * u3);
    }

    public void save(File dir) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.set("world", worldName);
        List<String> lines = new ArrayList<>();
        for (Frame f : frames) {
            lines.add(f.tick() + "," + f.x() + "," + f.y() + "," + f.z() + "," + f.yaw() + "," + f.pitch());
        }
        y.set("frames", lines);
        dir.mkdirs();
        y.save(new File(dir, name + ".yml"));
    }

    public static Cinematic load(File file) {
        String fileName = file.getName();
        String name = fileName.substring(0, fileName.length() - ".yml".length());
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        Cinematic c = new Cinematic(name, y.getString("world", "world"));
        for (String line : y.getStringList("frames")) {
            String[] p = line.split(",");
            if (p.length != 6) {
                continue;
            }
            try {
                c.frames.add(new Frame(Integer.parseInt(p[0].trim()),
                        Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]),
                        Double.parseDouble(p[4]), Double.parseDouble(p[5])));
            } catch (NumberFormatException ignored) {
                // skip bad frame
            }
        }
        return c.frames.isEmpty() ? null : c;
    }
}
