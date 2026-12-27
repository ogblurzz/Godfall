package smp.godfall;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** PvP damage, death rules and altar interaction and protection. */
final class Combat implements Listener {
    private final Godfall plugin;

    Combat(Godfall plugin) { this.plugin = plugin; }

    private static Player attacker(Entity e) {
        if (e instanceof Player p) return p;
        return e instanceof Projectile pr && pr.getShooter() instanceof Player p ? p : null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void pvp(EntityDamageByEntityEvent e) {
        Player a = attacker(e.getDamager());
        if (a == null || !(e.getEntity() instanceof Player v) || a.equals(v)) return;
        boolean team = plugin.teams.same(a, v);
        if (team && !plugin.teams.friendlyFire(a)) { e.setCancelled(true); return; }
        boolean melee = e.getDamager() instanceof Player && !plugin.gods.casting;
        var ad = plugin.data(a);
        double damage = e.getDamage();
        if (melee && plugin.gods.active(a, "smash")) { damage += plugin.num(God.DRAVOK, "bonus-damage"); ad.set("smash", 0); }
        if (melee && plugin.gods.active(a, "vengeance")) damage += plugin.num(God.AURELION, "vengeance-bonus");
        if (ad.getDouble("shield") > 0 && plugin.gods.active(a, "shieldUntil") && a.getUniqueId().toString().equals(ad.getString("guard")))
            damage *= plugin.num(God.AURELION, "damage-multiplier");
        e.setDamage(damage);

        if (plugin.tier(a, God.ORYNDOR) >= 3 && ThreadLocalRandom.current().nextDouble(100) < plugin.num(God.ORYNDOR, "invisible-chance-percent"))
            Gods.effect(a, PotionEffectType.INVISIBILITY, 1, plugin.num(God.ORYNDOR, "invisible-seconds"));

        long now = Gods.now();
        ad.set("combat", now);
        plugin.data(v).set("combat", now);
        // Only enemy hits are recorded, so a teammate's last hit cannot shield someone from the death penalty.
        if (!team) {
            plugin.data(v).set("hitBy", a.getUniqueId().toString());
            plugin.data(v).set("hitAt", now);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void absorbAndSteal(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player v)) return;
        var d = plugin.data(v);
        double pool = d.getDouble("shield");
        if (pool > 0 && plugin.gods.active(v, "shieldUntil")) {
            double used = Math.min(pool, e.getDamage());
            d.set("shield", pool - used);
            e.setDamage(e.getDamage() - used);
        }
        if (!(e instanceof EntityDamageByEntityEvent by) || !(by.getDamager() instanceof Player a) || plugin.gods.casting) return;
        if (!plugin.gods.active(a, "pact")) return;
        int tier = plugin.tier(a, God.MALACHAR);
        var ad = plugin.data(a);
        double limit = plugin.num(God.MALACHAR, "heal-limit") + plugin.num(God.MALACHAR, "limit-per-tier") * (tier - 1);
        double percent = plugin.num(God.MALACHAR, "lifesteal-percent") + plugin.num(God.MALACHAR, "percent-per-tier") * (tier - 1);
        double heal = Math.max(0, Math.min(e.getFinalDamage() * percent / 100, limit - ad.getDouble("healed")));
        ad.set("healed", ad.getDouble("healed") + heal);
        heal(a, heal);
    }

    private static void heal(Player p, double amount) {
        if (!p.isDead()) p.setHealth(Math.min(p.getAttribute(Attribute.MAX_HEALTH).getValue(), p.getHealth() + amount));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void death(PlayerDeathEvent e) {
        Player v = e.getEntity();
        var d = plugin.data(v);
        String by = d.getString("hitBy");
        boolean pvp = by != null && Gods.now() - d.getLong("hitAt") <= plugin.getConfig().getLong("rules.attribution-seconds") * 1000;
        d.set("hitBy", null);
        d.set("shield", 0);
        d.set("streak", 0);
        for (String timer : List.of("pact", "smash", "boost", "frail", "vengeance")) d.set(timer, 0);

        // Aurelion tier III: the protector is empowered when a shielded ally dies to an enemy.
        String guard = d.getString("guard");
        if (pvp && guard != null && plugin.gods.active(v, "shieldUntil")) {
            Player protector = Bukkit.getPlayer(UUID.fromString(guard));
            if (protector != null && !protector.equals(v) && plugin.tier(protector, God.AURELION) >= 3)
                plugin.gods.start(protector, "vengeance", plugin.num(God.AURELION, "vengeance-seconds"));
        }
        if (!pvp) { plugin.save(v); return; }

        if (e.getKeepInventory()) {
            e.setKeepInventory(false);
            e.getDrops().clear();
            for (ItemStack it : v.getInventory().getContents()) if (it != null && !it.isEmpty()) e.getDrops().add(it.clone());
            v.getInventory().clear();
        }

        Player killer = Bukkit.getPlayer(UUID.fromString(by));
        boolean reward = killer != null && !plugin.teams.same(killer, v) && !farming(killer, v);
        if (reward) {
            int loss = Math.min(d.getInt("souls"), plugin.getConfig().getInt("souls.death-loss"));
            if (loss > 0) {
                d.set("souls", d.getInt("souls") - loss);
                v.getWorld().dropItem(v.getLocation(), plugin.souls.item(loss)).setOwner(killer.getUniqueId());
            }
            plugin.souls.reward(killer, plugin.getConfig().getInt("souls.kill-reward"));
            onKill(killer);
        }

        if (d.getBoolean("ascended")) {
            d.set("ascended", false);
            d.set("souls", 0);
            d.set("offerings", null);
            for (God g : God.values()) if (g != God.ECLYRIUS) d.set("tier." + g.key(), 0);
            // The Dragon Egg cannot be kept safe in an ender chest.
            for (ItemStack it : v.getEnderChest().getContents())
                if (it != null && it.getType() == Material.DRAGON_EGG) { e.getDrops().add(it.clone()); v.getEnderChest().remove(it); }
            Bukkit.broadcast(net.kyori.adventure.text.Component.text(v.getName() + " has fallen from Ascension."));
        }
        plugin.save(v);
    }

    private boolean farming(Player a, Player b) {
        String x = a.getUniqueId().toString(), y = b.getUniqueId().toString();
        String path = "farm." + (x.compareTo(y) < 0 ? x + "_" + y : y + "_" + x);
        var g = plugin.store.global();
        if (Gods.now() - g.getLong(path) < plugin.getConfig().getLong("rules.farm-cooldown-minutes") * 60_000) return true;
        g.set(path, Gods.now());
        plugin.store.save("global");
        return false;
    }

    private void onKill(Player k) {
        var d = plugin.data(k);
        if (plugin.tier(k, God.VEYRATH) >= 1) {
            d.set("streak", d.getInt("streak") + 1);
            Gods.effect(k, PotionEffectType.SPEED, (int) Math.max(1, plugin.num(God.VEYRATH, "kill-speed-level")), plugin.num(God.VEYRATH, "kill-speed-seconds"));
            if (plugin.tier(k, God.VEYRATH) >= 3) plugin.gods.start(k, "boost", plugin.num(God.VEYRATH, "boost-seconds"));
        }
        if (plugin.tier(k, God.MALACHAR) >= 1) heal(k, plugin.num(God.MALACHAR, "kill-heal"));
        if (plugin.tier(k, God.DRAVOK) >= 3) Gods.effect(k, PotionEffectType.STRENGTH, (int) Math.max(1, plugin.num(God.DRAVOK, "kill-strength-level")), plugin.num(God.DRAVOK, "strength-seconds"));
        plugin.save(k);
    }

    @EventHandler public void quit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        long window = plugin.getConfig().getLong("rules.attribution-seconds") * 1000;
        if (plugin.getConfig().getBoolean("rules.combat-log-kill") && !p.isDead() && !Bukkit.isStopping()
                && e.getReason() == PlayerQuitEvent.QuitReason.DISCONNECTED
                && plugin.data(p).getString("hitBy") != null && Gods.now() - plugin.data(p).getLong("hitAt") <= window)
            p.setHealth(0);
        plugin.save(p);
    }

    @EventHandler public void join(PlayerJoinEvent e) { plugin.teams.refresh(); }

    private God altarAt(org.bukkit.block.Block b) {
        if (b.getType() != Material.LODESTONE) return null;
        for (God g : God.values())
            if (b.getLocation().equals(plugin.store.global().getLocation("altar." + b.getWorld().getName() + "." + g.key()))) return g;
        return null;
    }

    @EventHandler public void altar(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        God g = altarAt(e.getClickedBlock());
        if (g == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        var global = plugin.store.global();
        if (g == God.ECLYRIUS && !global.getBoolean("revealed")) { Godfall.say(p, "The altar is silent."); return; }
        var d = plugin.data(p);
        List<String> found = d.getStringList("found");
        if (!found.contains(g.key())) {
            found.add(g.key());
            d.set("found", found);
            if (global.getString("first." + g.key()) == null) {
                global.set("first." + g.key(), p.getUniqueId().toString());
                plugin.store.save("global");
                d.set("title." + g.key(), g.title);
                plugin.souls.give(p, 3);
                Bukkit.broadcast(net.kyori.adventure.text.Component.text(p.getName() + " is now " + g.title + "!"));
            }
            plugin.save(p);
        }
        if (!p.isSneaking()) { plugin.menu.god(p, g); return; }
        if (g == God.ECLYRIUS) { ascend(p); return; }
        List<String> offerings = d.getStringList("offerings");
        if (plugin.tier(p, g) < 1) Godfall.say(p, "Unlock " + g.label + " before claiming an offering.");
        else if (!offerings.contains(g.key())) {
            offerings.add(g.key());
            d.set("offerings", offerings);
            plugin.save(p);
            Godfall.say(p, "You claimed " + g.label + "'s offering.");
        } else Godfall.say(p, "You already hold this offering.");
    }

    private void ascend(Player p) {
        var d = plugin.data(p);
        if (d.getBoolean("ascended")) { Godfall.say(p, "You are already Ascended."); return; }
        if (d.getStringList("offerings").size() < 5) { Godfall.say(p, "You need all five offerings."); return; }
        if (!p.getInventory().contains(Material.DRAGON_EGG)) { Godfall.say(p, "You must carry the Dragon Egg."); return; }
        if (!plugin.souls.pay(p, plugin.getConfig().getInt("costs.ascension"))) return;
        d.set("ascended", true);
        d.set("offerings", null);
        for (God g : God.values()) if (g != God.ECLYRIUS) d.set("tier." + g.key(), 3);
        plugin.save(p);
        Bukkit.broadcast(net.kyori.adventure.text.Component.text(p.getName() + " has achieved Divine Ascension!"));
    }

    @EventHandler(ignoreCancelled = true) public void breakAltar(BlockBreakEvent e) {
        if (altarAt(e.getBlock()) != null) e.setCancelled(true);
    }
    @EventHandler public void explode(EntityExplodeEvent e) { e.blockList().removeIf(b -> altarAt(b) != null); }
    @EventHandler public void explode(BlockExplodeEvent e) { e.blockList().removeIf(b -> altarAt(b) != null); }
    @EventHandler public void mobGrief(EntityChangeBlockEvent e) { if (altarAt(e.getBlock()) != null) e.setCancelled(true); }
}
