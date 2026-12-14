package com.logicveda.claimflow;

import java.util.*;

/** Amounts in words, Indian system (thousand, lakh, crore), for the printed documents. */
final class AmountWords {
    private AmountWords() {}
    private static final String[] ONES = {"", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven",
        "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
    private static final String[] TENS = {"", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};

    private static String below100(int n) {
        if (n < 20) return ONES[n];
        return TENS[n / 10] + (n % 10 > 0 ? "-" + ONES[n % 10] : "");
    }

    static String words(long n) {
        if (n == 0) return "zero";
        List<String> p = new ArrayList<>();
        long cr = n / 10_000_000; n %= 10_000_000;
        long lk = n / 100_000; n %= 100_000;
        long th = n / 1000; n %= 1000;
        long hu = n / 100; int rest = (int) (n % 100);
        if (cr > 0) p.add(words(cr) + " crore");
        if (lk > 0) p.add(below100((int) lk) + " lakh");
        if (th > 0) p.add(below100((int) th) + " thousand");
        if (hu > 0) p.add(ONES[(int) hu] + " hundred");
        if (rest > 0) p.add(below100(rest));
        return String.join(" ", p);
    }

    static String rupees(long paise) {
        long r = paise / 100, ps = paise % 100;
        return "Rupees " + words(r) + (ps > 0 ? " and " + words(ps) + " paise" : "") + " only";
    }
}
