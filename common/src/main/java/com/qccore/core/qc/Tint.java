package com.qccore.core.qc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;

/**
 * Colour by region (T71, review #126), ported from worldedit's {@code blender/qctint.py}, the look of
 * the tinted QC Shorts (batch 8, {@code qcshorts --tint regions}): about a third of a plan's buildings
 * swap their main fill blocks for a near colour of the same kind, stone bricks to polished andesite,
 * tuff or mossy bricks, oak planks to spruce or birch, a terracotta or concrete to the next shade,
 * copper to the next weathering. The Shorts' regions are puzzle shapes; here a region is one building
 * of the plan.
 *
 * <p>What never changes: a unit's framework (its blocks on the cell's 12 edges), glass, and trim (any
 * block that is not one of the building's main fills, or that has no near variant). A block's state is
 * kept, so stairs, slabs, walls and fences keep their shape; a variant is only chosen when it has every
 * form (stairs, slab, wall, fence, gate) the building uses. Roads and street decor are not touched.
 *
 * <p>Off by default ({@code QcPlan.tintRegions}); the player's chosen blocks stay the plan's: the tint
 * is applied to the compiled blocks only. Which buildings turn and to what is fixed by the building
 * keys and the plan's decor seed, so the same plan builds the same way and adding a building rarely
 * changes the others. Registry-free.
 */
public final class Tint {

    /** A family is a building's main fill at this share of its tintable blocks (qctint MAIN_SHARE). */
    public static final double MAIN_SHARE = 0.25;
    /** The share of buildings that turn (qctint's default share). */
    public static final double SHARE = 1.0 / 3;

    static final String FULL = "full";
    static final String STAIRS = "stairs";
    static final String SLAB = "slab";
    static final String WALL = "wall";
    static final String FENCE = "fence";
    static final String GATE = "fence_gate";

    /** family -> form -> block id (with namespace). */
    static final Map<String, Map<String, String>> FAMILIES = new LinkedHashMap<>();
    /** family -> its near families, nearest first. */
    static final Map<String, List<String>> NEAR = new HashMap<>();
    /** block id -> {family, form}. */
    private static final Map<String, String[]> FORM_OF = new HashMap<>();

    private static void fam(String name, String full, String stairs, String slab, String wall, String fence, String gate) {
        Map<String, String> forms = new LinkedHashMap<>();
        String[][] all = {{FULL, full}, {STAIRS, stairs}, {SLAB, slab}, {WALL, wall}, {FENCE, fence}, {GATE, gate}};
        for (String[] f : all) {
            if (f[1] != null) {
                forms.put(f[0], "minecraft:" + f[1]);
            }
        }
        FAMILIES.put(name, forms);
    }

    private static void fam(String name, String full, String stairs, String slab, String wall) {
        fam(name, full, stairs, slab, wall, null, null);
    }

    private static void near(String name, String... to) {
        NEAR.put(name, List.of(to));
    }

    static {
        fam("stone", "stone", "stone_stairs", "stone_slab", null);
        fam("smooth_stone", "smooth_stone", null, "smooth_stone_slab", null);
        fam("cobblestone", "cobblestone", "cobblestone_stairs", "cobblestone_slab", "cobblestone_wall");
        fam("mossy_cobblestone", "mossy_cobblestone", "mossy_cobblestone_stairs", "mossy_cobblestone_slab", "mossy_cobblestone_wall");
        fam("stone_bricks", "stone_bricks", "stone_brick_stairs", "stone_brick_slab", "stone_brick_wall");
        fam("mossy_stone_bricks", "mossy_stone_bricks", "mossy_stone_brick_stairs", "mossy_stone_brick_slab", "mossy_stone_brick_wall");
        fam("cracked_stone_bricks", "cracked_stone_bricks", null, null, null);
        fam("andesite", "andesite", "andesite_stairs", "andesite_slab", "andesite_wall");
        fam("polished_andesite", "polished_andesite", "polished_andesite_stairs", "polished_andesite_slab", null);
        fam("diorite", "diorite", "diorite_stairs", "diorite_slab", "diorite_wall");
        fam("polished_diorite", "polished_diorite", "polished_diorite_stairs", "polished_diorite_slab", null);
        fam("granite", "granite", "granite_stairs", "granite_slab", "granite_wall");
        fam("polished_granite", "polished_granite", "polished_granite_stairs", "polished_granite_slab", null);
        fam("tuff", "tuff", null, null, null); // 1.20.1: no tuff stairs or slabs yet
        fam("calcite", "calcite", null, null, null);
        fam("cobbled_deepslate", "cobbled_deepslate", "cobbled_deepslate_stairs", "cobbled_deepslate_slab", "cobbled_deepslate_wall");
        fam("polished_deepslate", "polished_deepslate", "polished_deepslate_stairs", "polished_deepslate_slab", "polished_deepslate_wall");
        fam("deepslate_bricks", "deepslate_bricks", "deepslate_brick_stairs", "deepslate_brick_slab", "deepslate_brick_wall");
        fam("deepslate_tiles", "deepslate_tiles", "deepslate_tile_stairs", "deepslate_tile_slab", "deepslate_tile_wall");
        fam("bricks", "bricks", "brick_stairs", "brick_slab", "brick_wall");
        fam("mud_bricks", "mud_bricks", "mud_brick_stairs", "mud_brick_slab", "mud_brick_wall");
        fam("packed_mud", "packed_mud", null, null, null);
        fam("sandstone", "sandstone", "sandstone_stairs", "sandstone_slab", "sandstone_wall");
        fam("smooth_sandstone", "smooth_sandstone", "smooth_sandstone_stairs", "smooth_sandstone_slab", null);
        fam("cut_sandstone", "cut_sandstone", null, "cut_sandstone_slab", null);
        fam("red_sandstone", "red_sandstone", "red_sandstone_stairs", "red_sandstone_slab", "red_sandstone_wall");
        fam("smooth_red_sandstone", "smooth_red_sandstone", "smooth_red_sandstone_stairs", "smooth_red_sandstone_slab", null);
        fam("cut_red_sandstone", "cut_red_sandstone", null, "cut_red_sandstone_slab", null);
        fam("quartz_block", "quartz_block", "quartz_stairs", "quartz_slab", null);
        fam("smooth_quartz", "smooth_quartz", "smooth_quartz_stairs", "smooth_quartz_slab", null);
        fam("quartz_bricks", "quartz_bricks", null, null, null);
        fam("blackstone", "blackstone", "blackstone_stairs", "blackstone_slab", "blackstone_wall");
        fam("polished_blackstone", "polished_blackstone", "polished_blackstone_stairs", "polished_blackstone_slab", "polished_blackstone_wall");
        fam("polished_blackstone_bricks", "polished_blackstone_bricks", "polished_blackstone_brick_stairs",
                "polished_blackstone_brick_slab", "polished_blackstone_brick_wall");
        fam("prismarine", "prismarine", "prismarine_stairs", "prismarine_slab", "prismarine_wall");
        fam("prismarine_bricks", "prismarine_bricks", "prismarine_brick_stairs", "prismarine_brick_slab", null);
        fam("dark_prismarine", "dark_prismarine", "dark_prismarine_stairs", "dark_prismarine_slab", null);
        fam("nether_bricks", "nether_bricks", "nether_brick_stairs", "nether_brick_slab", "nether_brick_wall", "nether_brick_fence", null);
        for (String w : new String[]{"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "crimson",
                "warped", "bamboo"}) {
            fam(w + "_planks", w + "_planks", w + "_stairs", w + "_slab", null, w + "_fence", w + "_fence_gate");
        }
        String[] colours = {"white", "light_gray", "gray", "black", "brown", "red", "orange", "yellow", "lime", "green",
                "cyan", "light_blue", "blue", "purple", "magenta", "pink"};
        fam("terracotta", "terracotta", null, null, null);
        for (String c : colours) {
            fam(c + "_terracotta", c + "_terracotta", null, null, null);
            fam(c + "_concrete", c + "_concrete", null, null, null);
        }
        String[] ages = {"", "exposed_", "weathered_", "oxidized_"};
        for (String wax : new String[]{"", "waxed_"}) {
            for (String age : ages) {
                String block = age.isEmpty() ? wax + "copper_block" : wax + age + "copper";
                fam(wax + age + "copper", block, null, null, null);
                String cut = wax + age + "cut_copper";
                fam(cut, cut, cut + "_stairs", cut + "_slab", null);
            }
        }

        near("stone", "andesite", "smooth_stone", "stone_bricks");
        near("smooth_stone", "stone", "polished_andesite");
        near("cobblestone", "mossy_cobblestone", "andesite");
        near("mossy_cobblestone", "cobblestone");
        near("stone_bricks", "polished_andesite", "tuff", "mossy_stone_bricks", "andesite", "cracked_stone_bricks");
        near("mossy_stone_bricks", "stone_bricks");
        near("cracked_stone_bricks", "stone_bricks", "tuff");
        near("andesite", "polished_andesite", "stone_bricks", "tuff", "cobblestone");
        near("polished_andesite", "stone_bricks", "andesite", "tuff", "smooth_stone");
        near("diorite", "polished_diorite", "calcite");
        near("polished_diorite", "diorite", "smooth_quartz", "calcite");
        near("granite", "polished_granite");
        near("polished_granite", "granite", "bricks");
        near("tuff", "andesite", "polished_andesite", "stone_bricks");
        near("calcite", "polished_diorite", "smooth_quartz");
        near("cobbled_deepslate", "polished_deepslate", "deepslate_bricks");
        near("polished_deepslate", "deepslate_bricks", "deepslate_tiles", "cobbled_deepslate");
        near("deepslate_bricks", "deepslate_tiles", "polished_deepslate", "cobbled_deepslate");
        near("deepslate_tiles", "deepslate_bricks", "polished_deepslate");
        near("bricks", "polished_granite", "granite");
        near("mud_bricks", "packed_mud");
        near("packed_mud", "mud_bricks");
        near("sandstone", "smooth_sandstone", "cut_sandstone");
        near("smooth_sandstone", "sandstone", "cut_sandstone");
        near("cut_sandstone", "smooth_sandstone", "sandstone");
        near("red_sandstone", "smooth_red_sandstone", "cut_red_sandstone");
        near("smooth_red_sandstone", "red_sandstone", "cut_red_sandstone");
        near("cut_red_sandstone", "smooth_red_sandstone", "red_sandstone");
        near("quartz_block", "smooth_quartz", "quartz_bricks", "polished_diorite", "calcite");
        near("smooth_quartz", "quartz_block", "polished_diorite", "calcite");
        near("quartz_bricks", "quartz_block", "smooth_quartz");
        near("blackstone", "polished_blackstone", "polished_blackstone_bricks");
        near("polished_blackstone", "polished_blackstone_bricks", "blackstone");
        near("polished_blackstone_bricks", "polished_blackstone", "blackstone");
        near("prismarine", "prismarine_bricks");
        near("prismarine_bricks", "prismarine", "dark_prismarine");
        near("dark_prismarine", "prismarine_bricks");
        near("nether_bricks", "polished_blackstone_bricks");
        near("oak_planks", "spruce_planks", "birch_planks", "jungle_planks");
        near("spruce_planks", "dark_oak_planks", "oak_planks");
        near("birch_planks", "oak_planks", "jungle_planks", "bamboo_planks");
        near("jungle_planks", "oak_planks", "birch_planks", "acacia_planks");
        near("dark_oak_planks", "spruce_planks", "mangrove_planks");
        near("acacia_planks", "jungle_planks", "mangrove_planks");
        near("mangrove_planks", "acacia_planks", "dark_oak_planks", "crimson_planks");
        near("cherry_planks", "birch_planks");
        near("crimson_planks", "mangrove_planks");
        near("warped_planks", "dark_prismarine");
        near("bamboo_planks", "birch_planks");
        near("terracotta", "orange_terracotta", "brown_terracotta");
        Map<String, String[]> shades = new LinkedHashMap<>();
        shades.put("white", new String[]{"light_gray"});
        shades.put("light_gray", new String[]{"white", "gray"});
        shades.put("gray", new String[]{"light_gray", "cyan"});
        shades.put("black", new String[]{"gray"});
        shades.put("brown", new String[]{"red", "orange"});
        shades.put("red", new String[]{"brown", "orange"});
        shades.put("orange", new String[]{"red", "yellow"});
        shades.put("yellow", new String[]{"orange"});
        shades.put("lime", new String[]{"green", "yellow"});
        shades.put("green", new String[]{"lime"});
        shades.put("cyan", new String[]{"light_blue", "gray"});
        shades.put("light_blue", new String[]{"cyan", "light_gray"});
        shades.put("blue", new String[]{"light_blue", "purple"});
        shades.put("purple", new String[]{"magenta", "blue"});
        shades.put("magenta", new String[]{"purple", "pink"});
        shades.put("pink", new String[]{"magenta"});
        shades.forEach((c, ns) -> {
            List<String> terracotta = new ArrayList<>();
            List<String> concrete = new ArrayList<>();
            for (String n : ns) {
                terracotta.add(n + "_terracotta");
                concrete.add(n + "_concrete");
            }
            if (c.equals("orange") || c.equals("brown")) {
                terracotta.add("terracotta");
            }
            NEAR.put(c + "_terracotta", List.copyOf(terracotta));
            NEAR.put(c + "_concrete", List.copyOf(concrete));
        });
        for (String wax : new String[]{"", "waxed_"}) {
            for (int i = 0; i < ages.length; i++) {
                List<String> copper = new ArrayList<>();
                List<String> cut = new ArrayList<>();
                for (int j : new int[]{i - 1, i + 1}) {
                    if (j >= 0 && j < ages.length) {
                        copper.add(wax + ages[j] + "copper");
                        cut.add(wax + ages[j] + "cut_copper");
                    }
                }
                NEAR.put(wax + ages[i] + "copper", List.copyOf(copper));
                NEAR.put(wax + ages[i] + "cut_copper", List.copyOf(cut));
            }
        }
        FAMILIES.forEach((name, forms) -> forms.forEach((form, id) -> FORM_OF.put(id, new String[]{name, form})));
    }

    private Tint() {
    }

    /** {family, form} of a block state, or null for anything outside the tables (glass, trim, logs, modded blocks). */
    static String[] family(String state) {
        return FORM_OF.get(BlockStr.base(state));
    }

    /** The same block in family {@code to}, its state (facing, half, shape, waterlogged...) kept. */
    static String swap(String state, String to) {
        String[] f = family(state);
        int bracket = state.indexOf('[');
        return FAMILIES.get(to).get(f[1]) + (bracket < 0 ? "" : state.substring(bracket));
    }

    /** True when {@code p} lies on one of its cell's 12 framework edges (the posts and beams); cells are 8 apart. */
    static boolean onFrame(BlockPos p) {
        int n = 0;
        for (int v : new int[]{p.getX(), p.getY(), p.getZ()}) {
            if (Math.floorMod(v, 8) == 0) {
                n++;
            }
        }
        return n >= 2;
    }

    /** A near family that has every form in {@code forms}, or null. */
    static String variantFor(String fam, Set<String> forms, Random rng) {
        List<String> ok = new ArrayList<>();
        for (String n : NEAR.getOrDefault(fam, List.of())) {
            Map<String, String> to = FAMILIES.get(n);
            if (to != null && to.keySet().containsAll(forms)) {
                ok.add(n);
            }
        }
        return ok.isEmpty() ? null : ok.get(rng.nextInt(ok.size()));
    }

    /** A stable number for a building key and a seed, the same on every JVM. */
    static long mix(String key, int seed) {
        long h = 0xcbf29ce484222325L ^ seed;
        for (int i = 0; i < key.length(); i++) {
            h ^= key.charAt(i);
            h *= 0x100000001b3L;
        }
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        return h;
    }

    /** One region's choice: the building key and its main fills' variants (family -> near family). */
    public record Choice(String key, Map<String, String> mains) {
    }

    /**
     * Tints {@code blocks} in place: {@code owner} maps a position to its building key (other values,
     * such as {@code "road"}, and positions without one are never touched), {@code keys} are the
     * buildings that may turn. About {@link #SHARE} of them that have a main fill with a near variant
     * get it (at least one when any can). -> the choices, in key order.
     */
    public static List<Choice> apply(Map<BlockPos, String> blocks, Map<BlockPos, String> owner, Set<String> keys, int seed) {
        Map<String, List<BlockPos>> regions = new LinkedHashMap<>();
        for (String key : keys) {
            regions.put(key, new ArrayList<>());
        }
        for (Map.Entry<BlockPos, String> entry : owner.entrySet()) {
            List<BlockPos> pts = regions.get(entry.getValue());
            if (pts != null && blocks.containsKey(entry.getKey()) && !onFrame(entry.getKey())) {
                pts.add(entry.getKey());
            }
        }
        List<Choice> cands = new ArrayList<>();
        for (Map.Entry<String, List<BlockPos>> region : regions.entrySet()) {
            Map<String, Integer> count = new LinkedHashMap<>();
            Map<String, Set<String>> forms = new HashMap<>();
            int tintable = 0;
            for (BlockPos p : region.getValue()) {
                String[] f = family(blocks.get(p));
                if (f != null) {
                    count.merge(f[0], 1, Integer::sum);
                    forms.computeIfAbsent(f[0], k -> new LinkedHashSet<>()).add(f[1]);
                    tintable++;
                }
            }
            List<String> order = new ArrayList<>(count.keySet());
            order.sort(Comparator.comparingInt((String f) -> count.get(f)).reversed()); // stable: first seen wins a tie
            Random rng = new Random(mix(region.getKey(), seed));
            Map<String, String> mains = new LinkedHashMap<>();
            for (String fam : order.subList(0, Math.min(2, order.size()))) {
                if (count.get(fam) >= MAIN_SHARE * tintable) {
                    String to = variantFor(fam, forms.get(fam), rng);
                    if (to != null) {
                        mains.put(fam, to);
                    }
                }
            }
            if (!mains.isEmpty()) {
                cands.add(new Choice(region.getKey(), mains));
            }
        }
        if (cands.isEmpty()) {
            return List.of();
        }
        int n = Math.min(cands.size(), Math.max(1, (int) Math.round(SHARE * regions.size())));
        List<Choice> ranked = new ArrayList<>(cands);
        ranked.sort(Comparator.comparingLong((Choice c) -> mix(c.key(), seed ^ 0x7417)).thenComparing(Choice::key));
        Set<String> picked = new LinkedHashSet<>();
        for (Choice c : ranked.subList(0, n)) {
            picked.add(c.key());
        }
        List<Choice> chosen = new ArrayList<>();
        for (Choice c : cands) {
            if (!picked.contains(c.key())) {
                continue;
            }
            chosen.add(c);
            for (BlockPos p : regions.get(c.key())) {
                String s = blocks.get(p);
                String[] f = family(s);
                if (f != null && c.mains().containsKey(f[0])) {
                    blocks.put(p, swap(s, c.mains().get(f[0])));
                }
            }
        }
        return Collections.unmodifiableList(chosen);
    }
}
