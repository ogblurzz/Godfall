package smp.godfall;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

public final class Godfall extends JavaPlugin {
    Store store;
    Souls souls;
    Gods gods;
    Teams teams;
    Menu menu;
    Combat combat;
    Fx fx;
    Essentials essentials;

    @Override public void onEnable() {
        saveDefaultConfig();
        // Adds settings introduced by updates without overwriting yours.
        getConfig().options().copyDefaults(true);
        saveConfig();
        try {
            store = new Store(new File(getDataFolder(), "godfall.db").getPath());
        } catch (Exception e) {
            getLogger().severe("Database failed, disabling: " + e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        souls = new Souls(this);
        teams = new Teams(this);
        gods = new Gods(this);
        menu = new Menu(this);
        combat = new Combat(this);
        fx = new Fx(this);
        essentials = new Essentials(this);
        for (Object l : List.of(souls, gods, menu, combat, essentials))
            getServer().getPluginManager().registerEvents((org.bukkit.event.Listener) l, this);
        souls.registerRecipes();
        teams.refresh();
        getServer().getScheduler().runTaskTimer(this, gods::tick, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, essentials::tick, 20L, 10L);
    }

    @Override public void onDisable() { if (store != null) store.close(); }

    YamlConfiguration data(Player p) { return store.get(p.getUniqueId()); }
    void save(Player p) { store.save(p.getUniqueId()); }
    int tier(Player p, God g) { return data(p).getInt("tier." + g.key()); }
    double num(God g, String k) { return getConfig().getDouble("gods." + g.key() + "." + k); }

    static void say(CommandSender s, String text) { s.sendMessage(Component.text(text, NamedTextColor.GOLD)); }

    void audit(CommandSender who, String what) {
        try {
            Files.writeString(getDataFolder().toPath().resolve("audit.log"), Instant.now() + " " + who.getName() + " " + what + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) { getLogger().warning("Audit write failed: " + e.getMessage()); }
    }

    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (c.getName().equals("godfall") && a.length > 0 && a[0].equalsIgnoreCase("admin")) return admin(s, a);
        if (!(s instanceof Player p)) { say(s, "Players only."); return true; }
        if (essentials.command(p, c.getName(), a)) return true;
        switch (c.getName()) {
            case "balance" -> say(p, "Souls: " + data(p).getInt("souls") + "/" + getConfig().getInt("souls.cap"));
            case "withdraw" -> souls.withdraw(p, a.length == 1 ? parse(a[0]) : -1);
            case "ability" -> {
                God g = a.length >= 2 && a[0].equalsIgnoreCase("use") ? God.of(a[1]) : null;
                if (g == null) say(p, "/ability use <god> [starfall|riftwalk|collapse]");
                else gods.use(p, g, a.length > 2 ? a[2].toLowerCase() : null);
            }
            default -> {
                if (a.length > 0 && a[0].equalsIgnoreCase("team")) teams.command(p, a);
                else if (a.length > 0 && a[0].equalsIgnoreCase("help")) menu.commands(p);
                else menu.main(p);
            }
        }
        return true;
    }

    /** Draws the altar texture over its lodestone, leaving ordinary lodestones unchanged. */
    private void skin(Location block, God god, boolean add) {
        String tag = "gf_altar_" + god.key();
        for (Entity e : block.getChunk().getEntities()) if (e.getScoreboardTags().contains(tag)) e.remove();
        if (!add) return;
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.setItemModel(new NamespacedKey("godfall", "altar_" + god.key()));
        stack.setItemMeta(meta);
        block.getWorld().spawn(block.clone().add(0.5, 0.5, 0.5), ItemDisplay.class, d -> {
            d.setItemStack(stack);
            d.addScoreboardTag(tag);
            d.setBrightness(new Display.Brightness(15, 15));
            var t = d.getTransformation();
            t.getScale().set(1.002f);
            d.setTransformation(t);
        });
    }

    static int parse(String s) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return -1; }
    }

    private boolean admin(CommandSender s, String[] a) {
        if (!s.hasPermission("godfall.admin")) { say(s, "No permission."); return true; }
        String sub = a.length > 1 ? a[1].toLowerCase() : "";
        Player self = s instanceof Player p ? p : null;
        Player target = a.length > 2 ? Bukkit.getPlayerExact(a[2]) : null;
        God g = a.length > 3 ? God.of(a[3]) : null;
        if (sub.isEmpty() && self != null) { menu.admin(self); return true; }
        if (sub.equals("reload")) { reloadConfig(); souls.registerRecipes(); }
        else if (sub.equals("defaults") && a.length > 2 && a[2].equals("confirm")) {
            new File(getDataFolder(), "config.yml").delete(); saveDefaultConfig(); reloadConfig(); souls.registerRecipes();
        } else if (sub.equals("souls") && target != null && a.length > 3 && parse(a[3]) >= 0) {
            data(target).set("souls", Math.min(parse(a[3]), getConfig().getInt("souls.cap"))); save(target);
        } else if (sub.equals("givesoul") && target != null && a.length > 3 && parse(a[3]) > 0) {
            souls.give(target, Math.min(parse(a[3]), 640));
        } else if (sub.equals("tier") && target != null && g != null && a.length > 4 && parse(a[4]) >= 0 && parse(a[4]) <= 3) {
            data(target).set("tier." + g.key(), parse(a[4])); save(target);
        } else if (sub.equals("reveal") || sub.equals("hide")) {
            store.global().set("revealed", sub.equals("reveal")); store.save("global");
        } else if (sub.equals("altar") && a.length > 3 && God.of(a[3]) != null) {
            God altar = God.of(a[3]);
            if (a[2].equalsIgnoreCase("set") && self != null) {
                if (altar == God.ECLYRIUS && self.getWorld().getEnvironment() != World.Environment.THE_END) {
                    say(s, "Eclyrius's altar must be in the End."); return true;
                }
                // One altar per god per world: replace the old block if there was one.
                String path = "altar." + self.getWorld().getName() + "." + altar.key();
                Location old = store.global().getLocation(path);
                if (old != null) { old.getBlock().setType(Material.AIR); skin(old, altar, false); }
                Location at = self.getLocation().getBlock().getLocation();
                at.getBlock().setType(Material.LODESTONE);
                skin(at, altar, true);
                store.global().set(path, at);
            } else if (a[2].equalsIgnoreCase("remove") && self != null) {
                String path = "altar." + self.getWorld().getName() + "." + altar.key();
                Location old = store.global().getLocation(path);
                if (old != null) { old.getBlock().setType(Material.AIR); skin(old, altar, false); }
                store.global().set(path, null);
            } else if (a[2].equalsIgnoreCase("locate")) {
                for (World w : Bukkit.getWorlds()) {
                    Location l = store.global().getLocation("altar." + w.getName() + "." + altar.key());
                    if (l != null) say(s, w.getName() + " " + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ());
                }
                return true;
            } else { say(s, "altar set|remove|locate <god>"); return true; }
            store.save("global");
        } else {
            say(s, "admin [reload | defaults confirm | reveal | hide | souls <player> <n> | givesoul <player> <n> | tier <player> <god> <0-3> | altar set|remove|locate <god>]");
            return true;
        }
        audit(s, String.join(" ", a));
        say(s, "Done.");
        return true;
    }
}
