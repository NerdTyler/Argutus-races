package com.argutus.races;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StatusParityTest {

    // ------------------------------------------------- full audit F-1 (1.4.9)
    //
    // /race status printed "Progeny turned: N" only inside its
    // sire != null block. The hub's Lineage item prints the count in
    // BOTH branches and /race info prints it sire-or-not, so the text
    // leg silently dropped the count for exactly the sire who has no
    // sire of their own: a Door-1 vampire (race selection writes no
    // lineage entry) who sired progeny via Door 2. The line set is
    // now built by RaceCommand.lineageStatusLines, which never gates
    // the progeny count on having a sire. Pinned here.

    @Test
    void progenyPrintsForASireWithNoSireOfTheirOwn() {
        // The F-1 case itself: sireOf == null, progeny > 0.
        assertEquals(List.of("Progeny turned: 3"),
                RaceCommand.lineageStatusLines(null, false, false, false, false, 3));
    }

    @Test
    void progenyPrintsAlongsideTheSireLine() {
        assertEquals(List.of("Lineage sire: Morvain", "Progeny turned: 0"),
                RaceCommand.lineageStatusLines("Morvain", false, false, false, false, 0));
    }

    @Test
    void sireSuffixesSurviveTheExtraction() {
        assertEquals(List.of("Lineage sire: Morvain (ACCIDENTAL)", "Progeny turned: 1"),
                RaceCommand.lineageStatusLines("Morvain", true, false, false, false, 1));
        assertEquals(List.of("Lineage sire: Morvain (RITUAL — self-turned, Door 4)",
                        "Progeny turned: 2"),
                RaceCommand.lineageStatusLines("Morvain", false, true, false, false, 2));
        assertEquals(List.of("Lineage sire: Morvain (cured once — provisional until confirmed, R49)",
                        "Progeny turned: 5"),
                RaceCommand.lineageStatusLines("Morvain", false, false, false, true, 5));
    }

    @Test
    void bestowedSuffixRendersBesideTheOthers() {
        // 1.4.15 (§F14): the BESTOWED marker rides the same lineage line.
        assertEquals(List.of("Lineage sire: Morvain (BESTOWED — temple rite)",
                        "Progeny turned: 4"),
                RaceCommand.lineageStatusLines("Morvain", false, false, true, false, 4));
    }
}
