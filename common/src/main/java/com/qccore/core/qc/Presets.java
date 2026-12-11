package com.qccore.core.qc;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Preset block choices: the styles of the QC Shorts batch builds in the worldedit repo
 * ({@code builds/qc_*.py}, their {@code blocks={...}} dicts), selectable in the block chooser next to
 * the player's own kits.
 *
 * <p>A preset is only a starting point. Loading one copies its blocks into the selected style, where
 * every role stays the player's to change, and it never fills a role the batch left unset: those stay
 * open and are named until the player picks them (the user, 2026-11-19: presets are fine "as long as"
 * players keep "freedom over their block choice"). The ids are the batches' own, except Create's
 * {@code create:framed_glass}, which is vanilla {@code minecraft:glass} here. Lane dicts become
 * {@code floor1..4}/{@code joint1..4}/... roles and {@code wall_mix} dicts {@code id=share} lists.
 *
 * <p>The list is generated, not typed (review #130): worldedit's {@code quarterchunk/qcpresets.py} reads
 * every {@code builds/qc_*.py} and writes {@link #RESOURCE}, one preset per building and road style a
 * build uses, named {@code <build>_<the dict's name>}; re-run it after new builds. A registry like
 * {@link Templates} and {@link Roles}: another preset is still a {@link #register} call, and the chooser
 * lists whatever is registered. Registry-free, so it is JUnit-tested.
 */
public final class Presets {

    /** A registered preset: its name, where it came from and its blocks. */
    public record Preset(String name, String kind, String source, Map<String, String> blocks) {
        /** A fresh style holding the preset's blocks, for the player to edit. */
        public BlockChoice choice() {
            BlockChoice choice = new BlockChoice(kind);
            blocks.forEach(choice::set);
            return choice;
        }
    }

    private static final Map<String, Preset> PRESETS = new LinkedHashMap<>();
    /** The template a building preset's build first used it on (what the preset screen shows it on). */
    private static final Map<String, String> TEMPLATE_OF = new LinkedHashMap<>();

    /** The generated preset list, a classpath resource (written by worldedit's {@code quarterchunk/qcpresets.py}). */
    static final String RESOURCE = "/qccore/presets.json";

    static {
        try (InputStream in = Presets.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("qccore: " + RESOURCE + " is missing from the jar");
            }
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement e : root.getAsJsonArray("presets")) {
                JsonObject p = e.getAsJsonObject();
                List<String> pairs = new ArrayList<>();
                p.getAsJsonObject("blocks").entrySet().forEach(b -> {
                    pairs.add(b.getKey());
                    pairs.add(b.getValue().getAsString());
                });
                String name = p.get("name").getAsString();
                register(name, p.get("kind").getAsString(), p.get("source").getAsString(), pairs.toArray(String[]::new));
                if (p.has("template")) {
                    TEMPLATE_OF.put(name, p.get("template").getAsString());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Presets() {
    }

    /** Registers (or replaces) a preset; {@code roleAndId} alternates role names and block ids. */
    public static void register(String name, String kind, String source, String... roleAndId) {
        if (roleAndId.length % 2 != 0) {
            throw new IllegalArgumentException("preset " + name + ": roles and ids must come in pairs");
        }
        Map<String, String> blocks = new LinkedHashMap<>();
        for (int i = 0; i < roleAndId.length; i += 2) {
            blocks.put(roleAndId[i], roleAndId[i + 1]);
        }
        PRESETS.put(name, new Preset(name, kind, source, Collections.unmodifiableMap(blocks)));
    }

    /** The names of the presets of one kind of style, in registration order. */
    public static List<String> names(String kind) {
        List<String> out = new ArrayList<>();
        for (Preset preset : PRESETS.values()) {
            if (preset.kind().equals(kind)) {
                out.add(preset.name());
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** A preset by name, or {@code null}. */
    public static Preset get(String name) {
        return PRESETS.get(name);
    }

    /** The template the preset's build first used it on, or {@code null} (road presets, hand-registered ones). */
    public static String template(String name) {
        return TEMPLATE_OF.get(name);
    }

    /** All presets, in registration order. */
    public static List<Preset> all() {
        return List.copyOf(PRESETS.values());
    }
}
