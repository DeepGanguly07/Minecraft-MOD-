package dev.architectvillager.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON form: {"name":"..","palette":{"w":"minecraft:oak_planks"},
 *             "ops":[{"from":[x,y,z],"to":[x,y,z],"block":"w","hollow":false}]}
 * y=0 is the floor, the front faces -z. Later ops override earlier ones; "air" carves.
 */
public record Blueprint(String name, int sizeX, int sizeY, int sizeZ, List<Voxel> voxels) {
    public record Voxel(int x, int y, int z, String block) {}
    private record P(int x, int y, int z) {}

    public static Blueprint parse(JsonObject root, int maxDim, int maxBlocks) {
        JsonObject palette = root.has("palette") && root.get("palette").isJsonObject()
                ? root.getAsJsonObject("palette") : new JsonObject();
        if (!root.has("ops") || !root.get("ops").isJsonArray()) throw new IllegalArgumentException("plan has no ops");
        JsonArray ops = root.getAsJsonArray("ops");
        if (ops.size() > 600) throw new IllegalArgumentException("plan is too complex");

        Map<P, String> cells = new HashMap<>();
        long work = 0;
        for (JsonElement el : ops) {
            JsonObject op = el.getAsJsonObject();
            int[] a = vec(op, "from"), b = op.has("to") ? vec(op, "to") : a;
            String key = op.get("block").getAsString();
            String block = palette.has(key) ? palette.get(key).getAsString() : key;
            boolean air = block.equals("air") || block.equals("minecraft:air") || block.equals("minecraft:cave_air");
            boolean hollow = op.has("hollow") && op.get("hollow").getAsBoolean();
            int[] lo = new int[3], hi = new int[3];
            long volume = 1;
            for (int i = 0; i < 3; i++) {
                lo[i] = Math.min(a[i], b[i]);
                hi[i] = Math.max(a[i], b[i]);
                if (hi[i] - lo[i] >= maxDim) throw new IllegalArgumentException("part is larger than " + maxDim + " blocks");
                volume *= hi[i] - lo[i] + 1;
            }
            if ((work += volume) > 500_000) throw new IllegalArgumentException("plan is too large");
            for (int x = lo[0]; x <= hi[0]; x++)
                for (int y = lo[1]; y <= hi[1]; y++)
                    for (int z = lo[2]; z <= hi[2]; z++) {
                        // hollow = the four walls only; floors and ceilings are separate ops
                        if (hollow && x != lo[0] && x != hi[0] && z != lo[2] && z != hi[2]) continue;
                        if (air) cells.remove(new P(x, y, z));
                        else cells.put(new P(x, y, z), block);
                    }
            if (cells.size() > maxBlocks) throw new IllegalArgumentException("more than " + maxBlocks + " blocks");
        }
        if (cells.isEmpty()) throw new IllegalArgumentException("plan is empty");

        int minX = 999, minY = 999, minZ = 999, maxX = -999, maxY = -999, maxZ = -999;
        for (P p : cells.keySet()) {
            minX = Math.min(minX, p.x); maxX = Math.max(maxX, p.x);
            minY = Math.min(minY, p.y); maxY = Math.max(maxY, p.y);
            minZ = Math.min(minZ, p.z); maxZ = Math.max(maxZ, p.z);
        }
        int sx = maxX - minX + 1, sy = maxY - minY + 1, sz = maxZ - minZ + 1;
        if (sx > maxDim || sy > maxDim || sz > maxDim) throw new IllegalArgumentException("building exceeds " + maxDim + " blocks");

        List<Voxel> out = new ArrayList<>(cells.size());
        for (var e : cells.entrySet())
            out.add(new Voxel(e.getKey().x - minX, e.getKey().y - minY, e.getKey().z - minZ, e.getValue()));
        out.sort(Comparator.comparingInt(Voxel::y).thenComparingInt(Voxel::z).thenComparingInt(Voxel::x));

        String name = root.has("name") ? root.get("name").getAsString() : "building";
        if (name.length() > 60) name = name.substring(0, 60);
        return new Blueprint(name, sx, sy, sz, out);
    }

    private static int[] vec(JsonObject op, String key) {
        JsonArray a = op.getAsJsonArray(key);
        if (a == null || a.size() != 3) throw new IllegalArgumentException("bad coordinate");
        int[] v = new int[3];
        for (int i = 0; i < 3; i++) {
            v[i] = a.get(i).getAsInt();
            if (Math.abs(v[i]) > 128) throw new IllegalArgumentException("coordinate out of range");
        }
        return v;
    }
}
