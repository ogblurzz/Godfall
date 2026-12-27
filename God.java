package smp.godfall;

import org.bukkit.Material;

public enum God {
    VEYRATH("Veyrath", "God of Shadows", "First Shadow", Material.ENDER_PEARL, "Where the forest grows dark and the light struggles to reach the ground, shadows gather.", org.bukkit.Color.fromRGB(150, 80, 220), Material.PURPLE_STAINED_GLASS_PANE),
    MALACHAR("Malachar", "God of Blood", "Bloodbound", Material.REDSTONE, "Beyond the veil of fire, where crimson roots feed upon ancient stone, blood remembers.", org.bukkit.Color.fromRGB(200, 30, 45), Material.RED_STAINED_GLASS_PANE),
    AURELION("Aurelion", "God of Protection", "First Guardian", Material.SHIELD, "Where the ocean monuments stand beneath the waves, an ancient guardian waits.", org.bukkit.Color.fromRGB(245, 200, 60), Material.YELLOW_STAINED_GLASS_PANE),
    ORYNDOR("Oryndor", "God of Sight", "Soulseer", Material.SPYGLASS, "Among towering peaks and glittering geodes, the world reveals fragments of its secrets.", org.bukkit.Color.fromRGB(60, 200, 190), Material.CYAN_STAINED_GLASS_PANE),
    DRAVOK("Dravok", "God of Destruction", "Harbinger of Ruin", Material.BLAZE_POWDER, "Where blackstone meets the heat of the Nether, destruction leaves its mark.", org.bukkit.Color.fromRGB(240, 110, 30), Material.ORANGE_STAINED_GLASS_PANE),
    ECLYRIUS("Eclyrius", "The First God", "Firstborn of Creation", Material.END_CRYSTAL, "Beyond the final gateway, in the realm of the End, the First God awaits.", org.bukkit.Color.fromRGB(235, 240, 255), Material.WHITE_STAINED_GLASS_PANE);

    final String label, role, title, clue;
    final org.bukkit.Color colour;
    final Material pane;
    final Material icon;

    God(String label, String role, String title, Material icon, String clue, org.bukkit.Color colour, Material pane) {
        this.colour = colour; this.pane = pane;
        this.label = label; this.role = role; this.title = title; this.icon = icon; this.clue = clue;
    }

    String key() { return name().toLowerCase(); }

    static God of(String s) {
        for (God g : values()) if (g.name().equalsIgnoreCase(s)) return g;
        return null;
    }
}
