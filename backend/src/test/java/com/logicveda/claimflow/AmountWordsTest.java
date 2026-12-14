package com.logicveda.claimflow;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AmountWordsTest {
    @Test void wholeThousands() { assertEquals("Rupees sixty thousand only", AmountWords.rupees(6_000_000)); }
    @Test void hyphenatedTens() { assertEquals("Rupees forty-six thousand two hundred sixty only", AmountWords.rupees(4_626_000)); }
    @Test void lakhsAndPaise() { assertEquals("Rupees one lakh twenty-three thousand four hundred fifty-six and seventy-eight paise only", AmountWords.rupees(12_345_678)); }
    @Test void croresAndZero() {
        assertEquals("Rupees two crore only", AmountWords.rupees(20_000_000_00L));
        assertEquals("Rupees zero only", AmountWords.rupees(0));
    }
    @Test void indianGrouping() { assertEquals("Rs. 3,00,000", PdfService.inr(30_000_000)); assertEquals("Rs. 1,23,456.78", PdfService.inr(12_345_678)); }
}
