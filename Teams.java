package smp.godfall;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import java.util.*;

final class Teams {
    private final Godfall plugin;

    Teams(Godfall plugin) { this.plugin = plugin; }

    ConfigurationSection all() {
        var g = plugin.store.global();
        var s = g.getConfigurationSection("teams");
        return s != null ? s : g.createSection("teams");
    }

    String of(UUID id) {
        for (String name : all().getKeys(false))
            if (all().getStringList(name + ".members").contains(id.toString())) return name;
        return null;
    }

    boolean same(Player a, Player b) {
        String t = of(a.getUniqueId());
        return t != null && t.equals(of(b.getUniqueId()));
    }

    boolean friendlyFire(Player p) { return all().getBoolean(of(p.getUniqueId()) + ".ff"); }

    /** Rebuilds the scoreboard teams that colour name tags and the tab list. */
    void refresh() {
        Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
        for (Team t : new ArrayList<>(board.getTeams())) if (t.getName().startsWith("gf_")) t.unregister();
        for (String name : all().getKeys(false)) {
            Team t = board.registerNewTeam("gf_" + name);
            NamedTextColor colour = NamedTextColor.NAMES.value(all().getString(name + ".colour", "white"));
            t.color(colour != null ? colour : NamedTextColor.WHITE);
            for (String id : all().getStringList(name + ".members")) {
                String n = Bukkit.getOfflinePlayer(UUID.fromString(id)).getName();
                if (n != null) t.addEntry(n);
            }
        }
    }

    private void commit() { plugin.store.save("global"); refresh(); }

    void command(Player p, String[] a) {
        String sub = a.length > 1 ? a[1].toLowerCase() : "info";
        String arg = a.length > 2 ? a[2] : "";
        String id = p.getUniqueId().toString();
        String mine = of(p.getUniqueId());

        if (sub.equals("create") || sub.equals("accept")) {
            if (mine != null) { Godfall.say(p, "Leave your team first."); return; }
            if (sub.equals("create")) {
                if (!arg.matches("[A-Za-z0-9_]{1,10}") || taken(arg)) { Godfall.say(p, "Pick an unused name of up to 10 letters or numbers."); return; }
                all().set(arg + ".leader", id);
                all().set(arg + ".members", List.of(id));
            } else {
                List<String> members = all().getStringList(arg + ".members");
                List<String> invites = all().getStringList(arg + ".invites");
                if (!invites.remove(id)) { Godfall.say(p, "No invitation from that team."); return; }
                if (members.size() >= plugin.getConfig().getInt("rules.team-size")) { Godfall.say(p, "That team is full."); return; }
                members.add(id);
                all().set(arg + ".members", members);
                all().set(arg + ".invites", invites);
            }
            commit();
            Godfall.say(p, "You joined " + arg + ".");
            return;
        }
        if (sub.equals("decline")) {
            List<String> invites = all().getStringList(arg + ".invites");
            if (invites.remove(id)) { all().set(arg + ".invites", invites); commit(); }
            Godfall.say(p, "Invitation declined.");
            return;
        }
        if (sub.equals("info")) {
            for (String t : all().getKeys(false))
                if (all().getStringList(t + ".invites").contains(id)) Godfall.say(p, "Invited to " + t + ": /godfall team accept " + t);
            if (mine == null) { Godfall.say(p, "No team. /godfall team create <name>"); return; }
            Godfall.say(p, "Team " + mine + ", friendly fire " + (all().getBoolean(mine + ".ff") ? "on" : "off"));
            for (String m : all().getStringList(mine + ".members"))
                Godfall.say(p, " - " + Bukkit.getOfflinePlayer(UUID.fromString(m)).getName());
            Godfall.say(p, "Commands: invite, kick, transfer <player> | rename <name> | colour <colour> | ff on/off | leave | disband");
            return;
        }
        if (mine == null) { Godfall.say(p, "You are not in a team."); return; }
        boolean leader = id.equals(all().getString(mine + ".leader"));
        List<String> members = all().getStringList(mine + ".members");
        if (sub.equals("leave")) {
            if (leader) { Godfall.say(p, "Transfer leadership or disband first."); return; }
            members.remove(id);
            all().set(mine + ".members", members);
            commit();
            return;
        }
        if (!leader) { Godfall.say(p, "Only the leader can do that."); return; }
        long quiet = plugin.getConfig().getLong("rules.team-change-combat-seconds") * 1000;
        if (!sub.equals("invite") && System.currentTimeMillis() - plugin.data(p).getLong("combat") < quiet) {
            Godfall.say(p, "Stay out of PvP for " + quiet / 1000 + " seconds first.");
            return;
        }
        OfflinePlayer other = arg.isEmpty() ? null : Bukkit.getOfflinePlayerIfCached(arg);
        String oid = other == null ? "" : other.getUniqueId().toString();
        switch (sub) {
            case "invite" -> {
                Player online = Bukkit.getPlayerExact(arg);
                if (online == null || of(online.getUniqueId()) != null) { Godfall.say(p, "That player is offline or already in a team."); return; }
                List<String> invites = all().getStringList(mine + ".invites");
                invites.add(online.getUniqueId().toString());
                all().set(mine + ".invites", invites);
                Godfall.say(online, "Invited to " + mine + ": /godfall team accept " + mine);
            }
            case "kick" -> {
                if (oid.equals(id) || !members.remove(oid)) { Godfall.say(p, "Not a kickable member."); return; }
                all().set(mine + ".members", members);
            }
            case "transfer" -> {
                if (!members.contains(oid)) { Godfall.say(p, "Not a member."); return; }
                all().set(mine + ".leader", oid);
            }
            case "ff" -> all().set(mine + ".ff", arg.equalsIgnoreCase("on"));
            case "colour", "color" -> {
                if (NamedTextColor.NAMES.value(arg.toLowerCase()) == null) { Godfall.say(p, "Colours: " + String.join(", ", NamedTextColor.NAMES.keys())); return; }
                all().set(mine + ".colour", arg.toLowerCase());
            }
            case "rename" -> {
                if (!arg.matches("[A-Za-z0-9_]{1,10}") || taken(arg)) { Godfall.say(p, "Invalid or used name."); return; }
                Map<String, Object> copy = all().getConfigurationSection(mine).getValues(true);
                all().createSection(arg, copy);
                all().set(mine, null);
            }
            case "disband" -> all().set(mine, null);
            default -> { Godfall.say(p, "Unknown team command."); return; }
        }
        commit();
        Godfall.say(p, "Team updated.");
    }

    private boolean taken(String name) {
        return all().getKeys(false).stream().anyMatch(name::equalsIgnoreCase);
    }
}
