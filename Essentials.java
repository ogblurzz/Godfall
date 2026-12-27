package smp.godfall;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.SkullMeta;
import java.util.*;

/** Quality of life commands and server toggles. */
final class Essentials implements Listener {
    private final Godfall plugin;
    /** Target player to the player asking to teleport, with the time asked. */
    private final Map<UUID, UUID> requests = new HashMap<>();
    private final Map<UUID, Long> asked = new HashMap<>();

    Essentials(Godfall plugin) { this.plugin = plugin; }

    private boolean on(String key) { return plugin.getConfig().getBoolean("essentials." + key); }
    private int number(String key) { return plugin.getConfig().getInt("essentials." + key); }

    static final class Trash implements InventoryHolder {
        final Inventory inv = Bukkit.createInventory(this, 27, Component.text("Trash (closing destroys items)"));
        @Override public Inventory getInventory() { return inv; }
    }

    boolean command(Player p, String command, String[] a) {
        String feature = switch (command) {
            case "sethome", "home", "delhome" -> "homes";
            case "tpaccept" -> "tpa";
            case "spawn", "tpa", "back", "craft", "enderchest", "trash" -> command;
            default -> null;
        };
        if (command.equals("smp")) { plugin.menu.smp(p); return true; }
        if (feature == null) return false;
        if (!on(feature)) { Godfall.say(p, "That feature is turned off."); return true; }
        if ((feature.equals("craft") || feature.equals("enderchest")) && inCombat(p)) { Godfall.say(p, "Not during combat."); return true; }
        var d = plugin.data(p);
        String name = a.length > 0 && a[0].matches("[A-Za-z0-9_]{1,16}") ? a[0].toLowerCase() : "home";
        switch (command) {
            case "sethome" -> {
                var homes = d.getConfigurationSection("home");
                if (d.getLocation("home." + name) == null && homes != null && homes.getKeys(false).size() >= number("max-homes")) {
                    Godfall.say(p, "You can have " + number("max-homes") + " homes. /delhome <name> first.");
                    return true;
                }
                d.set("home." + name, p.getLocation());
                plugin.save(p);
                Godfall.say(p, "Home '" + name + "' saved.");
            }
            case "home" -> {
                Location home = d.getLocation("home." + name);
                if (home == null) Godfall.say(p, "No home called '" + name + "'. Use /sethome.");
                else teleport(p, home);
            }
            case "delhome" -> { d.set("home." + name, null); plugin.save(p); Godfall.say(p, "Home removed."); }
            case "spawn" -> teleport(p, Bukkit.getWorlds().get(0).getSpawnLocation().add(0.5, 0, 0.5));
            case "back" -> {
                Location back = d.getLocation("back");
                if (back == null) Godfall.say(p, "Nowhere to go back to.");
                else teleport(p, back);
            }
            case "tpa" -> {
                Player to = a.length > 0 ? Bukkit.getPlayerExact(a[0]) : null;
                if (to == null || to.equals(p)) { Godfall.say(p, "/tpa <online player>"); return true; }
                requests.put(to.getUniqueId(), p.getUniqueId());
                asked.put(to.getUniqueId(), System.currentTimeMillis());
                Godfall.say(to, p.getName() + " wants to teleport to you. /tpaccept within 60s.");
                Godfall.say(p, "Request sent.");
            }
            case "tpaccept" -> {
                UUID from = requests.remove(p.getUniqueId());
                Player who = from == null ? null : Bukkit.getPlayer(from);
                if (who == null || System.currentTimeMillis() - asked.get(p.getUniqueId()) > 60_000) Godfall.say(p, "No active request.");
                else teleport(who, p.getLocation());
            }
            case "craft" -> p.openWorkbench(null, true);
            case "enderchest" -> p.openInventory(p.getEnderChest());
            case "trash" -> p.openInventory(new Trash().inv);
            default -> { }
        }
        return true;
    }

    boolean inCombat(Player p) {
        return System.currentTimeMillis() - plugin.data(p).getLong("combat") < number("combat-seconds") * 1000L;
    }

    private void teleport(Player p, Location to) {
        if (inCombat(p)) { Godfall.say(p, "You cannot teleport during combat."); return; }
        Location from = p.getLocation();
        int wait = Math.max(0, number("warmup-seconds"));
        if (wait > 0) Godfall.say(p, "Teleporting in " + wait + "s. Stand still.");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || p.isDead()) return;
            if (!p.getWorld().equals(from.getWorld()) || p.getLocation().distanceSquared(from) > 1 || inCombat(p)) {
                Godfall.say(p, "Teleport cancelled.");
                return;
            }
            plugin.data(p).set("back", p.getLocation());
            plugin.save(p);
            p.teleportAsync(to);
        }, wait * 20L);
    }

    void tick() {
        if (!on("coordinates-hud")) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!plugin.data(p).getBoolean("hud")) continue;
            Location l = p.getLocation();
            p.sendActionBar(Component.text(l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ() + "  " + p.getFacing().name()));
        }
    }

    @EventHandler public void death(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Location l = p.getLocation();
        plugin.data(p).set("back", l);
        plugin.save(p);
        if (on("death-coordinates")) Godfall.say(p, "You died at " + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ() + " in " + l.getWorld().getName());
        if (on("player-heads") && p.getKiller() != null && !p.getKiller().equals(p)) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(p);
            head.setItemMeta(meta);
            e.getDrops().add(head);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void pvp(EntityDamageByEntityEvent e) {
        if (on("pvp") || !(e.getEntity() instanceof Player victim)) return;
        Entity source = e.getDamager();
        if (source instanceof Projectile pr && pr.getShooter() instanceof Player shooter) source = shooter;
        if (source instanceof Player && !source.equals(victim)) e.setCancelled(true);
    }

    @EventHandler public void sleep(PlayerBedEnterEvent e) {
        if (!on("one-player-sleep")) return;
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isSleeping()) return;
            p.getWorld().setTime(0);
            p.getWorld().setStorm(false);
        }, 100L);
    }

    @EventHandler public void creeper(EntityExplodeEvent e) {
        if (!on("creeper-block-damage") && e.getEntity() instanceof Creeper) e.blockList().clear();
    }

    @EventHandler public void enderman(EntityChangeBlockEvent e) {
        if (!on("enderman-griefing") && e.getEntity() instanceof Enderman) e.setCancelled(true);
    }

    @EventHandler public void phantom(CreatureSpawnEvent e) {
        if (!on("phantoms") && e.getEntityType() == EntityType.PHANTOM
                && e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NATURAL) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true) public void replant(BlockDropItemEvent e) {
        if (!on("auto-replant") || !(e.getBlockState().getBlockData() instanceof Ageable crop) || crop.getAge() < crop.getMaximumAge()) return;
        Material type = e.getBlockState().getType();
        Material seed = switch (type) {
            case WHEAT -> Material.WHEAT_SEEDS;
            case CARROTS -> Material.CARROT;
            case POTATOES -> Material.POTATO;
            case BEETROOTS -> Material.BEETROOT_SEEDS;
            case NETHER_WART -> Material.NETHER_WART;
            default -> null;
        };
        if (seed == null) return;
        // One seed from the harvest pays for the new plant.
        for (var it = e.getItems().iterator(); it.hasNext(); ) {
            Item drop = it.next();
            ItemStack stack = drop.getItemStack();
            if (stack.getType() != seed) continue;
            if (stack.getAmount() == 1) it.remove();
            else { stack.setAmount(stack.getAmount() - 1); drop.setItemStack(stack); }
            Block block = e.getBlock();
            Bukkit.getScheduler().runTask(plugin, () -> { if (block.getType().isAir()) block.setType(type); });
            return;
        }
    }

    @EventHandler public void portal(PlayerPortalEvent e) {
        World to = e.getTo().getWorld();
        if (to == null) return;
        if ((to.getEnvironment() == World.Environment.NETHER && !on("nether"))
                || (to.getEnvironment() == World.Environment.THE_END && !on("end"))) {
            e.setCancelled(true);
            Godfall.say(e.getPlayer(), "That dimension is closed.");
        }
    }

    @EventHandler public void welcome(PlayerJoinEvent e) {
        if (on("welcome-message")) Godfall.say(e.getPlayer(), "Welcome to Godfall. /godfall for the gods, /smp for essentials.");
    }
}
