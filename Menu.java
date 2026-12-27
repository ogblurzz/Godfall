package smp.godfall;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import java.util.*;
import java.util.function.Consumer;

final class Menu implements Listener {
    private final Godfall plugin;

    Menu(Godfall plugin) { this.plugin = plugin; }

    private static Component text(String s, NamedTextColor colour) {
        return Component.text(s, colour).decoration(TextDecoration.ITALIC, false);
    }

    private static final class Gui implements InventoryHolder {
        final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
        final Inventory inv;

        /** A framed chest menu: purple corners, black border. */
        Gui(String title, int rows) {
            inv = Bukkit.createInventory(this, rows * 9, text(title, NamedTextColor.DARK_PURPLE).decorate(TextDecoration.BOLD));
            for (int i = 0; i < rows * 9; i++) {
                if (i >= 9 && i < (rows - 1) * 9 && i % 9 != 0 && i % 9 != 8) continue;
                boolean corner = i == 0 || i == 8 || i == (rows - 1) * 9 || i == rows * 9 - 1;
                put(i, corner ? Material.PURPLE_STAINED_GLASS_PANE : Material.BLACK_STAINED_GLASS_PANE, " ", null);
            }
        }
        @Override public Inventory getInventory() { return inv; }

        ItemStack put(int slot, Material icon, String name, Consumer<ClickType> action, String... lines) {
            ItemStack it = new ItemStack(icon);
            ItemMeta m = it.getItemMeta();
            m.displayName(text(name, NamedTextColor.GOLD));
            m.lore(Arrays.stream(lines).map(l -> text(l, NamedTextColor.GRAY)).toList());
            it.setItemMeta(m);
            inv.setItem(slot, it);
            if (action != null) actions.put(slot, action); else actions.remove(slot);
            return inv.getItem(slot);
        }

        void model(int slot, String name) {
            ItemStack it = inv.getItem(slot);
            ItemMeta m = it.getItemMeta();
            m.setItemModel(new NamespacedKey("godfall", name));
            it.setItemMeta(m);
            inv.setItem(slot, it);
        }
    }

    /** Back and close buttons on the bottom row. */
    private void nav(Gui g, Player p) {
        int row = g.inv.getSize() - 9;
        g.put(row + 3, Material.ARROW, "Main menu", c -> main(p));
        g.put(row + 5, Material.BARRIER, "Close", c -> p.closeInventory());
    }

    void main(Player p) {
        Gui g = new Gui("GODFALL", 6);
        var d = plugin.data(p);
        ItemStack head = g.put(4, Material.PLAYER_HEAD, p.getName(), null,
                "Souls: " + d.getInt("souls") + "/" + plugin.getConfig().getInt("souls.cap"),
                d.getBoolean("ascended") ? "Divine Ascension" : "Mortal");
        SkullMeta skull = (SkullMeta) head.getItemMeta();
        skull.setOwningPlayer(p);
        head.setItemMeta(skull);
        g.inv.setItem(4, head);

        int[] slots = {11, 13, 15, 20, 22, 24};
        for (God god : God.values()) {
            int slot = slots[god.ordinal()];
            if (god == God.ECLYRIUS && !plugin.store.global().getBoolean("revealed")) {
                g.put(slot, Material.GRAY_DYE, "???", null, "A god yet to be revealed");
                continue;
            }
            g.put(slot, god.icon, god.label, c -> god(p, god), god.role, "Tier " + plugin.tier(p, god) + "/3",
                    "Passive: " + Gods.passive(god), "Ability: " + Gods.ability(god), "", "Click to view");
            g.model(slot, "relic_" + god.key());
        }
        g.put(29, Material.HEART_OF_THE_SEA, "Souls", c -> souls(p), "Withdraw and forge souls");
        g.model(29, "soul");
        g.put(31, Material.DRAGON_EGG, "Ascension", c -> ascension(p), "Requirements and status");
        g.put(33, Material.WHITE_BANNER, "Team", c -> team(p), "Manage your team");
        g.put(39, Material.CRAFTING_TABLE, "Recipes", c -> recipes(p), "Custom crafting");
        g.put(40, Material.NAME_TAG, "Discoveries", c -> discoveries(p), "Altars and titles");
        g.put(41, Material.WRITABLE_BOOK, "Commands", c -> commands(p), "Every command in one place");
        if (p.hasPermission("godfall.admin")) g.put(49, Material.COMMAND_BLOCK, "Admin panel", c -> admin(p, 0));
        else g.put(49, Material.BARRIER, "Close", c -> p.closeInventory());
        p.openInventory(g.inv);
    }

    void god(Player p, God god) {
        Gui g = new Gui(god.label, 5);
        int tier = plugin.tier(p, god);
        g.put(4, god.icon, god.label, null, god.role, "Tier " + tier + "/3");
        g.model(4, "relic_" + god.key());
        g.put(19, Material.BEACON, "Passive", null, Gods.passive(god), "Active while you carry the relic");
        g.put(21, Material.BLAZE_POWDER, "Ability", null, Gods.ability(god), "Right-click with the relic",
                "Cooldown " + (int) plugin.num(god, "cooldown") + "s");
        g.put(23, Material.MAP, "Altar clue", null, god.clue);
        if (tier < 3) g.put(25, Material.EXPERIENCE_BOTTLE, "Upgrade to tier " + (tier + 1), c -> upgrade(p, god, tier),
                plugin.getConfig().getInt("costs.tier" + (tier + 1)) + " souls");
        else g.put(25, Material.EMERALD, "Maximum tier", null);
        g.put(31, tier > 0 ? Material.LIME_DYE : Material.GRAY_DYE, "Claim relic", c -> { plugin.gods.claim(p, god); p.closeInventory(); },
                tier > 0 ? "Replaces any relic you carry" : "Unlock tier 1 first");
        nav(g, p);
        p.openInventory(g.inv);
    }

    private void upgrade(Player p, God god, int shown) {
        if (plugin.tier(p, god) != shown || shown >= 3) return;
        if (god == God.ECLYRIUS && !plugin.store.global().getBoolean("revealed")) return;
        if (plugin.getConfig().getBoolean("rules.require-altar-discovery") && !plugin.data(p).getStringList("found").contains(god.key())) {
            Godfall.say(p, "Find " + god.label + "'s altar first.");
            return;
        }
        if (!plugin.souls.pay(p, plugin.getConfig().getInt("costs.tier" + (shown + 1)))) return;
        plugin.data(p).set("tier." + god.key(), shown + 1);
        plugin.save(p);
        god(p, god);
    }

    private void souls(Player p) {
        Gui g = new Gui("Souls", 4);
        int balance = plugin.data(p).getInt("souls");
        g.put(4, Material.HEART_OF_THE_SEA, "Balance", null, balance + "/" + plugin.getConfig().getInt("souls.cap"));
        g.model(4, "soul");
        int slot = 11;
        for (int amount : new int[]{1, 5, balance}) {
            String name = slot == 15 ? "Withdraw all" : "Withdraw " + amount;
            g.put(slot, Material.CHEST, name, c -> { plugin.souls.withdraw(p, amount); souls(p); });
            slot += 2;
        }
        g.put(22, Material.SMITHING_TABLE, "Forge a soul", c -> plugin.souls.forge(p),
                "1 netherite ingot, 1 diamond", "1 echo shard, 1 ghast tear", "8 amethyst shards, 4 gold blocks");
        nav(g, p);
        p.openInventory(g.inv);
    }

    private void ascension(Player p) {
        Gui g = new Gui("Ascension", 4);
        var d = plugin.data(p);
        List<String> offerings = d.getStringList("offerings");
        int slot = 11;
        for (God god : God.values()) {
            if (god == God.ECLYRIUS) continue;
            boolean has = offerings.contains(god.key());
            g.put(slot++, has ? Material.LIME_DYE : Material.GRAY_DYE, god.label + " offering", null,
                    has ? "Claimed" : "Sneak-click the altar with tier 1");
        }
        g.put(22, Material.DRAGON_EGG, d.getBoolean("ascended") ? "Ascended" : "How to ascend", null,
                "Hold all five offerings", "Carry the Dragon Egg", "Cost: " + plugin.getConfig().getInt("costs.ascension") + " souls",
                "Sneak-click Eclyrius's altar");
        nav(g, p);
        p.openInventory(g.inv);
    }

    private void team(Player p) {
        Gui g = new Gui("Team", 6);
        var all = plugin.teams.all();
        String mine = plugin.teams.of(p.getUniqueId()), id = p.getUniqueId().toString();
        if (mine == null) {
            g.put(4, Material.OAK_SIGN, "No team", null, "Create one with", "/godfall team create <name>");
            int slot = 19;
            for (String name : all.getKeys(false))
                if (all.getStringList(name + ".invites").contains(id) && slot < 26)
                    g.put(slot++, Material.PAPER, "Join " + name, c -> {
                        if (c.isRightClick()) teamDo(p, "decline", name); else teamDo(p, "accept", name);
                    }, "Left-click accept", "Right-click decline");
        } else {
            boolean leader = id.equals(all.getString(mine + ".leader"));
            boolean ff = all.getBoolean(mine + ".ff");
            g.put(4, Material.WHITE_BANNER, mine, null, leader ? "You are the leader" : "Member");
            int slot = 11;
            for (String member : all.getStringList(mine + ".members")) {
                String name = Bukkit.getOfflinePlayer(UUID.fromString(member)).getName();
                if (name == null) name = "Unknown";
                String shown = name;
                g.put(slot++, Material.PLAYER_HEAD, shown, leader && !member.equals(id) ? c -> {
                    if (c == ClickType.SHIFT_RIGHT) teamDo(p, "kick", shown);
                    else if (c == ClickType.SHIFT_LEFT) teamDo(p, "transfer", shown);
                } : null, leader && !member.equals(id) ? "Shift-right: kick. Shift-left: make leader" : "Team member");
            }
            if (leader) {
                g.put(29, ff ? Material.RED_DYE : Material.LIME_DYE, "Friendly fire: " + (ff ? "on" : "off"), c -> teamDo(p, "ff", ff ? "off" : "on"), "Click to toggle");
                g.put(31, Material.PLAYER_HEAD, "Invite players", c -> invite(p), "Choose an online player");
                g.put(33, Material.PAINTING, "Colour", c -> colours(p), "Name tag and tab colour");
                g.put(40, Material.TNT, "Disband", c -> { if (c.isShiftClick()) teamDo(p, "disband", ""); }, "Shift-click to confirm");
            } else g.put(40, Material.OAK_DOOR, "Leave team", c -> { if (c.isShiftClick()) teamDo(p, "leave", ""); }, "Shift-click to confirm");
        }
        nav(g, p);
        p.openInventory(g.inv);
    }

    private void teamDo(Player p, String sub, String arg) {
        plugin.teams.command(p, new String[]{"team", sub, arg});
        team(p);
    }

    private void invite(Player p) {
        Gui g = new Gui("Invite", 6);
        int slot = 10;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (plugin.teams.of(o.getUniqueId()) != null || !p.canSee(o)) continue;
            while (slot % 9 == 0 || slot % 9 == 8) slot++;
            if (slot > 43) break;
            g.put(slot++, Material.PLAYER_HEAD, o.getName(), c -> teamDo(p, "invite", o.getName()), "Click to invite");
        }
        nav(g, p);
        p.openInventory(g.inv);
    }

    private void colours(Player p) {
        Gui g = new Gui("Team colour", 5);
        int slot = 10;
        for (String colour : NamedTextColor.NAMES.keys()) {
            if (slot % 9 == 8) slot += 2;
            g.put(slot++, Material.PAPER, colour, c -> teamDo(p, "colour", colour));
        }
        nav(g, p);
        p.openInventory(g.inv);
    }

    private void recipes(Player p) {
        Gui g = new Gui("Recipes", 3);
        var c = plugin.getConfig();
        if (c.getBoolean("recipes.cobweb")) g.put(11, Material.COBWEB, "Cobweb", null, "5 string in an X");
        if (c.getBoolean("recipes.golden-apple")) g.put(13, Material.GOLDEN_APPLE, "Golden apple", null, "1 apple with 4 gold ingots in a plus");
        if (c.getBoolean("recipes.soul")) g.put(15, Material.HEART_OF_THE_SEA, "Soul", x -> souls(p), "Forged in the Souls menu");
        nav(g, p);
        p.openInventory(g.inv);
    }

    private void discoveries(Player p) {
        Gui g = new Gui("Discoveries", 4);
        var d = plugin.data(p);
        int[] slots = {10, 11, 12, 14, 15, 16};
        for (God god : God.values()) {
            if (god == God.ECLYRIUS && !plugin.store.global().getBoolean("revealed")) continue;
            boolean found = d.getStringList("found").contains(god.key());
            g.put(slots[god.ordinal()], found ? Material.FILLED_MAP : Material.MAP, god.label + " altar", null,
                    found ? "Discovered" : god.clue, d.getString("title." + god.key(), ""));
        }
        nav(g, p);
        p.openInventory(g.inv);
    }

    void commands(Player p) {
        Gui g = new Gui("Commands", 6);
        List<String[]> list = new ArrayList<>(List.of(
                new String[]{"/godfall", "Open the main menu"}, new String[]{"/godfall help", "This list"},
                new String[]{"/balance", "Show your souls"}, new String[]{"/withdraw <amount>", "Turn souls into items"},
                new String[]{"/ability use <god> [spell]", "Cast while holding the relic"},
                new String[]{"/godfall team", "Team info"}, new String[]{"/godfall team create <name>", "Create a team"},
                new String[]{"/godfall team invite <player>", "Invite"}, new String[]{"/godfall team accept <team>", "Accept an invite"},
                new String[]{"/godfall team decline <team>", "Decline an invite"}, new String[]{"/godfall team kick <player>", "Remove a member"},
                new String[]{"/godfall team transfer <player>", "New leader"}, new String[]{"/godfall team rename <name>", "Rename"},
                new String[]{"/godfall team colour <colour>", "Recolour"}, new String[]{"/godfall team ff on|off", "Friendly fire"},
                new String[]{"/godfall team leave", "Leave"}, new String[]{"/godfall team disband", "Delete the team"}));
        if (p.hasPermission("godfall.admin")) for (String s : new String[]{"", " reload", " defaults confirm", " reveal", " hide",
                " souls <player> <n>", " givesoul <player> <n>", " tier <player> <god> <0-3>",
                " altar set <god>", " altar remove <god>", " altar locate <god>"})
            list.add(new String[]{"/godfall admin" + s, "Staff only"});
        int slot = 10;
        for (String[] command : list) {
            if (slot % 9 == 8) slot += 2;
            g.put(slot++, Material.PAPER, command[0], c -> { p.closeInventory(); Godfall.say(p, command[0] + " - " + command[1]); }, command[1]);
        }
        nav(g, p);
        p.openInventory(g.inv);
    }

    /** Every number and on/off switch in config.yml, editable in game. */
    void admin(Player p, int page) {
        if (!p.hasPermission("godfall.admin")) return;
        Gui g = new Gui("Admin " + (page + 1), 6);
        var cfg = plugin.getConfig();
        List<String> keys = cfg.getKeys(true).stream().filter(k -> cfg.get(k) instanceof Number || cfg.get(k) instanceof Boolean).toList();
        for (int i = 0; i < 28 && page * 28 + i < keys.size(); i++) {
            String key = keys.get(page * 28 + i);
            g.put(10 + i / 7 * 9 + i % 7, Material.PAPER, key, click -> edit(p, key, click, page), "Value: " + cfg.get(key),
                    "Left +1, right -1, shift for 10", "Switches: click to toggle");
        }
        nav(g, p);
        if (page > 0) g.put(45, Material.SPECTRAL_ARROW, "Previous page", c -> admin(p, page - 1));
        if ((page + 1) * 28 < keys.size()) g.put(53, Material.SPECTRAL_ARROW, "Next page", c -> admin(p, page + 1));
        p.openInventory(g.inv);
    }

    private void edit(Player p, String key, ClickType click, int page) {
        if (!p.hasPermission("godfall.admin")) { p.closeInventory(); return; }
        var cfg = plugin.getConfig();
        Object old = cfg.get(key);
        if (old instanceof Boolean b) cfg.set(key, !b);
        else if (old instanceof Number n) {
            double step = (click.isShiftClick() ? 10 : 1) * (click.isRightClick() ? -1 : 1);
            if (key.endsWith("multiplier")) step /= 10;
            double value = Math.max(0, Math.round((n.doubleValue() + step) * 100) / 100.0);
            cfg.set(key, value == Math.rint(value) && !key.endsWith("multiplier") ? (Object) (int) value : (Object) value);
        }
        plugin.saveConfig();
        plugin.souls.registerRecipes();
        plugin.audit(p, key + " " + old + " -> " + cfg.get(key));
        admin(p, page);
    }

    @EventHandler public void click(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Gui g)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != g.inv) return;
        var action = g.actions.get(e.getSlot());
        ClickType type = e.getClick();
        // Changing inventories inside a click event is unsafe, so act on the next tick.
        if (action != null) Bukkit.getScheduler().runTask(plugin, () -> {
            if (e.getWhoClicked().getOpenInventory().getTopInventory().getHolder() == g) action.accept(type);
        });
    }

    @EventHandler public void drag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Gui) e.setCancelled(true);
    }
}
