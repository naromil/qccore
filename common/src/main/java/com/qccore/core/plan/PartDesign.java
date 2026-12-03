package com.qccore.core.plan;

import com.qccore.core.qc.BlockChoice;
import java.util.Objects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The design a standing building cell was built with, as an apply records it (T41, review #81 1): the
 * building's {@link BuildingSpec} (template, style name, design options) and the blocks of that style.
 * The {@link Join#signature signature} on a record only tells "same design or not"; this is the design
 * itself, so a later plan can copy it (Pick aimed on a built unit) or take the building back into the plan
 * to change it (Tweak on a built unit, T42).
 *
 * <p>Registry-free. Both parts are copies, never the plan's live objects.
 */
public record PartDesign(BuildingSpec spec, BlockChoice style) {

    public PartDesign {
        Objects.requireNonNull(spec, "spec");
        spec = spec.copy();
        style = style == null ? null : style.copy();
    }

    /** The design of a plan building, or {@code null} when the plan has no such building. */
    public static PartDesign of(QcPlan plan, String building) {
        BuildingSpec spec = building == null ? null : plan.buildings().get(building);
        if (spec == null) {
            return null;
        }
        return new PartDesign(spec, spec.style == null ? null : plan.styles().get(spec.style));
    }

    /** The signature a plan holding just this design would give it (equal to the recorded one). */
    public int signature() {
        QcPlan plan = new QcPlan();
        plan.buildings().put("a", spec);
        if (style != null && spec.style != null) {
            plan.styles().put(spec.style, style);
        }
        return Join.signature(plan, "a");
    }

    /**
     * The name of a plan style holding this design's blocks, adding one when needed: the recorded name
     * when the plan has no style of that name or the same blocks under it (so the signature, and with it
     * the join to what stands, is kept), else another style with the same blocks, else the recorded name
     * with a number. A design recorded without blocks keeps its name and adds nothing.
     */
    public String adoptStyle(QcPlan plan) {
        String name = spec.style == null || spec.style.isBlank() ? "built" : spec.style;
        if (style == null) {
            return name;
        }
        BlockChoice same = plan.styles().get(name);
        if (same == null || same.equals(style)) {
            plan.styles().put(name, style.copy());
            return name;
        }
        for (java.util.Map.Entry<String, BlockChoice> entry : plan.styles().entrySet()) {
            if (entry.getValue().equals(style)) {
                return entry.getKey();
            }
        }
        int n = 2;
        while (plan.styles().containsKey(name + " " + n)) {
            n++;
        }
        plan.styles().put(name + " " + n, style.copy());
        return name + " " + n;
    }

    /** The spec a plan building of this design gets once its blocks are in the plan under {@code styleName}. */
    public BuildingSpec specFor(String styleName) {
        BuildingSpec out = spec.copy();
        out.style = styleName;
        return out;
    }

    public CompoundTag toNbt() {
        CompoundTag tag = spec.toNbt();
        if (style != null) {
            tag.put("blocks", style.toNbt());
        }
        return tag;
    }

    public static PartDesign fromNbt(CompoundTag tag) {
        BuildingSpec spec = BuildingSpec.fromNbt(tag);
        BlockChoice style = tag.contains("blocks", Tag.TAG_COMPOUND) ? BlockChoice.fromNbt(tag.getCompound("blocks")) : null;
        return new PartDesign(spec, style);
    }
}
