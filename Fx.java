package smp.godfall;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

/** Particle shapes drawn in each god's colour. */
final class Fx {
    private final Godfall plugin;

    Fx(Godfall plugin) { this.plugin = plugin; }

    private int density() { return Math.max(1, Math.min(4, plugin.getConfig().getInt("effects.density"))); }

    private void dot(Location at, God g) {
        if (plugin.getConfig().getBoolean("effects.particles"))
            at.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, new Particle.DustOptions(g.colour, 1.3f));
    }

    void ring(Location centre, double radius, God g) {
        int points = (int) Math.max(8, radius * 8 * density());
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            dot(centre.clone().add(Math.cos(a) * radius, 0.1, Math.sin(a) * radius), g);
        }
    }

    void line(Location from, Location to, God g) {
        Vector step = to.toVector().subtract(from.toVector());
        int points = (int) (step.length() * 4 * density()) + 1;
        step.multiply(1.0 / points);
        Location at = from.clone();
        for (int i = 0; i < points; i++) dot(at.add(step), g);
    }

    /** A ring that grows outwards. */
    void wave(Location centre, double radius, God g) {
        Location at = centre.clone();
        new BukkitRunnable() {
            int t;
            @Override public void run() {
                ring(at, radius * ++t / 8, g);
                if (t >= 8) cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    void dome(Location centre, double radius, God g) {
        for (int i = 0; i <= 4; i++) {
            double up = Math.PI / 2 * i / 4;
            ring(centre.clone().add(0, Math.sin(up) * radius * 1.5, 0), Math.cos(up) * radius + 0.05, g);
        }
    }

    /** Two spirals rising around a player. */
    void helix(Player p, God g) {
        new BukkitRunnable() {
            int t;
            @Override public void run() {
                if (!p.isOnline() || ++t > 20) { cancel(); return; }
                for (int k = 0; k < 2; k++) {
                    double a = t * 0.6 + Math.PI * k;
                    dot(p.getLocation().add(Math.cos(a), t * 0.11, Math.sin(a)), g);
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }
}
