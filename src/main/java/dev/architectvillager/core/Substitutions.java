package dev.architectvillager.core;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Blacklist and look-alike replacement. Pure string logic, applied server-side to every plan. */
public final class Substitutions {
    private final boolean restrictRare;
    private final Set<String> extra = new HashSet<>();
    private final Map<String, String> report = new LinkedHashMap<>();

    public Substitutions(boolean restrictRare, Iterable<String> extraBlacklist) {
        this.restrictRare = restrictRare;
        for (String s : extraBlacklist) extra.add(id(s));
    }

    /** "Diamond_Block[x=y]" -> "minecraft:diamond_block" */
    static String id(String spec) {
        String s = spec.trim().toLowerCase(Locale.ROOT);
        int cut = s.indexOf('[');
        if (cut >= 0) s = s.substring(0, cut);
        cut = s.indexOf('{');
        if (cut >= 0) s = s.substring(0, cut);
        return s.contains(":") ? s : "minecraft:" + s;
    }

    /** Returns the block spec that may actually be placed. */
    public String apply(String spec) {
        String id = id(spec);
        String replacement = null;
        if (!id.startsWith("minecraft:")) replacement = "oak_planks";   // modded blocks: unknown value
        else {
            String n = id.substring(10);
            replacement = dangerous(n);
            if (replacement == null && restrictRare) replacement = rare(n);
            if (replacement == null && extra.contains(id)) replacement = "stone_bricks";
        }
        if (replacement == null) {
            int cut = spec.indexOf('[');
            int end = spec.lastIndexOf(']');
            return cut >= 0 && end > cut ? id + spec.substring(cut, end + 1).toLowerCase(Locale.ROOT) : id;
        }
        // An owner may blacklist the look-alike too.
        if (extra.contains("minecraft:" + replacement)) replacement = "cobblestone";
        report.put(id, "minecraft:" + replacement);
        return "minecraft:" + replacement;
    }

    /** Never placeable, whatever the config says. */
    private static String dangerous(String n) {
        if (n.equals("water")) return "light_blue_stained_glass";
        if (n.equals("lava")) return "orange_stained_glass";
        if (n.equals("tnt")) return "red_wool";
        if (n.equals("fire") || n.equals("soul_fire")) return "lantern";
        if (n.startsWith("infested_")) return "stone_bricks";
        if (n.endsWith("command_block") || n.equals("structure_block") || n.equals("jigsaw")
                || n.equals("barrier") || n.equals("bedrock") || n.equals("light") || n.equals("structure_void")
                || n.equals("end_portal") || n.equals("end_portal_frame") || n.equals("end_gateway")
                || n.equals("nether_portal") || n.equals("reinforced_deepslate") || n.equals("moving_piston"))
            return "stone_bricks";
        return null;
    }

    private static String rare(String n) {
        if (n.endsWith("shulker_box")) return "barrel";
        if (n.endsWith("diamond_ore") || n.endsWith("emerald_ore") || n.endsWith("gold_ore")) return "stone";
        return switch (n) {
            case "diamond_block" -> "light_blue_concrete";
            case "gold_block", "raw_gold_block" -> "yellow_terracotta";
            case "emerald_block" -> "lime_concrete";
            case "netherite_block" -> "black_concrete";
            case "ancient_debris" -> "brown_terracotta";
            case "iron_block", "raw_iron_block" -> "light_gray_concrete";
            case "lapis_block" -> "blue_concrete";
            case "redstone_block" -> "red_concrete";
            case "beacon", "conduit" -> "light_blue_stained_glass";
            case "enchanting_table" -> "bookshelf";
            case "spawner", "trial_spawner", "vault" -> "iron_bars";
            case "lodestone" -> "chiseled_stone_bricks";
            case "respawn_anchor" -> "purple_concrete";
            case "dragon_egg", "dragon_head" -> "black_wool";
            case "heavy_core", "budding_amethyst", "sniffer_egg" -> "purple_wool";
            default -> null;
        };
    }

    public Map<String, String> report() { return report; }
}
