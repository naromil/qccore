package com.qccore.core.nbt;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.qccore.core.plan.BuildingSpec;
import com.qccore.core.plan.QcPlan;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * The plan file qckit and QCCore share, {@code <name>.qcplan.json} (review #130): {@link PlanCodec}'s
 * format written as JSON, plus three keys of its own:
 * <pre>
 * {"qcplan": 1, "source": {"tool": "qckit" | "qccore", ...}, "unsupported": ["what the plan's maker
 *  built that QCCore leaves out", ...], ...PlanCodec keys}
 * </pre>
 * qckit's {@code Plan.save()} writes one next to every {@code .schem} (worldedit
 * {@code quarterchunk/qckit/qcplan.py}, which documents the coordinates); QCCore loads it as a template
 * that keeps its blocks and exports the player's plan in the same form. Only qckit adds fields: a file
 * of a newer version than {@link #VERSION} is refused rather than half read.
 */
public final class PlanJson {

    /** The newest plan-file version this build reads and writes. */
    public static final int VERSION = 1;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private PlanJson() {
    }

    /** A read plan file: the plan, and what its maker built that QCCore leaves out. */
    public record Read(QcPlan plan, List<String> unsupported, String tool) {
    }

    public static Read read(String json) {
        JsonElement parsed = JsonParser.parseString(json);
        if (!parsed.isJsonObject()) {
            throw new IllegalArgumentException("not a plan file: the top level is not an object");
        }
        JsonObject root = parsed.getAsJsonObject();
        int version = root.has("qcplan") ? root.get("qcplan").getAsInt() : 0;
        if (version < 1) {
            throw new IllegalArgumentException("not a plan file: no \"qcplan\" version");
        }
        if (version > VERSION) {
            throw new IllegalArgumentException("plan file version " + version + " is newer than this QCCore reads ("
                    + VERSION + "): update QCCore");
        }
        List<String> unsupported = new ArrayList<>();
        if (root.has("unsupported") && root.get("unsupported").isJsonArray()) {
            for (JsonElement e : root.getAsJsonArray("unsupported")) {
                unsupported.add(e.getAsString());
            }
        }
        String tool = "";
        if (root.has("source") && root.get("source").isJsonObject()
                && root.getAsJsonObject("source").has("tool")) {
            tool = root.getAsJsonObject("source").get("tool").getAsString();
        }
        CompoundTag tag = (CompoundTag) toTag(root);
        QcPlan plan = PlanCodec.fromNbt(tag);
        // NBT forgets key order; keep the file's, which is the order its maker built the buildings in
        // (a stamp renames them in this order, and the first built keeps a shared plane)
        if (root.has("buildings") && root.get("buildings").isJsonObject()) {
            Map<String, BuildingSpec> ordered = new LinkedHashMap<>();
            for (String key : root.getAsJsonObject("buildings").keySet()) {
                BuildingSpec spec = plan.buildings().get(key);
                if (spec != null) {
                    ordered.put(key, spec);
                }
            }
            ordered.putAll(plan.buildings());
            plan.buildings().clear();
            plan.buildings().putAll(ordered);
        }
        return new Read(plan, unsupported, tool);
    }

    /** The plan as a plan file, made by QCCore (nothing unsupported). */
    public static String write(QcPlan plan) {
        JsonObject root = new JsonObject();
        root.addProperty("qcplan", VERSION);
        JsonObject source = new JsonObject();
        source.addProperty("tool", "qccore");
        root.add("source", source);
        root.add("unsupported", new JsonArray());
        JsonObject body = toJson(PlanCodec.toNbt(plan)).getAsJsonObject();
        // NBT forgets key order: write the buildings in the plan's own order
        JsonObject buildings = new JsonObject();
        plan.buildings().forEach((key, spec) -> buildings.add(key, toJson(spec.toNbt())));
        body.add("buildings", buildings);
        body.entrySet().forEach(e -> root.add(e.getKey(), e.getValue()));
        return GSON.toJson(root) + "\n";
    }

    /** JSON to NBT: whole numbers become ints (what PlanCodec reads), others doubles. */
    static Tag toTag(JsonElement e) {
        if (e.isJsonObject()) {
            CompoundTag tag = new CompoundTag();
            e.getAsJsonObject().entrySet().forEach(entry -> {
                if (!entry.getValue().isJsonNull()) {
                    tag.put(entry.getKey(), toTag(entry.getValue()));
                }
            });
            return tag;
        }
        if (e.isJsonArray()) {
            ListTag list = new ListTag();
            for (JsonElement item : e.getAsJsonArray()) {
                if (!item.isJsonNull()) {
                    list.add(toTag(item));
                }
            }
            return list;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (p.isBoolean()) {
            return IntTag.valueOf(p.getAsBoolean() ? 1 : 0);
        }
        if (p.isNumber()) {
            BigDecimal n = p.getAsBigDecimal();
            if (n.stripTrailingZeros().scale() <= 0) {
                return IntTag.valueOf(n.intValueExact());
            }
            return DoubleTag.valueOf(n.doubleValue());
        }
        return StringTag.valueOf(p.getAsString());
    }

    static JsonElement toJson(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            JsonObject o = new JsonObject();
            for (String key : compound.getAllKeys()) {
                o.add(key, toJson(compound.get(key)));
            }
            return o;
        }
        if (tag instanceof ListTag list) {
            JsonArray a = new JsonArray();
            for (Tag item : list) {
                a.add(toJson(item));
            }
            return a;
        }
        if (tag instanceof DoubleTag d) {
            return new JsonPrimitive(d.getAsDouble());
        }
        if (tag instanceof NumericTag n) {
            return new JsonPrimitive(n.getAsLong());
        }
        return new JsonPrimitive(tag.getAsString());
    }
}
