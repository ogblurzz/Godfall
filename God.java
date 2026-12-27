package smp.godfall;

import org.bukkit.Material;

public enum God {
    VEYRATH("Veyrath", "God of Shadows", "First Shadow", Material.ENDER_PEARL, "Where the forest grows dark and the light struggles to reach the ground, shadows gather."),
    MALACHAR("Malachar", "God of Blood", "Bloodbound", Material.REDSTONE, "Beyond the veil of fire, where crimson roots feed upon ancient stone, blood remembers."),
    AURELION("Aurelion", "God of Protection", "First Guardian", Material.SHIELD, "Where the ocean monuments stand beneath the waves, an ancient guardian waits."),
    ORYNDOR("Oryndor", "God of Sight", "Soulseer", Material.SPYGLASS, "Among towering peaks and glittering geodes, the world reveals fragments of its secrets."),
    DRAVOK("Dravok", "God of Destruction", "Harbinger of Ruin", Material.BLAZE_POWDER, "Where blackstone meets the heat of the Nether, destruction leaves its mark."),
    ECLYRIUS("Eclyrius", "The First God", "Firstborn of Creation", Material.END_CRYSTAL, "Beyond the final gateway, in the realm of the End, the First God awaits.");

    final String label, role, title, clue;
    final Material icon;

    God(String label, String role, String title, Material icon, String clue) {
        this.label = label; this.role = role; this.title = title; this.icon = icon; this.clue = clue;
    }

    String key() { return name().toLowerCase(); }

    static God of(String s) {
        for (God g : values()) if (g.name().equalsIgnoreCase(s)) return g;
        return null;
    }
}
