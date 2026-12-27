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
        Gui(String title, int rows) { this(title, rows, Material.PURPLE_STAINED_GLASS_PANE); }

        Gui(String title, int rows, Material accent) {
            inv = Bukkit.createInventory(this, rows * 9, text(title, NamedTextColor.DARK_PURPLE).decorate(TextDecoration.BOLD));
            for (int i = 0; i < rows * 9; i++) {
                if (i >= 9 && i < (rows - 1) * 9 && i % 9 != 0 && i % 9 != 8) continue;
                boolean corner = i == 0 || i == 8 || i == (rows - 1) * 9 || i == rows * 9 - 1;
                boolean edge = i < 9 || i >= (rows - 1) * 9;
                put(i, corner || (accent != Material.PURPLE_STAINED_GLASS_PANE && edge) ? accent : Material.BLACK_STAINED_GLASS_PANE, " ", null);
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
                    "Ability: " + Gods.ability(god), "", "Click to view");
            g.model(slot, "relic_" + god.key());
        }
        g.put(29, Material.HEART_OF_THE_SEA, "Souls", c -> souls(p), "Withdraw and forge souls");
        g.model(29, "soul");
        g.put(31, Material.DRAGON_EGG, "Ascension", c -> ascension(p), "Requirements and status");
        g.put(33, Material.WHITE_BANNER, "Team", c -> team(p), "Manage your team");
        g.put(39, Material.CRAFTING_TABLE, "Recipes", c -> recipes(p), "Custom crafting");
        g.put(40, Material.NAME_TAG, "Discoveries", c -> discoveries(p), "Altars and titles");
        g.put(42, Material.COMPASS, "SMP essentials", c -> smp(p), "Homes, teleports and more");
        g.put(41, Material.WRITABLE_BOOK, "Commands", c -> commands(p), "Every command in one place");
        if (p.hasPermission("godfall.admin")) g.put(49, Material.COMMAND_BLOCK, "Admin panel", c -> admin(p));
        else g.put(49, Material.BARRIER, "Close", c -> p.closeInventory());
        p.openInventory(g.inv);
    }

    /** Each god has a page framed in its own colour. */
    void god(Player p, God god) {
        Gui g = new Gui(god.label, 6, god.pane);
        int tier = plugin.tier(p, god);
        g.put(4, god.icon, god.label, null, god.role, "Tier " + tier + "/3");
        g.model(4, "relic_" + god.key());
        for (int i = 1; i <= 3; i++)
            g.put(9 + i * 2, tier >= i ? god.pane : Material.GRAY_STAINED_GLASS_PANE, "Tier " + i + (tier >= i ? " unlocked" : " locked"), null,
                    "Passive: " + plugin.gods.passive(god, i), "Cost: " + plugin.getConfig().getInt("costs.tier" + i) + " souls");
        g.put(29, Material.BLAZE_POWDER, Gods.ability(god), null, "Right-click the relic",
                "Cooldown " + (int) plugin.num(god, "cooldown") + "s");
        g.put(31, Material.MAP, "Altar clue", null, god.clue);
        if (tier < 3) g.put(33, Material.EXPERIENCE_BOTTLE, "Upgrade to tier " + (tier + 1), c -> upgrade(p, god, tier),
                plugin.getConfig().getInt("costs.tier" + (tier + 1)) + " souls");
        else g.put(33, Material.EMERALD, "Maximum tier", null);
        g.put(40, tier > 0 ? Material.LIME_DYE : Material.GRAY_DYE, "Claim relic", c -> { plugin.gods.claim(p, god); p.closeInventory(); },
                tier > 0 ? "Replaces any relic you carry" : "Unlock tier 1 first");
        g.model(40, "relic_" + god.key());
        if (p.hasPermission("godfall.admin")) g.put(43, Material.COMPARATOR, "Tune " + god.label, c -> tune(p, god), "Admin only");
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
        if (c.getBoolean("recipes.cobweb")) g.put(11, Material.COBWEB, "Cobweb", x -> recipe(p, "cobweb"), "Click to see the layout");
        if (c.getBoolean("recipes.golden-apple")) g.put(13, Material.GOLDEN_APPLE, "Golden apple", x -> recipe(p, "golden-apple"), "Click to see the layout");
        if (c.getBoolean("recipes.soul")) {
            g.put(15, Material.HEART_OF_THE_SEA, "Soul", x -> recipe(p, "soul"), "Click to see the ingredients");
            g.model(15, "soul");
        }
        nav(g, p);
        p.openInventory(g.inv);
    }

    private void recipe(Player p, String id) {
        Gui g = new Gui("Recipe", 6);
        Material o = null, s = Material.STRING, au = Material.GOLD_INGOT;
        Material[] grid = switch (id) {
            case "cobweb" -> new Material[]{s, o, s, o, s, o, s, o, s};
            case "golden-apple" -> new Material[]{o, au, o, au, Material.APPLE, au, o, au, o};
            default -> new Material[]{Material.NETHERITE_INGOT, Material.DIAMOND, Material.ECHO_SHARD,
                    Material.GHAST_TEAR, Material.AMETHYST_SHARD, Material.GOLD_BLOCK, o, o, o};
        };
        int[] slots = {10, 11, 12, 19, 20, 21, 28, 29, 30};
        for (int i = 0; i < 9; i++) {
            if (grid[i] == null) { g.inv.setItem(slots[i], null); continue; }
            int amount = grid[i] == Material.AMETHYST_SHARD ? 8 : grid[i] == Material.GOLD_BLOCK ? 4 : 1;
            ItemStack it = new ItemStack(grid[i], amount);
            g.inv.setItem(slots[i], it);
        }
        boolean soul = id.equals("soul");
        g.put(22, Material.SPECTRAL_ARROW, soul ? "Soul forge" : "Crafting table", null,
                soul ? "Order does not matter. Numbers show how many." : "Place exactly as shown");
        g.put(24, soul ? Material.HEART_OF_THE_SEA : id.equals("cobweb") ? Material.COBWEB : Material.GOLDEN_APPLE, "Result", null);
        if (soul) {
            g.model(24, "soul");
            g.put(40, Material.SMITHING_TABLE, "Forge a soul", c -> plugin.souls.forge(p), "Uses items from your inventory");
        }
        nav(g, p);
        g.put(45, Material.BOOK, "All recipes", c -> recipes(p));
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

    void commands(Player p) { commands(p, 0); }

    private void commands(Player p, int page) {
        Gui g = new Gui("Commands", 6);
        List<String[]> list = new ArrayList<>(List.of(
                new String[]{"/godfall", "Open the main menu"}, new String[]{"/godfall help", "This list"},
                new String[]{"/smp", "Essentials menu"}, new String[]{"/sethome [name]", "Save a home"},
                new String[]{"/home [name]", "Go home"}, new String[]{"/delhome [name]", "Delete a home"},
                new String[]{"/spawn", "Go to spawn"}, new String[]{"/back", "Last spot"}, new String[]{"/tpa <player>", "Ask to teleport"},
                new String[]{"/tpaccept", "Accept teleport"}, new String[]{"/craft", "Crafting table"}, new String[]{"/ec", "Ender chest"},
                new String[]{"/trash", "Bin items"}, new String[]{"/balance", "Show your souls"}, new String[]{"/withdraw <amount>", "Turn souls into items"},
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
        int skip = page * 28;
        for (String[] command : list.subList(skip, Math.min(list.size(), skip + 28))) {
            if (slot % 9 == 8) slot += 2;
            g.put(slot++, Material.PAPER, command[0], c -> { p.closeInventory(); Godfall.say(p, command[0] + " - " + command[1]); }, command[1]);
        }
        nav(g, p);
        if (page > 0) g.put(45, Material.SPECTRAL_ARROW, "Previous page", c -> commands(p, page - 1));
        if (skip + 28 < list.size()) g.put(53, Material.SPECTRAL_ARROW, "Next page", c -> commands(p, page + 1));
        p.openInventory(g.inv);
    }

    void admin(Player p) {
        if (!p.hasPermission("godfall.admin")) return;
        Gui g = new Gui("Admin", 5);
        int[] slots = {11, 13, 15, 20, 22, 24};
        for (God god : God.values()) {
            g.put(slots[god.ordinal()], god.icon, "Tune " + god.label, c -> tune(p, god), "Passives, ability and toggles");
            g.model(slots[god.ordinal()], "relic_" + god.key());
        }
        g.put(29, Material.GOLD_INGOT, "Souls and costs", c -> settings(p, "Souls and costs", List.of("souls.", "costs."), 0));
        g.put(30, Material.IRON_SWORD, "Rules", c -> settings(p, "Rules", List.of("rules."), 0));
        g.put(31, Material.FIREWORK_STAR, "Particles", c -> settings(p, "Particles", List.of("effects."), 0));
        g.put(32, Material.CRAFTING_TABLE, "Recipe switches", c -> settings(p, "Recipes", List.of("recipes."), 0));
        g.put(33, Material.COMPASS, "SMP essentials", c -> settings(p, "Essentials", List.of("essentials."), 0));
        nav(g, p);
        p.openInventory(g.inv);
    }

    private void tune(Player p, God god) {
        if (!p.hasPermission("godfall.admin")) return;
        Gui g = new Gui("Tune " + god.label, 6, god.pane);
        Material[] icons = {Material.SUGAR, Material.GOLDEN_PICKAXE, Material.BLAZE_POWDER, Material.IRON_CHESTPLATE,
                Material.MAGMA_CREAM, Material.COBWEB, Material.GHAST_TEAR};
        for (int e = 0; e < Gods.PASSIVES.size(); e++) {
            String name = Gods.PASSIVES.get(e);
            for (int tier = 1; tier <= 3; tier++) {
                String key = "gods." + god.key() + "." + name + "-tier" + tier;
                int level = plugin.getConfig().getInt(key);
                ItemStack it = g.put(tier * 9 + 1 + e, level > 0 ? icons[e] : Material.GRAY_DYE, "Tier " + tier + " " + name.replace('-', ' '), c -> {
                    int next = Math.max(0, Math.min(4, plugin.getConfig().getInt(key) + (c.isRightClick() ? -1 : 1)));
                    change(p, key, next);
                    tune(p, god);
                }, level > 0 ? "Level " + level : "Off", "Left-click up, right-click down");
                it.setAmount(Math.max(1, level));
                g.inv.setItem(tier * 9 + 1 + e, it);
            }
        }
        g.put(40, Material.BLAZE_ROD, "Ability settings", c -> settings(p, god.label, List.of("gods." + god.key() + "."), 0),
                "Cooldown, damage, hearts, on/off");
        nav(g, p);
        g.put(45, Material.BOOK, "Admin menu", c -> admin(p));
        p.openInventory(g.inv);
    }

    /** Edits every number and switch under the given config sections. */
    private void settings(Player p, String title, List<String> prefixes, int page) {
        if (!p.hasPermission("godfall.admin")) return;
        Gui g = new Gui(title + " " + (page + 1), 6);
        var cfg = plugin.getConfig();
        List<String> keys = cfg.getKeys(true).stream()
                .filter(k -> prefixes.stream().anyMatch(k::startsWith))
                .filter(k -> cfg.get(k) instanceof Number || cfg.get(k) instanceof Boolean)
                // Passive levels have their own grid.
                .filter(k -> Gods.PASSIVES.stream().noneMatch(n -> k.contains("." + n + "-tier")))
                .toList();
        for (int i = 0; i < 28 && page * 28 + i < keys.size(); i++) {
            String key = keys.get(page * 28 + i);
            String label = key.substring(key.lastIndexOf('.') + 1).replace('-', ' ');
            Object value = cfg.get(key);
            Material icon = value instanceof Boolean b ? (b ? Material.LIME_DYE : Material.GRAY_DYE) : Material.PAPER;
            g.put(10 + i / 7 * 9 + i % 7, icon, label, click -> {
                Object old = cfg.get(key);
                if (old instanceof Boolean b) change(p, key, !b);
                else if (old instanceof Number n) {
                    boolean fine = key.endsWith("multiplier") || key.endsWith("pull");
                    double step = (click.isShiftClick() ? 10 : 1) * (click.isRightClick() ? -1 : 1) * (fine ? 0.1 : 1);
                    double next = Math.max(0, Math.round((n.doubleValue() + step) * 100) / 100.0);
                    change(p, key, !fine && next == Math.rint(next) ? (Object) (int) next : (Object) next);
                }
                settings(p, title, prefixes, page);
            }, "Value: " + value, value instanceof Boolean ? "Click to toggle" : "Left up, right down, shift for bigger");
        }
        nav(g, p);
        g.put(46, Material.BOOK, "Admin menu", c -> admin(p));
        if (page > 0) g.put(45, Material.SPECTRAL_ARROW, "Previous page", c -> settings(p, title, prefixes, page - 1));
        if ((page + 1) * 28 < keys.size()) g.put(53, Material.SPECTRAL_ARROW, "Next page", c -> settings(p, title, prefixes, page + 1));
        p.openInventory(g.inv);
    }

    private void change(Player p, String key, Object value) {
        if (!p.hasPermission("godfall.admin")) return;
        Object old = plugin.getConfig().get(key);
        plugin.getConfig().set(key, value);
        plugin.saveConfig();
        plugin.souls.registerRecipes();
        plugin.audit(p, key + " " + old + " -> " + value);
    }

    void smp(Player p) {
        Gui g = new Gui("SMP Essentials", 6);
        var c = plugin.getConfig();
        var d = plugin.data(p);
        if (c.getBoolean("essentials.spawn")) g.put(10, Material.GRASS_BLOCK, "Spawn", x -> run(p, "spawn"));
        if (c.getBoolean("essentials.back")) g.put(11, Material.RECOVERY_COMPASS, "Back", x -> run(p, "back"), "Your last spot or death");
        if (c.getBoolean("essentials.craft")) g.put(12, Material.CRAFTING_TABLE, "Crafting table", x -> run(p, "craft"));
        if (c.getBoolean("essentials.enderchest")) g.put(13, Material.ENDER_CHEST, "Ender chest", x -> run(p, "enderchest"));
        if (c.getBoolean("essentials.trash")) g.put(14, Material.CAULDRON, "Trash", x -> run(p, "trash"));
        if (c.getBoolean("essentials.homes")) {
            var homes = d.getConfigurationSection("home");
            int slot = 19;
            if (homes != null) for (String name : homes.getKeys(false)) {
                if (slot > 25) break;
                g.put(slot++, Material.RED_BED, "Home: " + name, x -> run(p, "home", name), "Click to teleport");
            }
            g.put(28, Material.OAK_SIGN, "Set home here", x -> { run(p, "sethome"); smp(p); }, "/sethome <name> for more");
        }
        if (c.getBoolean("essentials.tpa")) g.put(29, Material.ENDER_PEARL, "Teleport to a player", null, "/tpa <player>", "/tpaccept");
        boolean hud = d.getBoolean("hud"), swap = d.getBoolean("swapcast");
        g.put(31, hud ? Material.LIME_DYE : Material.GRAY_DYE, "Coordinates on screen: " + (hud ? "on" : "off"), x -> flip(p, "hud"), "Just for you");
        g.put(32, swap ? Material.LIME_DYE : Material.GRAY_DYE, "Quick cast: " + (swap ? "on" : "off"), x -> flip(p, "swapcast"),
                "Sneak + swap hands casts your", "relic from anywhere in inventory");
        if (p.hasPermission("godfall.admin")) g.put(40, Material.COMPARATOR, "Server toggles", x -> settings(p, "Essentials", List.of("essentials."), 0), "Admin only");
        nav(g, p);
        p.openInventory(g.inv);
    }

    private void run(Player p, String command, String... args) {
        p.closeInventory();
        plugin.essentials.command(p, command, args);
    }

    private void flip(Player p, String key) {
        plugin.data(p).set(key, !plugin.data(p).getBoolean(key));
        plugin.save(p);
        smp(p);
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
