package com.logicveda.claimflow;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Pure bill calculation, no database. Money is whole paise throughout.
 * Rounding rule, written once: a proportionate line is rounded to the nearest paise (half up);
 * co-pay is rounded to the nearest rupee (half up), as business rule 4 says.
 * Order: non-payables first, then the room rent excess, then proportion, then co-pay, then the balance cap.
 */
final class BillCalculator {
    private BillCalculator() {}
    static final Set<String> CATEGORIES = Set.of("ROOM", "ICU", "PROFESSIONAL_FEES", "INVESTIGATIONS", "PHARMACY", "CONSUMABLES", "OTHER");
    /** Reduced in proportion. Pharmacy, consumables, investigations and implants never are (BRD 11.3 and client answers). */
    static final Set<String> ASSOCIATED = Set.of("ICU", "PROFESSIONAL_FEES", "OTHER");

    record In(String category, String description, long billed, boolean implant, boolean nonPayable, int days, long rate) {}
    record LineOut(int no, String category, String description, boolean implant, long billed, long deducted, String reason, long admissible) {}
    record Out(List<LineOut> lines, long billed, long deducted, long admissible, int copayPct, long copay,
               long finalPaise, boolean capped, long patient, Long limitPerDay, long chargedPerDay, int days,
               Long propNum, Long propDen) {}

    static Out calc(boolean proportionate, Long limitPerDay, List<In> lines, int copayPct, long availablePaise) {
        long num = 0, den = 0, charged = 0; int days = 0; boolean prop = false;
        for (In l : lines) if (l.category().equals("ROOM")) {
            charged = l.rate(); days = l.days();
            if (!l.nonPayable() && limitPerDay != null && l.rate() > limitPerDay) { prop = true; num = limitPerDay; den = l.rate(); }
        }
        List<LineOut> out = new ArrayList<>();
        long billed = 0, adm = 0; int no = 1;
        for (In l : lines) {
            long a = l.billed(); String reason = "";
            if (l.nonPayable()) { a = 0; reason = "Non-payable"; }
            else if (l.category().equals("ROOM") && prop) { a = limitPerDay * l.days(); reason = "Above limit"; }
            else if (proportionate && prop && !l.implant() && ASSOCIATED.contains(l.category())) {
                a = BigDecimal.valueOf(l.billed()).multiply(BigDecimal.valueOf(num))
                    .divide(BigDecimal.valueOf(den), 0, RoundingMode.HALF_UP).longValue();
                if (a < l.billed()) reason = "Proportionate";
            }
            out.add(new LineOut(no++, l.category(), l.description(), l.implant(), l.billed(), l.billed() - a, reason, a));
            billed += l.billed(); adm += a;
        }
        long copay = BigDecimal.valueOf(adm).multiply(BigDecimal.valueOf(copayPct))
            .divide(BigDecimal.valueOf(10000), 0, RoundingMode.HALF_UP).longValue() * 100;
        long fin = adm - copay;
        boolean capped = fin > availablePaise;
        if (capped) fin = Math.max(availablePaise, 0);
        return new Out(out, billed, billed - adm, adm, copayPct, copay, fin, capped, billed - fin,
            limitPerDay, charged, days, prop ? num : null, prop ? den : null);
    }
}
