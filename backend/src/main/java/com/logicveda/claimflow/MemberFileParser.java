package com.logicveda.claimflow;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.regex.*;

/** Cleaning rules for the member file. Spelling and format changes are routine; data changes are noted. */
final class MemberFileParser {
    private MemberFileParser() {}
    private static final Pattern ISO = Pattern.compile("(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})");
    private static final Pattern DMY = Pattern.compile("(\\d{1,2})[-/](\\d{1,2})[-/](\\d{2}|\\d{4})");
    private static final Pattern DMON = Pattern.compile("(\\d{1,2})-([A-Za-z]{3})-(\\d{2}|\\d{4})");
    private static final Pattern MONEY = Pattern.compile("[A-Z.\\s]*?([\\d,]+(?:\\.\\d+)?)\\s*(L|LAC|LAKH|LAKHS)?\\s*");
    private static final String MONTHS = "JANFEBMARAPRMAYJUNJULAUGSEPOCTNOVDEC";

    static final LocalDate AS_OF = LocalDate.of(2026, 11, 17); // file date, so reports do not change with the clock

    static String t(String s) { return s == null ? "" : s.trim(); }

    static LocalDate date(String s, boolean dob) {
        s = t(s);
        if (s.isEmpty()) return null;
        try {
            Matcher m = ISO.matcher(s);
            if (m.matches()) return LocalDate.of(i(m, 1), i(m, 2), i(m, 3));
            m = DMY.matcher(s);   // assumed day first: DD-MM-YYYY
            if (m.matches()) return LocalDate.of(year(m.group(3), dob), i(m, 2), i(m, 1));
            m = DMON.matcher(s);
            if (m.matches()) {
                int idx = MONTHS.indexOf(m.group(2).toUpperCase());
                if (idx < 0 || idx % 3 != 0) return null;
                return LocalDate.of(year(m.group(3), dob), idx / 3 + 1, i(m, 1));
            }
        } catch (DateTimeException e) { return null; }
        return null;
    }
    private static int i(Matcher m, int g) { return Integer.parseInt(m.group(g)); }
    private static int year(String y, boolean dob) {
        int v = Integer.parseInt(y);
        if (y.length() == 4) return v;
        return dob ? (v <= 26 ? 2000 + v : 1900 + v) : 2000 + v;
    }

    /** Returns paise, or null if unreadable. Sets lakh[0] when "3 L" style text was read. */
    static Long paise(String s, boolean[] lakh) {
        Matcher m = MONEY.matcher(t(s).toUpperCase());
        if (!m.matches()) return null;
        BigDecimal v = new BigDecimal(m.group(1).replace(",", ""));
        if (m.group(2) != null) { v = v.multiply(BigDecimal.valueOf(100000)); lakh[0] = true; }
        return v.multiply(BigDecimal.valueOf(100)).longValue();
    }

    static String relation(String s) {
        String u = t(s).toUpperCase();
        if (u.equals("SELF") || u.equals("EMP") || u.equals("EMPLOYEE")) return "SELF";
        if (u.equals("SPOUSE") || u.equals("WIFE") || u.equals("HUSBAND")) return "SPOUSE";
        if (u.startsWith("CHILD") || u.equals("DEPENDENT CHILD") || u.equals("SON") || u.equals("DAUGHTER")) return "CHILD";
        if (u.equals("FATHER") || u.equals("MOTHER")) return u;
        return null;
    }

    static String insurer(String s) {
        String u = t(s).toUpperCase();
        if (u.contains("SAHARA")) return "Sahara Health Insurance";
        if (u.contains("BHARAT") || u.equals("BUA")) return "Bharat United Assurance";
        return null;
    }

    static String corporateKey(String s) {
        return t(s).toUpperCase().replaceAll("[.,]", " ").replaceAll("\\b(PVT|PRIVATE|LTD|LIMITED)\\b", " ")
            .replaceAll("\\s+", " ").trim();
    }

    static MemberRow parse(int rowNo, Map<String, String> r) {
        MemberRow w = new MemberRow();
        w.rowNo = rowNo;
        w.raw = String.join("|", r.values());
        w.memberId = t(r.get("MEMBER_ID"));
        w.policyNo = t(r.get("POLICY_NO"));
        if (w.memberId.isEmpty()) return w.fail("member id is blank");
        if (w.policyNo.isEmpty()) return w.fail("policy number is blank");
        w.insurer = insurer(r.get("INSURER"));
        if (w.insurer == null) return w.fail("insurer not recognised");
        w.insurerRaw = t(r.get("INSURER"));
        if (!w.insurerRaw.equals(w.insurer)) w.notes.add("insurer name standardised");
        w.corporate = t(r.get("CORPORATE"));
        w.corporateKey = corporateKey(w.corporate);
        w.name = t(r.get("MEMBER_NAME"));
        if (w.name.isEmpty()) return w.fail("member name is blank");
        w.mobile = t(r.get("MOBILE")).replaceAll("\\D", "");
        w.relation = relation(r.get("RELATION"));
        if (w.relation == null) return w.fail("relation not recognised");
        if (!t(r.get("RELATION")).equalsIgnoreCase(w.relation)) w.notes.add("relation word standardised");

        String d = t(r.get("DOB"));
        if (d.matches("\\d{4}")) return w.fail("birth year only; date of birth incomplete");
        if (!d.isEmpty()) {
            w.dob = date(d, true);
            if (w.dob == null) w.notes.add("date of birth unreadable; left blank");
            else if (d.matches("\\d{1,2}[-/]([A-Za-z]{3}|\\d{1,2})[-/]\\d{2}"))
                w.notes.add("two-digit birth year read as " + w.dob.getYear());
        }
        if (w.dob != null && w.dob.isAfter(AS_OF)) {
            w.dob = null; w.notes.add("date of birth in the future; left blank");
        }

        boolean[] lakh = {false};
        w.siPaise = paise(r.get("SUM_INSURED"), lakh);
        if (w.siPaise == null || w.siPaise <= 0) return w.fail("sum insured unreadable");
        if (lakh[0]) w.notes.add("sum insured read as lakh");
        String si = t(r.get("SUM_INSURED"));
        if (!si.isEmpty() && !Character.isDigit(si.charAt(0))) w.notes.add("currency prefix removed");

        w.start = date(r.get("START_DT"), false);
        w.end = date(r.get("END_DT"), false);
        if (w.start == null || w.end == null) return w.fail("cover start or end date unreadable");
        if (w.end.isBefore(w.start)) return w.fail("cover end date is before start date");

        try { w.copay = Integer.parseInt(t(r.get("COPAY"))); }
        catch (NumberFormatException e) { return w.fail("co-pay unreadable"); }
        if (w.copay < 0 || w.copay > 100) return w.fail("co-pay out of range");

        String rl = t(r.get("ROOM_LIMIT")).toUpperCase();   // blank stays UNSPECIFIED (open question 7)
        if (rl.isEmpty()) w.roomType = "UNSPECIFIED";
        else if (rl.equals("NO LIMIT")) w.roomType = "NO_LIMIT";
        else if (rl.equals("SINGLE AC")) w.roomType = "SINGLE_AC";
        else if (rl.matches("\\d+(\\.\\d+)?%")) { w.roomType = "PERCENT"; w.roomValue = new BigDecimal(rl.replace("%", "")); }
        else if (rl.matches("[\\d,]+(\\.\\d+)?")) { w.roomType = "AMOUNT"; w.roomValue = new BigDecimal(rl.replace(",", "")); }
        else return w.fail("room limit not recognised");

        String emp = t(r.get("EMP_NO"));
        if (emp.isEmpty()) return w.fail("no employee number");
        w.empRaw = emp;   // report and member keep the number as written; family key ignores E / EMP prefix
        w.familyKey = emp.toUpperCase().replaceFirst("^(EMP|E)(?=\\d)", "");
        return w;
    }
}
