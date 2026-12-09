package com.qccore.core.qc;

import com.qccore.core.plan.QcPlan;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Design the outer walls, don't just glaze them: use varied facade pieces per storey, along a run and at the
 * ends" (QC Style Rules, 2026-11-08). A building with one facade on every face gets a note, never a problem.
 * Ported from qckit's {@code test_templates.py} {@code FacadeVariety} (worldedit c708f09).
 */
class FacadeVarietyTest {

    /** A 3 x 1 hall on {@code storeys} layers with a road along the south, design options on top. */
    private static District.Result hall(int storeys, String... options) {
        QcPlan plan = DistrictTest.house("hall", 3, 1, storeys);
        for (int i = 0; i < options.length; i += 2) {
            plan.buildings().get("A").options.put(options[i], options[i + 1]);
        }
        District.Result result = District.build(plan);
        assertTrue(result.problems().isEmpty(), result.problems().toString());
        return result;
    }

    private static List<String> facadeNotes(District.Result result) {
        return result.notes().stream().filter(n -> n.contains("facade '")).toList();
    }

    @Test
    void oneFacadeEverywhereIsNoted() {
        List<String> notes = facadeNotes(hall(2, "facade", "arched"));
        assertEquals(1, notes.size(), notes.toString());
        assertTrue(notes.get(0).startsWith("building A: facade 'arched' on all "), notes.get(0));
    }

    @Test
    void theDesignScreenGetsOneBuildingsNotesWithoutTheirPrefix() {
        List<String> notes = List.of("building A: no door", "building AB: other", "road block at 1, 2, 3 gives way",
                "building A: facade 'x' on all 6 faces");
        assertEquals(List.of("no door", "facade 'x' on all 6 faces"), District.buildingNotes(notes, "A"));
        assertEquals(List.of(), District.buildingNotes(notes, null));
        List<String> own = District.buildingNotes(hall(2, "facade", "arched").notes(), "A");
        assertTrue(own.stream().anyMatch(n -> n.startsWith("facade 'arched' on all ")), own.toString());
    }

    @Test
    void aSingleStoreyRunOfThreeIsNotedToo() {
        assertEquals(1, facadeNotes(hall(1, "facade", "arched")).size());
    }

    @Test
    void variedFacadesAreNotNoted() {
        assertEquals(List.of(), facadeNotes(hall(2, "facade", "arched", "facade_ground", "arcade")));
        assertEquals(List.of(), facadeNotes(hall(1, "facade", "arched", "facade_end", "oculus")));
        assertEquals(List.of(), facadeNotes(hall(2, "facade", "arched|twin")));
    }
}
