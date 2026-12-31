package dev.architectvillager.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Offline fallback: keyword parser that designs cottages, houses and towers. */
public final class LocalDesigner {
    private static final Pattern SIZE = Pattern.compile("\\b(\\d{1,2})\\s*(?:x|by)\\s*(\\d{1,2})\\b");
    private static final Pattern STORIES = Pattern.compile("\\b([123]|one|two|three)[\\s-]*(?:stor(?:y|ey|ies|eys)|floors?)\\b");

    public static AiReply respond(String message) {
        String t = message.toLowerCase(Locale.ROOT);
        boolean wantsBuild = t.matches("(?s).*\\b(build|make|design|construct|create)\\b.*")
                || t.matches("(?s).*\\b(house|cottage|cabin|tower|hut|home)\\b.*");
        if (wantsBuild) {
            JsonObject plan = design(t);
            return new AiReply("Here is my sketch: " + plan.get("name").getAsString()
                    + ". Press Build if you like it.", plan);
        }
        String reply;
        if (t.matches("(?s).*\\b(hi|hello|hey)\\b.*")) reply = "Good day! What shall we build?";
        else if (t.contains("thank")) reply = "My pleasure. A good wall is its own reward.";
        else if (t.contains("who are you")) reply = "I am the Master Builder of this village.";
        else reply = "Describe a house or tower, for example: a cozy 2-story oak cottage with a glass roof.";
        return new AiReply(reply, null);
    }

    static JsonObject design(String t) {
        String wood = t.contains("dark oak") ? "dark_oak" : t.contains("spruce") ? "spruce"
                : t.contains("birch") ? "birch" : t.contains("jungle") ? "jungle"
                : t.contains("acacia") ? "acacia" : t.contains("cherry") ? "cherry" : "oak";
        String wall = t.contains("cobble") ? "cobblestone" : t.contains("stone") ? "stone_bricks"
                : t.contains("brick") ? "bricks" : t.contains("sandstone") ? "smooth_sandstone"
                : t.contains("quartz") ? "quartz_block" : wood + "_planks";
        for (String rare : new String[]{"diamond", "gold", "emerald", "netherite", "iron"})
            if (t.contains(rare)) wall = rare + "_block";   // Substitutions swaps these later
        boolean tower = t.contains("tower");
        boolean glassRoof = t.contains("glass roof");

        int w = tower ? 7 : t.contains("big") || t.contains("large") ? 11 : t.contains("small") || t.contains("tiny") ? 5 : 7;
        int d = w;
        Matcher size = SIZE.matcher(t);
        if (size.find()) {
            w = clamp(Integer.parseInt(size.group(1)), 5, 15);
            d = clamp(Integer.parseInt(size.group(2)), 5, 15);
        }
        int stories = tower ? 3 : 1;
        Matcher m = STORIES.matcher(t);
        if (m.find()) stories = switch (m.group(1)) { case "2", "two" -> 2; case "3", "three" -> 3; default -> 1; };

        JsonArray ops = new JsonArray();
        int top = stories * 4;
        op(ops, 0, 0, 0, w - 1, 0, d - 1, wood + "_planks", false);
        for (int s = 0; s < stories; s++) {
            int y = s * 4;
            op(ops, 0, y + 1, 0, w - 1, y + 3, d - 1, wall, true);
            op(ops, 0, y + 4, 0, w - 1, y + 4, d - 1, wood + "_planks", false);
            for (int[] c : new int[][]{{0, 0}, {w - 1, 0}, {0, d - 1}, {w - 1, d - 1}})
                op(ops, c[0], y + 1, c[1], c[0], y + 4, c[1], wood + "_log", false);
            op(ops, 0, y + 2, d / 2, 0, y + 2, d / 2, "glass_pane", false);
            op(ops, w - 1, y + 2, d / 2, w - 1, y + 2, d / 2, "glass_pane", false);
            op(ops, w / 2, y + 2, d - 1, w / 2, y + 2, d - 1, "glass_pane", false);
            op(ops, 1, y + 1, 1, 1, y + 1, 1, "lantern", false);
        }
        op(ops, w / 2, 1, 0, w / 2, 1, 0, "minecraft:" + wood + "_door[facing=south,half=lower]", false);
        op(ops, w / 2, 2, 0, w / 2, 2, 0, "air", false);
        if (stories > 1) op(ops, w - 2, 1, d - 2, w - 2, top - 4, d - 2, "minecraft:ladder[facing=north]", false);
        op(ops, 1, 1, d - 2, 1, 1, d - 2, "crafting_table", false);

        if (tower) {
            for (int x = 0; x < w; x += 2) { op(ops, x, top + 1, 0, x, top + 1, 0, wall, false); op(ops, x, top + 1, d - 1, x, top + 1, d - 1, wall, false); }
            for (int z = 0; z < d; z += 2) { op(ops, 0, top + 1, z, 0, top + 1, z, wall, false); op(ops, w - 1, top + 1, z, w - 1, top + 1, z, wall, false); }
        } else {
            if (glassRoof) op(ops, 1, top, 1, w - 2, top, d - 2, "air", false);
            for (int i = 0; i <= (w - 1) / 2; i++) {
                int y = top + 1 + i, l = i, r = w - 1 - i;
                String left = glassRoof ? "glass" : "minecraft:" + wood + "_stairs[facing=east]";
                String right = glassRoof ? "glass" : "minecraft:" + wood + "_stairs[facing=west]";
                if (l == r) op(ops, l, y, 0, l, y, d - 1, glassRoof ? "glass" : wood + "_planks", false);
                else {
                    op(ops, l, y, 0, l, y, d - 1, left, false);
                    op(ops, r, y, 0, r, y, d - 1, right, false);
                    if (r - l > 1) {   // gable ends
                        op(ops, l + 1, y, 0, r - 1, y, 0, glassRoof ? "glass" : wall, false);
                        op(ops, l + 1, y, d - 1, r - 1, y, d - 1, glassRoof ? "glass" : wall, false);
                    }
                }
            }
        }
        JsonObject plan = new JsonObject();
        plan.addProperty("name", stories + "-story " + wood.replace('_', ' ') + (tower ? " tower" : " cottage")
                + (glassRoof && !tower ? " with a glass roof" : ""));
        plan.add("ops", ops);
        return plan;
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    private static void op(JsonArray ops, int x1, int y1, int z1, int x2, int y2, int z2, String block, boolean hollow) {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray(), b = new JsonArray();
        a.add(x1); a.add(y1); a.add(z1);
        b.add(x2); b.add(y2); b.add(z2);
        o.add("from", a); o.add("to", b);
        o.addProperty("block", block);
        o.addProperty("hollow", hollow);
        ops.add(o);
    }
}
