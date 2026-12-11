package com.qccore.core.qc;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.qccore.core.nbt.PlanJson;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * qckit and this port build the same blocks from the same plan (review #130). The fixtures in
 * {@code resources/qcparity} are written by worldedit's {@code quarterchunk/qcparity.py}: sample plans
 * built by qckit, the reference, each as its plan file and the blocks qckit placed. Each one is built
 * here and compared block for block, so a QC rule that drifts between the two copies fails the build.
 * After a qckit rule change: re-run that script, then port the rule until this passes.
 */
class QcParityTest {

    @TestFactory
    Stream<DynamicTest> everySampleBuildsWhatQckitBuilt() throws IOException {
        Path dir = dir();
        List<Path> plans;
        try (Stream<Path> files = Files.list(dir)) {
            plans = files.filter(p -> p.getFileName().toString().endsWith(".qcplan.json")).sorted().toList();
        }
        assertFalse(plans.isEmpty(), "no parity samples in " + dir);
        return plans.stream().map(plan -> DynamicTest.dynamicTest(plan.getFileName().toString(), () -> compare(plan)));
    }

    private static void compare(Path planFile) throws IOException {
        String name = planFile.getFileName().toString().replace(".qcplan.json", "");
        PlanJson.Read read = PlanJson.read(Files.readString(planFile));
        assertTrue(read.unsupported().isEmpty(), name + ": a parity sample carries over whole");
        District.Result result = District.build(read.plan());
        assertTrue(result.problems().isEmpty(), name + ": " + result.problems());
        Map<String, String> want = expected(planFile.resolveSibling(name + ".blocks.json.gz"));
        Map<String, String> got = new TreeMap<>();
        for (Map.Entry<BlockPos, String> e : result.blocks().entrySet()) {
            got.put(e.getKey().getX() + "," + e.getKey().getY() + "," + e.getKey().getZ(), e.getValue());
        }
        List<String> diffs = new ArrayList<>();
        TreeSet<String> all = new TreeSet<>(want.keySet());
        all.addAll(got.keySet());
        int missing = 0;
        int extra = 0;
        int other = 0;
        for (String pos : all) {
            String w = want.get(pos);
            String g = got.get(pos);
            if (w == null) {
                extra++;
            } else if (g == null) {
                missing++;
            } else if (!w.equals(g)) {
                other++;
            } else {
                continue;
            }
            if (diffs.size() < 12) {
                diffs.add(pos + " qckit " + w + " | port " + g);
            }
        }
        if (missing + extra + other > 0) {
            fail(name + ": " + (missing + extra + other) + " of " + want.size() + " blocks differ (port lacks " + missing
                    + ", adds " + extra + ", differs at " + other + ")\n  " + String.join("\n  ", diffs));
        }
    }

    private static Map<String, String> expected(Path file) throws IOException {
        try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
            JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            Map<String, String> out = new TreeMap<>();
            o.entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsString()));
            return out;
        }
    }

    private static Path dir() {
        URL url = QcParityTest.class.getClassLoader().getResource("qcparity");
        if (url == null) {
            throw new UncheckedIOException(new IOException("test resource folder qcparity is missing"));
        }
        try {
            return Path.of(url.toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}
