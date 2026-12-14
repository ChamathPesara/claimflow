package com.logicveda.claimflow;

import com.lowagie.text.*;
import com.lowagie.text.pdf.*;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** The two printed documents, laid out as in AMT_document_formats.pdf. Amounts come only from the stored calculation. */
@Service
public class PdfService {
    private static final Font B = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9), N = FontFactory.getFont(FontFactory.HELVETICA, 9),
        H = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 13), S = FontFactory.getFont(FontFactory.HELVETICA, 8);
    private final JdbcTemplate jdbc;
    public PdfService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    static String group(long n) {
        String s = Long.toString(n);
        if (s.length() <= 3) return s;
        return s.substring(0, s.length() - 3).replaceAll("(\\d)(?=(\\d{2})+$)", "$1,") + "," + s.substring(s.length() - 3);
    }
    static String inr(long paise) { return "Rs. " + group(paise / 100) + (paise % 100 > 0 ? String.format(".%02d", paise % 100) : ""); }
    private static PdfPCell cell(String t, Font f, int align) {
        PdfPCell c = new PdfPCell(new Phrase(t == null ? "" : t, f)); c.setHorizontalAlignment(align); c.setPadding(4); c.setMinimumHeight(18); return c;
    }
    private static PdfPCell cell(String t, Font f) { return cell(t, f, Element.ALIGN_LEFT); }

    private void header(Document d, String org, String title) throws DocumentException {
        Paragraph p = new Paragraph(org.toUpperCase(), H); p.setAlignment(Element.ALIGN_CENTER); d.add(p);
        Paragraph a = new Paragraph("Registered Office: 4th Floor, Lakeview Towers, Begumpet, Hyderabad 500016 | Hospital helpline: 1800-XXX-XXXX\n"
            + "IRDAI TPA Licence No. XXX | CIN: UXXXXXTG20XXPTCXXXXXX", S);
        a.setAlignment(Element.ALIGN_CENTER); d.add(a);
        Paragraph t = new Paragraph("\n" + title + "\n\n", H); t.setAlignment(Element.ALIGN_CENTER); d.add(t);
    }
    private static String roomText(String type, BigDecimal v) {
        return switch (type == null ? "" : type) {
            case "AMOUNT" -> "Room rent up to " + inr(v.multiply(BigDecimal.valueOf(100)).longValue()) + " per day";
            case "PERCENT" -> "Room rent up to " + v.stripTrailingZeros().toPlainString() + "% of sum insured per day";
            case "SINGLE_AC" -> "Single AC room";
            default -> "No room rent limit";
        };
    }

    @Transactional
    public byte[] authorisation(long companyId, long claimId) {
        Map<String, Object> d = jdbc.queryForMap("""
            select c.claim_number,c.admission_date,c.held_paise,c.final_approved_paise,c.diagnosis,c.planned_treatment,
              m.member_id,m.name,m.relation,m.copay_pct,m.room_limit_type,m.room_limit_value,p.policy_no,h.name as hospital,o.name as org
            from claim c join member m on m.company_id=c.company_id and m.id=c.member_pk
            join policy p on p.company_id=m.company_id and p.id=m.policy_id
            join organisation o on o.company_id=c.company_id
            left join hospital h on h.company_id=c.company_id and h.id=c.hospital_id
            where c.company_id=? and c.id=?""", companyId, claimId);
        long held = ((Number) d.get("held_paise")).longValue();
        long amount = held > 0 ? held : d.get("final_approved_paise") == null ? 0 : ((Number) d.get("final_approved_paise")).longValue();
        if (amount <= 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "no approved amount yet");
        java.sql.Timestamp issued = jdbc.queryForObject(
            "update claim set letter_issued_at=coalesce(letter_issued_at, now()) where company_id=? and id=? returning letter_issued_at",
            java.sql.Timestamp.class, companyId, claimId);
        String when = issued.toInstant().atZone(ZoneId.of("Asia/Kolkata")).format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm"));
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Document doc = new Document(PageSize.A4, 40, 40, 40, 40);
            PdfWriter.getInstance(doc, out); doc.open();
            header(doc, (String) d.get("org"), "CASHLESS AUTHORISATION LETTER");
            PdfPTable top = new PdfPTable(2); top.setWidthPercentage(100);
            String[][] kv = {{"Claim No.:", (String) d.get("claim_number")}, {"Date and time of issue:", when},
                {"Member ID:", (String) d.get("member_id")}, {"Policy No.:", (String) d.get("policy_no")},
                {"Hospital:", (String) d.get("hospital")}, {"Date of admission:", d.get("admission_date").toString()}};
            for (String[] r : kv) { PdfPCell c = cell(r[0] + " " + (r[1] == null ? "" : r[1]), N); c.setBorder(Rectangle.NO_BORDER); top.addCell(c); }
            doc.add(top); doc.add(new Paragraph(" "));
            PdfPTable t = new PdfPTable(new float[]{1, 4, 8}); t.setWidthPercentage(100);
            for (String h : new String[]{"Sr.", "Particulars", "Details"}) t.addCell(cell(h, B));
            String diag = String.join(" / ", Arrays.stream(new String[]{(String) d.get("diagnosis"), (String) d.get("planned_treatment")})
                .filter(x -> x != null && !x.isBlank()).toList());
            String[][] rows = {{"Patient name and relation", d.get("name") + " (" + d.get("relation") + ")"}, {"Diagnosis and planned treatment", diag},
                {"Room category eligible", roomText((String) d.get("room_limit_type"), (BigDecimal) d.get("room_limit_value"))},
                {"Amount authorised (Rs.)", group(amount / 100) + (amount % 100 > 0 ? String.format(".%02d", amount % 100) : "") + " (" + AmountWords.rupees(amount) + ")"},
                {"Co-pay applicable", d.get("copay_pct") + "%"}};
            for (int i = 1; i <= 13; i++) {   // rows 6 to 13 stay empty: the client has not said what goes in them
                t.addCell(cell(String.valueOf(i), N)); t.addCell(cell(i <= 5 ? rows[i - 1][0] : "", N)); t.addCell(cell(i <= 5 ? rows[i - 1][1] : "", N));
            }
            doc.add(t);
            doc.add(new Paragraph("\n\nProcessed by Medical Officer (name and regn. no.) ______________________        For " + d.get("org") + "\n\n", N));
            doc.add(new Paragraph("This authorisation is subject to the final bill and the terms of the policy. Non-payable items are to be collected from the patient.", S));
            doc.close();
            return out.toByteArray();
        } catch (DocumentException e) { throw new IllegalStateException(e); }
    }

    public byte[] billSheet(long companyId, long claimId) {
        List<Map<String, Object>> bl = jdbc.queryForList("select * from bill where company_id=? and claim_id=? order by version desc limit 1", companyId, claimId);
        if (bl.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "no bill has been entered");
        Map<String, Object> b = bl.get(0);
        Map<String, Object> c = jdbc.queryForMap("select c.claim_number,o.name as org from claim c join organisation o on o.company_id=c.company_id where c.company_id=? and c.id=?", companyId, claimId);
        List<Map<String, Object>> lines = jdbc.queryForList("select * from bill_line where company_id=? and bill_id=? order by line_no", companyId, b.get("id"));
        long copay = ((Number) b.get("copay_paise")).longValue(), fin = ((Number) b.get("final_paise")).longValue(), pat = ((Number) b.get("patient_paise")).longValue();
        String prop = b.get("proportion_num") == null ? "Not applied"
            : new BigDecimal(b.get("proportion_num").toString()).divide(new BigDecimal(b.get("proportion_den").toString()), 4, RoundingMode.HALF_UP).toPlainString();
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Document doc = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(doc, out); doc.open();
            header(doc, (String) c.get("org"), "FINAL BILL PROCESSING SHEET");
            PdfPTable top = new PdfPTable(2); top.setWidthPercentage(100);
            String[] kv = {"Claim No.: " + c.get("claim_number"), "Hospital bill no.: ______________",
                "Room rent limit per day: " + (b.get("room_limit_per_day_paise") == null ? "No limit" : inr(((Number) b.get("room_limit_per_day_paise")).longValue())),
                "Room rent charged per day: " + (b.get("room_charged_per_day_paise") == null || ((Number) b.get("room_charged_per_day_paise")).longValue() == 0 ? "-" : inr(((Number) b.get("room_charged_per_day_paise")).longValue())),
                "Days: " + (b.get("room_days") == null ? "-" : b.get("room_days")), "Proportion applied: " + prop};
            for (String s : kv) { PdfPCell k = cell(s, N); k.setBorder(Rectangle.NO_BORDER); top.addCell(k); }
            doc.add(top); doc.add(new Paragraph(" "));
            PdfPTable t = new PdfPTable(new float[]{0.7f, 3.2f, 2.2f, 1.7f, 1.7f, 2.2f, 1.8f}); t.setWidthPercentage(100);
            for (String h : new String[]{"Sr.", "Item", "Category", "Billed (Rs.)", "Deducted (Rs.)", "Reason", "Admissible (Rs.)"}) t.addCell(cell(h, B));
            for (int i = 1; i <= Math.max(13, lines.size()); i++) {
                Map<String, Object> l = i <= lines.size() ? lines.get(i - 1) : null;
                t.addCell(cell(String.valueOf(i), N));
                t.addCell(cell(l == null ? "" : (String) l.get("description"), N)); t.addCell(cell(l == null ? "" : (String) l.get("category"), N));
                t.addCell(cell(l == null ? "" : inr(((Number) l.get("billed_paise")).longValue()).substring(4), N, Element.ALIGN_RIGHT));
                t.addCell(cell(l == null ? "" : inr(((Number) l.get("deducted_paise")).longValue()).substring(4), N, Element.ALIGN_RIGHT));
                t.addCell(cell(l == null ? "" : (String) l.get("reason"), N));
                t.addCell(cell(l == null ? "" : inr(((Number) l.get("admissible_paise")).longValue()).substring(4), N, Element.ALIGN_RIGHT));
            }
            for (String x : new String[]{"", "Total", "", inr(((Number) b.get("billed_paise")).longValue()).substring(4), inr(((Number) b.get("deducted_paise")).longValue()).substring(4), "", inr(((Number) b.get("admissible_paise")).longValue()).substring(4)})
                t.addCell(cell(x, B, x.matches("[\\d,.]+") ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT));
            doc.add(t);
            doc.add(new Paragraph("\nLess: co-pay (" + b.get("copay_pct") + "%): " + inr(copay), N));
            doc.add(new Paragraph("Final approved amount: " + inr(fin) + "  (" + AmountWords.rupees(fin) + ")", B));
            doc.add(new Paragraph("Amount to be collected from the patient: " + inr(pat) + "  (" + AmountWords.rupees(pat) + ")", B));
            doc.add(new Paragraph("\n\nProcessed by Medical Officer ______________________      Senior Medical Officer (above limit) ______________________", N));
            doc.close();
            return out.toByteArray();
        } catch (DocumentException e) { throw new IllegalStateException(e); }
    }
}
