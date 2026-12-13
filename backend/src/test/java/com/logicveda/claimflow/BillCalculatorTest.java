package com.logicveda.claimflow;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class BillCalculatorTest {
    static List<BillCalculator.In> sample() {   // the client's sample sheet, in paise
        return List.of(
            new BillCalculator.In("ROOM", "Room rent", 2_000_000, false, false, 4, 500_000),
            new BillCalculator.In("PROFESSIONAL_FEES", "Surgeon fee", 4_500_000, false, false, 0, 0),
            new BillCalculator.In("CONSUMABLES", "Gloves, masks", 185_000, false, true, 0, 0),
            new BillCalculator.In("PHARMACY", "Medicines", 1_240_000, false, false, 0, 0));
    }

    @Test
    void sampleSheetProportionate() {
        var o = BillCalculator.calc(true, 300_000L, sample(), 10, Long.MAX_VALUE);
        assertEquals(7_925_000, o.billed());
        assertEquals(2_785_000, o.deducted());
        assertEquals(5_140_000, o.admissible());
        assertEquals(514_000, o.copay());
        assertEquals(4_626_000, o.finalPaise());
        assertEquals(3_299_000, o.patient());
        assertEquals(1_200_000, o.lines().get(0).admissible());
        assertEquals(2_700_000, o.lines().get(1).admissible());
    }

    @Test
    void newWordingDeductsOnlyRoomDifference() {
        var o = BillCalculator.calc(false, 300_000L, sample(), 10, Long.MAX_VALUE);
        assertEquals(6_940_000, o.admissible());
        assertEquals(6_246_000, o.finalPaise());
        assertEquals(1_679_000, o.patient());
    }

    @Test
    void noLimitMeansNoReduction() {
        var o = BillCalculator.calc(true, null, sample(), 0, Long.MAX_VALUE);
        assertEquals(7_925_000 - 185_000, o.admissible());
    }

    @Test
    void implantsAndInvestigationsAreNeverReduced() {
        var lines = List.of(
            new BillCalculator.In("ROOM", "Room", 1_000_000, false, false, 2, 500_000),
            new BillCalculator.In("OTHER", "Implant", 1_000_000, true, false, 0, 0),
            new BillCalculator.In("INVESTIGATIONS", "Scan", 1_000_000, false, false, 0, 0),
            new BillCalculator.In("ICU", "ICU", 1_000_000, false, false, 0, 0));
        var o = BillCalculator.calc(true, 250_000L, lines, 0, Long.MAX_VALUE);
        assertEquals(1_000_000, o.lines().get(1).admissible());
        assertEquals(1_000_000, o.lines().get(2).admissible());
        assertEquals(500_000, o.lines().get(3).admissible());   // ICU reduced by 250000/500000
    }

    @Test
    void copayRoundsToNearestRupeeAndBalanceCaps() {
        var lines = List.of(new BillCalculator.In("OTHER", "Item", 10_050, false, false, 0, 0)); // Rs. 100.50
        var o = BillCalculator.calc(true, null, lines, 10, Long.MAX_VALUE);
        assertEquals(1_000, o.copay());               // 10.05 rupees rounds to Rs. 10
        var capped = BillCalculator.calc(true, null, lines, 10, 5_000);
        assertTrue(capped.capped());
        assertEquals(5_000, capped.finalPaise());
        assertEquals(10_050 - 5_000, capped.patient());
    }
}
