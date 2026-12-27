package smp.godfall;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Crafter;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import java.util.*;

final class Souls implements Listener {
    private final Godfall plugin;
    private final NamespacedKey soulKey;

    Souls(Godfall plugin) { this.plugin = plugin; soulKey = new NamespacedKey(plugin, "soul"); }

    ItemStack item(int amount) {
        ItemStack it = new ItemStack(Material.HEART_OF_THE_SEA, amount);
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text("Soul", NamedTextColor.AQUA));
        m.lore(List.of(Component.text("Right-click to absorb", NamedTextColor.GRAY)));
        m.getPersistentDataContainer().set(soulKey, PersistentDataType.BYTE, (byte) 1);
        m.setItemModel(new NamespacedKey("godfall", "soul"));
        it.setItemMeta(m);
        return it;
    }

    boolean isSoul(ItemStack it) {
        return it != null && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(soulKey);
    }

    /** Gives physical souls, dropping at the player's feet whatever does not fit. */
    void give(Player p, int n) {
        while (n > 0) {
            int stack = Math.min(n, 64);
            p.getInventory().addItem(item(stack)).values().forEach(rest -> p.getWorld().dropItemNaturally(p.getLocation(), rest));
            n -= stack;
        }
    }

    void reward(Player p, int n) {
        var d = plugin.data(p);
        int room = Math.max(0, plugin.getConfig().getInt("souls.cap") - d.getInt("souls"));
        int credit = Math.min(room, n);
        d.set("souls", d.getInt("souls") + credit);
        plugin.save(p);
        if (n > credit) p.getWorld().dropItem(p.getLocation(), item(n - credit)).setOwner(p.getUniqueId());
    }

    /** Costs come from the balance first, then from soul items, so costs above the cap can be paid. */
    boolean pay(Player p, int cost) {
        var d = plugin.data(p);
        int balance = d.getInt("souls");
        int held = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (isSoul(it)) held += it.getAmount();
        if (balance + held < cost) {
            Godfall.say(p, "You need " + cost + " souls (balance plus soul items). You have " + (balance + held) + ".");
            return false;
        }
        int fromBalance = Math.min(balance, cost);
        int left = cost - fromBalance;
        ItemStack[] inv = p.getInventory().getStorageContents();
        for (int i = 0; i < inv.length && left > 0; i++) {
            if (!isSoul(inv[i])) continue;
            int take = Math.min(left, inv[i].getAmount());
            inv[i].setAmount(inv[i].getAmount() - take);
            left -= take;
        }
        p.getInventory().setStorageContents(inv);
        d.set("souls", balance - fromBalance);
        plugin.save(p);
        return true;
    }

    void withdraw(Player p, int n) {
        var d = plugin.data(p);
        if (n <= 0 || n > d.getInt("souls")) { Godfall.say(p, "/withdraw <1-" + d.getInt("souls") + ">"); return; }
        var rest = p.getInventory().addItem(item(n));
        int failed = rest.values().stream().mapToInt(ItemStack::getAmount).sum();
        d.set("souls", d.getInt("souls") - (n - failed));
        plugin.save(p);
        Godfall.say(p, "Withdrew " + (n - failed) + " souls." + (failed > 0 ? " Inventory full for the rest." : ""));
    }

    @EventHandler public void absorb(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !isSoul(e.getItem())) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        var d = plugin.data(p);
        if (d.getInt("souls") >= plugin.getConfig().getInt("souls.cap")) { Godfall.say(p, "Your balance is full."); return; }
        e.getItem().setAmount(e.getItem().getAmount() - 1);
        d.set("souls", d.getInt("souls") + 1);
        plugin.save(p);
    }

    @EventHandler public void noSoulIngredients(PrepareItemCraftEvent e) {
        for (ItemStack it : e.getInventory().getMatrix()) if (isSoul(it)) e.getInventory().setResult(null);
    }

    @EventHandler public void noSoulAutoCraft(CrafterCraftEvent e) {
        if (e.getBlock().getState() instanceof Crafter c)
            for (ItemStack it : c.getInventory().getContents()) if (isSoul(it)) e.setCancelled(true);
    }

    void registerRecipes() {
        NamespacedKey web = new NamespacedKey(plugin, "cobweb"), apple = new NamespacedKey(plugin, "golden_apple");
        Bukkit.removeRecipe(web);
        Bukkit.removeRecipe(apple);
        if (plugin.getConfig().getBoolean("recipes.cobweb")) {
            ShapedRecipe r = new ShapedRecipe(web, new ItemStack(Material.COBWEB));
            r.shape("S S", " S ", "S S");
            r.setIngredient('S', Material.STRING);
            Bukkit.addRecipe(r);
        }
        if (plugin.getConfig().getBoolean("recipes.golden-apple")) {
            ShapedRecipe r = new ShapedRecipe(apple, new ItemStack(Material.GOLDEN_APPLE));
            r.shape(" G ", "GAG", " G ");
            r.setIngredient('G', Material.GOLD_INGOT);
            r.setIngredient('A', Material.APPLE);
            Bukkit.addRecipe(r);
        }
    }

    /** The soul recipe needs 16 items, more than a crafting grid can take, so it is forged from the menu. */
    void forge(Player p) {
        if (!plugin.getConfig().getBoolean("recipes.soul")) { Godfall.say(p, "Soul forging is disabled."); return; }
        Map<Material, Integer> need = Map.of(Material.NETHERITE_INGOT, 1, Material.DIAMOND, 1, Material.ECHO_SHARD, 1,
                Material.GHAST_TEAR, 1, Material.AMETHYST_SHARD, 8, Material.GOLD_BLOCK, 4);
        for (var n : need.entrySet())
            if (!p.getInventory().containsAtLeast(new ItemStack(n.getKey()), n.getValue())) {
                Godfall.say(p, "Missing: " + n.getValue() + " " + n.getKey().name().toLowerCase().replace('_', ' '));
                return;
            }
        need.forEach((material, amount) -> p.getInventory().removeItem(new ItemStack(material, amount)));
        give(p, 1);
    }
}
