package com.qccore.core.plan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * What a survival apply costs (T40): item id -> count of the blocks the plan places, plus the blocks
 * it cannot pay for from an inventory (no item, e.g. lava or fire) and the blocks it would have to
 * break that survival cannot break (bedrock). Registry-free; {@code world/QcSurvival} fills it from
 * the compiled plan and the world, and compares it with the player's inventory.
 */
public final class BlockBill {

    /** How many kinds of block a one-line summary names before "(+N more kinds)". */
    public static final int SHOWN = 4;

    private final Map<String, Integer> need = new TreeMap<>();
    private final Set<String> noItem = new TreeSet<>();
    private final Set<String> unbreakable = new TreeSet<>();

    public void add(String item, int count) {
        if (count > 0) {
            need.merge(item, count, Integer::sum);
        }
    }

    public void noItem(String block) {
        noItem.add(block);
    }

    public void unbreakable(String block) {
        unbreakable.add(block);
    }

    public Map<String, Integer> need() {
        return Collections.unmodifiableMap(need);
    }

    public Set<String> noItem() {
        return Collections.unmodifiableSet(noItem);
    }

    public Set<String> unbreakable() {
        return Collections.unmodifiableSet(unbreakable);
    }

    public int total() {
        int sum = 0;
        for (int count : need.values()) {
            sum += count;
        }
        return sum;
    }

    /**
     * What {@code have} lacks, most missing first (ties by id), so the summary leads with what
     * matters most to gather.
     */
    public Map<String, Integer> missing(Map<String, Integer> have) {
        List<Map.Entry<String, Integer>> lacking = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : need.entrySet()) {
            int lack = entry.getValue() - have.getOrDefault(entry.getKey(), 0);
            if (lack > 0) {
                lacking.add(Map.entry(entry.getKey(), lack));
            }
        }
        lacking.sort(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed()
                .thenComparing(Map.Entry::getKey));
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : lacking) {
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    /** "40 Bricks, 12 Spruce Planks (+3 more kinds)": the first {@code shown} entries, in order. */
    public static String summary(Map<String, Integer> counts, int shown, Function<String, String> name) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (i == shown) {
                break;
            }
            if (i > 0) {
                out.append(", ");
            }
            out.append(entry.getValue()).append(' ').append(name.apply(entry.getKey()));
            i++;
        }
        if (counts.size() > shown) {
            out.append(" (+").append(counts.size() - shown).append(" more kind").append(counts.size() - shown == 1 ? "" : "s").append(')');
        }
        return out.toString();
    }
}
