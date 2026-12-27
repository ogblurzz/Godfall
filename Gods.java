package smp.godfall;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import java.util.*;

final class Gods implements Listener {
    private final Godfall plugin;
    /** True while an ability is dealing damage, so it cannot trigger melee effects. */
    boolean casting;
    private final Map<UUID, Deque<Location>> trails = new HashMap<>();

    Gods(Godfall plugin) { this.plugin = plugin; }

    static long now() { return System.currentTimeMillis(); }

    boolean active(Player p, String timer) { return plugin.data(p).getLong(timer) > now(); }

    void start(Player p, String timer, double seconds) { plugin.data(p).set(timer, now() + (long) (seconds * 1000)); }

    static void effect(Player p, PotionEffectType type, int level, double seconds) {
        // Vanilla keeps a stronger effect from another source.
        p.addPotionEffect(new PotionEffect(type, (int) (seconds * 20), level - 1, true, false, true));
    }

    void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Deque<Location> trail = trails.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
            trail.add(p.getLocation());
            while (trail.size() > 15) trail.poll();

            // Passives come from the relic a player carries.
            God god = carried(p);
            int tier = god == null ? 0 : level(p, god);
            double health = 0;
            if (tier >= 1) switch (god) {
                case VEYRATH -> { effect(p, PotionEffectType.SPEED, tier >= 2 ? 2 : 1, 3); if (tier >= 3) effect(p, PotionEffectType.HASTE, 2, 3); }
                case MALACHAR -> { effect(p, PotionEffectType.FIRE_RESISTANCE, 1, 3); if (tier >= 3) health += 2; }
                case AURELION -> effect(p, PotionEffectType.RESISTANCE, 1, 3);
                case ORYNDOR -> effect(p, PotionEffectType.WEAVING, 1, 3);
                case DRAVOK -> effect(p, PotionEffectType.STRENGTH, 1, 3);
                case ECLYRIUS -> { effect(p, PotionEffectType.SPEED, 1, 3); effect(p, PotionEffectType.FIRE_RESISTANCE, 1, 3); health += 10; }
            }
            if (active(p, "frail")) health -= plugin.num(God.AURELION, "health-penalty");
            setHealthBonus(p, health);
        }
    }

    private int level(Player p, God g) {
        return plugin.getConfig().getBoolean("gods." + g.key() + ".enabled") ? plugin.tier(p, g) : 0;
    }

    private void setHealthBonus(Player p, double amount) {
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        NamespacedKey key = new NamespacedKey(plugin, "vitality");
        AttributeModifier old = max.getModifier(key);
        if ((old == null ? 0 : old.getAmount()) == amount) return;
        max.removeModifier(key);
        if (amount != 0) max.addModifier(new AttributeModifier(key, amount, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
        if (!p.isDead() && p.getHealth() > max.getValue()) p.setHealth(max.getValue());
    }

    private NamespacedKey relicKey() { return new NamespacedKey(plugin, "relic"); }

    God relicGod(ItemStack it) {
        if (it == null || !it.hasItemMeta() || !it.getItemMeta().getPersistentDataContainer().has(relicKey(), PersistentDataType.STRING)) return null;
        String key = it.getItemMeta().getPersistentDataContainer().get(relicKey(), PersistentDataType.STRING);
        return key == null ? null : God.of(key);
    }

    God carried(Player p) {
        for (ItemStack it : p.getInventory().getContents()) if (relicGod(it) != null) return relicGod(it);
        return null;
    }

    /** A player carries one relic at a time, so passives cannot be stacked. */
    void claim(Player p, God g) {
        if (level(p, g) < 1) { Godfall.say(p, "Unlock " + g.label + " first."); return; }
        for (ItemStack it : p.getInventory().getContents()) if (relicGod(it) != null) p.getInventory().remove(it);
        if (relicGod(p.getInventory().getItemInOffHand()) != null) p.getInventory().setItemInOffHand(null);
        ItemStack relic = new ItemStack(Material.WARPED_FUNGUS_ON_A_STICK);
        ItemMeta m = relic.getItemMeta();
        m.displayName(Component.text("Relic of " + g.label));
        m.lore(List.of(Component.text("Passive: " + passive(g)), Component.text("Right-click: " + ability(g))));
        m.setItemModel(new NamespacedKey("godfall", "relic_" + g.key()));
        m.getPersistentDataContainer().set(relicKey(), PersistentDataType.STRING, g.key());
        relic.setItemMeta(m);
        if (!p.getInventory().addItem(relic).isEmpty()) Godfall.say(p, "Make room in your inventory, then claim again.");
    }

    static String passive(God g) {
        return switch (g) {
            case VEYRATH -> "Speed";
            case MALACHAR -> "Fire Resistance";
            case AURELION -> "Resistance";
            case ORYNDOR -> "Weaving";
            case DRAVOK -> "Strength";
            case ECLYRIUS -> "Speed, Fire Resistance, 15 hearts";
        };
    }

    static String ability(God g) {
        return switch (g) {
            case VEYRATH -> "Shadowstep";
            case MALACHAR -> "Blood Pact";
            case AURELION -> "Divine Shield";
            case ORYNDOR -> "True Sight";
            case DRAVOK -> "Destroying Blow";
            case ECLYRIUS -> "Cosmic spell (sneak to switch)";
        };
    }

    @SuppressWarnings("deprecation")
    @EventHandler public void cast(PlayerInteractEvent e) {
        God g = relicGod(e.getItem());
        if (g == null) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        var block = e.getClickedBlock();
        if (block != null && (block.getType() == Material.LODESTONE || (block.getType().isInteractable() && !p.isSneaking()))) return;
        e.setCancelled(true);
        String spell = plugin.data(p).getString("spell", "starfall");
        if (g == God.ECLYRIUS && p.isSneaking()) {
            spell = switch (spell) { case "starfall" -> "riftwalk"; case "riftwalk" -> "collapse"; default -> "starfall"; };
            plugin.data(p).set("spell", spell);
            p.sendActionBar(Component.text("Spell: " + spell));
            return;
        }
        use(p, g, spell);
    }

    void use(Player p, God g, String spell) {
        if (relicGod(p.getInventory().getItemInMainHand()) != g && relicGod(p.getInventory().getItemInOffHand()) != g) {
            Godfall.say(p, "Hold the Relic of " + g.label + "."); return;
        }
        int tier = level(p, g);
        if (tier < 1) { Godfall.say(p, "You have not unlocked " + g.label + " or it is disabled."); return; }
        String cd = "cooldown." + g.key();
        long left = plugin.data(p).getLong(cd) - now();
        if (left > 0) { p.sendActionBar(Component.text(g.label + " ready in " + (left / 1000 + 1) + "s")); return; }
        boolean used = switch (g) {
            case VEYRATH -> dash(p, tier);
            case MALACHAR -> { start(p, "pact", plugin.num(g, "duration")); plugin.data(p).set("healed", 0.0); yield true; }
            case AURELION -> shield(p, tier);
            case ORYNDOR -> sight(p, tier);
            case DRAVOK -> smash(p, tier);
            case ECLYRIUS -> cosmic(p, tier, spell == null ? "starfall" : spell);
        };
        if (!used) return;
        start(p, cd, plugin.num(g, "cooldown"));
        plugin.save(p);
        p.sendActionBar(Component.text(g.label + " invoked"));
    }

    List<Player> enemies(Player p, Location at, double radius) {
        List<Player> out = new ArrayList<>();
        for (Player o : at.getWorld().getPlayers())
            if (!o.equals(p) && !plugin.teams.same(p, o) && o.getGameMode() != GameMode.SPECTATOR
                    && o.getGameMode() != GameMode.CREATIVE && o.getLocation().distanceSquared(at) <= radius * radius) out.add(o);
        return out;
    }

    private void hurt(Player caster, Player target, double amount) {
        casting = true;
        try { target.damage(amount, caster); } finally { casting = false; }
    }

    /** Furthest spot along the look direction before a solid block. */
    private Location path(Player p, double distance) {
        Location from = p.getLocation(), best = from.clone();
        Vector dir = from.getDirection().setY(0);
        if (dir.lengthSquared() < 0.01) return best;
        dir.normalize();
        for (double d = 0.5; d <= distance; d += 0.5) {
            Location next = from.clone().add(dir.clone().multiply(d));
            if (!next.getBlock().isPassable() || !next.clone().add(0, 1, 0).getBlock().isPassable()
                    || !next.getWorld().getWorldBorder().isInside(next)) break;
            best = next;
        }
        return best;
    }

    private boolean dash(Player p, int tier) {
        boolean boosted = tier >= 3 && active(p, "boost");
        Location from = p.getLocation(), to = path(p, plugin.num(God.VEYRATH, boosted ? "boosted-distance" : "distance"));
        double damage = plugin.num(God.VEYRATH, "damage") + plugin.num(God.VEYRATH, "damage-per-kill")
                * Math.min(plugin.data(p).getInt("streak"), plugin.num(God.VEYRATH, "max-kill-stacks"));
        Vector line = to.toVector().subtract(from.toVector());
        for (Player o : enemies(p, from, line.length() + 1)) {
            Vector rel = o.getLocation().toVector().subtract(from.toVector());
            double t = Math.max(0, Math.min(1, rel.dot(line) / Math.max(0.01, line.lengthSquared())));
            if (rel.distance(line.clone().multiply(t)) < 1.5) hurt(p, o, damage);
        }
        p.getWorld().spawnParticle(Particle.PORTAL, from, 40);
        p.teleport(to);
        p.getWorld().playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
        plugin.data(p).set("boost", 0);
        return true;
    }

    private boolean shield(Player p, int tier) {
        God g = God.AURELION;
        double radius = plugin.num(g, "radius") + plugin.num(g, "radius-per-tier") * (tier - 1);
        double seconds = plugin.num(g, "duration") + plugin.num(g, "duration-per-tier") * (tier - 1);
        double pool = plugin.num(g, "shield") + plugin.num(g, "shield-per-tier") * (tier - 1);
        boolean allies = false;
        for (Player o : p.getWorld().getPlayers()) {
            boolean ally = !o.equals(p) && plugin.teams.same(p, o) && o.getLocation().distance(p.getLocation()) <= radius;
            if (!ally && !o.equals(p)) continue;
            allies |= ally;
            plugin.data(o).set("shield", pool);
            start(o, "shieldUntil", seconds);
            plugin.data(o).set("guard", p.getUniqueId().toString());
            o.getWorld().spawnParticle(Particle.END_ROD, o.getLocation().add(0, 1, 0), 25);
        }
        if (allies && tier >= 2) start(p, "frail", seconds);
        return true;
    }

    private boolean sight(Player p, int tier) {
        God g = God.ORYNDOR;
        double radius = plugin.num(g, "radius") + plugin.num(g, "radius-per-tier") * (tier - 1);
        int found = 0;
        for (Player o : enemies(p, p.getLocation(), radius)) {
            boolean armoured = Arrays.stream(o.getInventory().getArmorContents()).anyMatch(i -> i != null && !i.isEmpty());
            if (o.hasPotionEffect(PotionEffectType.INVISIBILITY) && armoured) continue;
            found++;
            Godfall.say(p, o.getName() + ": " + (int) o.getLocation().distance(p.getLocation()) + " blocks");
            if (tier >= 2) {
                effect(o, PotionEffectType.GLOWING, 1, plugin.num(g, "glow-seconds"));
                for (Location l : trails.getOrDefault(o.getUniqueId(), new ArrayDeque<>()))
                    if (l.getWorld().equals(p.getWorld()))
                        p.spawnParticle(Particle.CRIT, l.clone().add(0, 0.2, 0), 8, 0.2, 0, 0.2, 0);
            }
        }
        if (found == 0) Godfall.say(p, "No enemies nearby.");
        return true;
    }

    private boolean smash(Player p, int tier) {
        God g = God.DRAVOK;
        if (p.getHealth() <= plugin.num(g, "health-cost")) { Godfall.say(p, "Not enough health."); return false; }
        p.setHealth(p.getHealth() - plugin.num(g, "health-cost"));
        start(p, "smash", 10);
        if (tier >= 2) {
            p.getWorld().spawnParticle(Particle.EXPLOSION, p.getLocation(), 6, 2, 0.2, 2);
            for (Player o : enemies(p, p.getLocation(), plugin.num(g, "shockwave-radius"))) hurt(p, o, plugin.num(g, "shockwave-damage"));
        }
        return true;
    }

    private boolean cosmic(Player p, int tier, String spell) {
        God g = God.ECLYRIUS;
        int needed = switch (spell) { case "riftwalk" -> 2; case "collapse" -> 3; default -> 1; };
        if (tier < needed) { Godfall.say(p, spell + " needs tier " + needed + "."); return false; }
        if (spell.equals("riftwalk")) {
            p.teleport(path(p, plugin.num(g, "riftwalk-distance")));
            return true;
        }
        var hit = p.getWorld().rayTraceBlocks(p.getEyeLocation(), p.getEyeLocation().getDirection(), plugin.num(g, "range"));
        Location target = hit != null ? hit.getHitPosition().toLocation(p.getWorld())
                : p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(plugin.num(g, "range")));
        boolean collapse = spell.equals("collapse");
        double radius = plugin.num(g, "radius");
        Location start = p.getEyeLocation();
        Vector step = target.toVector().subtract(start.toVector()).multiply(1.0 / 20);
        new BukkitRunnable() {
            int t;
            @Override public void run() {
                if (!p.isOnline()) { cancel(); return; }
                t++;
                if (collapse && t <= 60) {
                    target.getWorld().spawnParticle(Particle.PORTAL, target, 30);
                    for (Player o : enemies(p, target, radius * 1.5)) {
                        Vector pull = target.toVector().subtract(o.getLocation().toVector());
                        if (pull.lengthSquared() > 1) o.setVelocity(pull.normalize().multiply(0.3));
                    }
                } else if (!collapse && t <= 20) {
                    start.getWorld().spawnParticle(Particle.END_ROD, start.add(step), 5);
                } else {
                    target.getWorld().spawnParticle(Particle.EXPLOSION, target, 10, 2, 1, 2);
                    target.getWorld().playSound(target, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
                    for (Player o : enemies(p, target, radius)) hurt(p, o, plugin.num(g, collapse ? "collapse-damage" : "starfall-damage"));
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return true;
    }
}
