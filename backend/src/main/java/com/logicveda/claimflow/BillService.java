package com.logicveda.claimflow;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BillService {
    record LineIn(String category, String description, Long billedPaise, boolean implant, Integer days, Long ratePaise) {}
    record BillIn(List<LineIn> lines, Boolean roomWithinCategory, Long singleAcRatePaise) {}

    private final JdbcTemplate jdbc;
    public BillService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }
    static String key(String s) { return s == null ? "" : s.trim().toLowerCase().replaceAll("\\s+", " "); }

    @Transactional
    public Map<String, Object> enter(AppUser u, long claimId, BillIn in) {
        if (!Set.of("DESK_EXECUTIVE", "MEDICAL_OFFICER", "SENIOR_MEDICAL_OFFICER").contains(u.role()))
            throw err(HttpStatus.FORBIDDEN, "your role cannot enter a bill");
        List<Map<String, Object>> rows = jdbc.queryForList("""
            select c.stage,c.branch_id,c.insurer_id,c.admission_date,c.held_paise,
                   m.copay_pct,m.room_limit_type,m.room_limit_value,
                   f.sum_insured_paise,f.balance_paise,f.held_paise as fam_held
            from claim c join member m on m.company_id=c.company_id and m.id=c.member_pk
            join member_family f on f.company_id=m.company_id and f.id=m.family_id
            where c.company_id=? and c.id=? for update of c""", u.companyId(), claimId);
        if (rows.isEmpty() || !u.branchIds().contains(((Number) rows.get(0).get("branch_id")).longValue()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Map<String, Object> c = rows.get(0);
        if (!"FINAL_BILL_RECEIVED".equals(c.get("stage")))
            throw err(HttpStatus.CONFLICT, "a bill is entered when the claim is in FINAL_BILL_RECEIVED");
        if (in == null || in.lines() == null || in.lines().isEmpty()) throw err(HttpStatus.BAD_REQUEST, "no bill lines");

        Set<String> nonPay = new HashSet<>(jdbc.queryForList(
            "select name_key from non_payable_item where company_id=?", String.class, u.companyId()));
        List<BillCalculator.In> lines = new ArrayList<>();
        int rooms = 0;
        for (LineIn l : in.lines()) {
            if (l.category() == null || !BillCalculator.CATEGORIES.contains(l.category()) || l.description() == null || l.description().isBlank())
                throw err(HttpStatus.BAD_REQUEST, "each line needs a known category and a description");
            long billed; int days = 0; long rate = 0;
            if (l.category().equals("ROOM")) {
                if (++rooms > 1) throw err(HttpStatus.BAD_REQUEST, "only one room line is supported");
                if (l.days() == null || l.days() <= 0 || l.ratePaise() == null || l.ratePaise() <= 0)
                    throw err(HttpStatus.BAD_REQUEST, "a room line needs days and a rate per day");
                days = l.days(); rate = l.ratePaise(); billed = days * rate;
            } else {
                if (l.billedPaise() == null || l.billedPaise() <= 0) throw err(HttpStatus.BAD_REQUEST, "each line needs an amount above zero");
                billed = l.billedPaise();
            }
            lines.add(new BillCalculator.In(l.category(), l.description().trim(), billed, l.implant(),
                nonPay.contains(key(l.description())), days, rate));
        }

        // Room limit per day for this member
        String type = (String) c.get("room_limit_type");
        BigDecimal val = (BigDecimal) c.get("room_limit_value");
        Long limit = null;
        switch (type) {
            case "AMOUNT" -> limit = val.multiply(BigDecimal.valueOf(100)).setScale(0, RoundingMode.HALF_UP).longValue();
            case "PERCENT" -> limit = BigDecimal.valueOf(((Number) c.get("sum_insured_paise")).longValue())
                .multiply(val).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValue();
            case "SINGLE_AC" -> {
                if (in.roomWithinCategory() == null) throw err(HttpStatus.BAD_REQUEST, "say whether the room taken was within the single AC category");
                if (!in.roomWithinCategory()) {
                    if (in.singleAcRatePaise() == null || in.singleAcRatePaise() <= 0)
                        throw err(HttpStatus.BAD_REQUEST, "enter the single AC rate");
                    limit = in.singleAcRatePaise();
                }
            }
            default -> limit = null;   // NO_LIMIT, and blank (client: blank means no limit)
        }
        List<String> rules = jdbc.queryForList("""
            select rule from room_rule where company_id=? and insurer_id=? and ? >= effective_from
              and (effective_to is null or ? <= effective_to) order by effective_from desc limit 1""",
            String.class, u.companyId(), c.get("insurer_id"), c.get("admission_date"), c.get("admission_date"));
        String rule = rules.isEmpty() ? "PROPORTIONATE" : rules.get(0);

        long available = ((Number) c.get("balance_paise")).longValue() - ((Number) c.get("fam_held")).longValue()
            + ((Number) c.get("held_paise")).longValue();
        BillCalculator.Out o = BillCalculator.calc(rule.equals("PROPORTIONATE"), limit, lines,
            ((Number) c.get("copay_pct")).intValue(), available);

        int version = jdbc.queryForObject("select coalesce(max(version),0)+1 from bill where company_id=? and claim_id=?",
            Integer.class, u.companyId(), claimId);
        long billId = jdbc.queryForObject("""
            insert into bill(company_id,claim_id,version,room_rule,room_days,room_charged_per_day_paise,room_limit_per_day_paise,
              proportion_num,proportion_den,billed_paise,deducted_paise,admissible_paise,copay_pct,copay_paise,final_paise,
              capped,patient_paise,entered_by) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id""", Long.class,
            u.companyId(), claimId, version, rule, o.days(), o.chargedPerDay(), o.limitPerDay(), o.propNum(), o.propDen(),
            o.billed(), o.deducted(), o.admissible(), o.copayPct(), o.copay(), o.finalPaise(), o.capped(), o.patient(), u.id());
        for (BillCalculator.LineOut l : o.lines())
            jdbc.update("""
                insert into bill_line(company_id,bill_id,line_no,category,description,implant,billed_paise,deducted_paise,reason,admissible_paise)
                values(?,?,?,?,?,?,?,?,?,?)""", u.companyId(), billId, l.no(), l.category(), l.description(), l.implant(),
                l.billed(), l.deducted(), l.reason(), l.admissible());
        return view(u.companyId(), claimId, billId);
    }

    public Map<String, Object> view(long companyId, long claimId, long billId) {
        Map<String, Object> b = new LinkedHashMap<>(jdbc.queryForMap("select * from bill where company_id=? and id=?", companyId, billId));
        b.put("lines", jdbc.queryForList("""
            select line_no,category,description,implant,billed_paise,deducted_paise,reason,admissible_paise
            from bill_line where company_id=? and bill_id=? order by line_no""", companyId, billId));
        return b;
    }

    /** Final approval: the held amount is replaced by the final amount, which is taken off the balance (R26). */
    @Transactional
    public Map<String, Object> finalApprove(AppUser u, long claimId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            select c.stage,c.branch_id,c.held_paise,m.family_id from claim c
            join member m on m.company_id=c.company_id and m.id=c.member_pk
            where c.company_id=? and c.id=? for update of c""", u.companyId(), claimId);
        if (rows.isEmpty() || !u.branchIds().contains(((Number) rows.get(0).get("branch_id")).longValue()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Map<String, Object> c = rows.get(0);
        if (!"FINAL_BILL_RECEIVED".equals(c.get("stage"))) throw err(HttpStatus.CONFLICT, "claim is not in FINAL_BILL_RECEIVED");
        boolean senior = u.role().equals("SENIOR_MEDICAL_OFFICER");
        if (!senior && !u.role().equals("MEDICAL_OFFICER")) throw err(HttpStatus.FORBIDDEN, "your role cannot give final approval");
        List<Long> latest = jdbc.queryForList(
            "select final_paise from bill where company_id=? and claim_id=? order by version desc limit 1", Long.class, u.companyId(), claimId);
        if (latest.isEmpty()) throw err(HttpStatus.CONFLICT, "no bill has been entered");
        long fin = latest.get(0), held = ((Number) c.get("held_paise")).longValue();
        if (fin > ApprovalService.SENIOR_THRESHOLD_PAISE && !senior)
            throw err(HttpStatus.FORBIDDEN, "a total above Rs. 2,00,000 needs a senior medical officer");
        long family = ((Number) c.get("family_id")).longValue();
        Map<String, Object> f = jdbc.queryForMap(
            "select balance_paise,held_paise from member_family where company_id=? and id=? for update", u.companyId(), family);
        long balance = ((Number) f.get("balance_paise")).longValue(), famHeld = ((Number) f.get("held_paise")).longValue();
        if (fin > balance - (famHeld - held))
            throw err(HttpStatus.CONFLICT, "the balance has changed since the bill was entered; enter the bill again");
        jdbc.update("update member_family set held_paise=held_paise-?, balance_paise=balance_paise-? where company_id=? and id=?",
            held, fin, u.companyId(), family);
        jdbc.update("""
            update claim set stage='FINALLY_APPROVED', held_paise=0, final_approved_paise=?, version=version+1
            where company_id=? and id=?""", fin, u.companyId(), claimId);
        jdbc.update("""
            insert into claim_stage_history(company_id,claim_id,from_stage,to_stage,changed_by,branch_id,reason)
            values(?,?,'FINAL_BILL_RECEIVED','FINALLY_APPROVED',?,?,?)""", u.companyId(), claimId, u.id(),
            ((Number) c.get("branch_id")).longValue(), "final approval " + fin + " paise");
        return Map.of("id", claimId, "stage", "FINALLY_APPROVED", "finalApprovedPaise", fin);
    }
}
