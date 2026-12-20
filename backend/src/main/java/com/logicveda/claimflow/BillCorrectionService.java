package com.logicveda.claimflow;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Re-applies the room-rent rule that now applies (insurer and admission date) to a bill entered under another rule.
 * Only the rule changes: the stored lines, non-payable decisions, room limit and co-pay of the earlier version are reused.
 */
@Service
public class BillCorrectionService {
    private final JdbcTemplate jdbc;
    private final BillService bills;
    public BillCorrectionService(JdbcTemplate jdbc, BillService bills) { this.jdbc = jdbc; this.bills = bills; }
    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }

    /** Claims whose latest bill used a different rule from the one that now applies. */
    public List<Map<String, Object>> affected(AppUser u) {
        if (!Set.of("ADMIN", "MEDICAL_OFFICER", "SENIOR_MEDICAL_OFFICER").contains(u.role()))
            throw err(HttpStatus.FORBIDDEN, "your role cannot see bill corrections");
        return jdbc.queryForList("""
            select c.id,c.claim_number,c.stage,c.admission_date,i.name as insurer,b.version,b.room_rule as used_rule,
                   coalesce(r.rule,'PROPORTIONATE') as should_be,b.final_paise
            from claim c join insurer i on i.company_id=c.company_id and i.id=c.insurer_id
            join lateral (select version,room_rule,final_paise from bill where company_id=c.company_id and claim_id=c.id
                          order by version desc limit 1) b on true
            left join lateral (select rule from room_rule where company_id=c.company_id and insurer_id=c.insurer_id
                          and c.admission_date >= effective_from and (effective_to is null or c.admission_date <= effective_to)
                          order by effective_from desc limit 1) r on true
            where c.company_id=? and c.stage in ('FINAL_BILL_RECEIVED','FINALLY_APPROVED','CLOSED')
              and b.room_rule <> coalesce(r.rule,'PROPORTIONATE')
            order by c.admission_date, c.id limit 500""", u.companyId());
    }

    @Transactional
    public Map<String, Object> recalculate(AppUser u, long claimId, String reason, boolean preview) {
        boolean senior = u.role().equals("SENIOR_MEDICAL_OFFICER");
        if (!senior && !u.role().equals("MEDICAL_OFFICER")) throw err(HttpStatus.FORBIDDEN, "your role cannot recalculate a bill");
        if (!preview && (reason == null || reason.isBlank())) throw err(HttpStatus.BAD_REQUEST, "a reason is required");
        List<Map<String, Object>> rows = jdbc.queryForList("""
            select c.stage,c.branch_id,c.insurer_id,c.admission_date,c.held_paise,c.final_approved_paise,m.family_id
            from claim c join member m on m.company_id=c.company_id and m.id=c.member_pk
            where c.company_id=? and c.id=? for update of c""", u.companyId(), claimId);
        if (rows.isEmpty() || !u.branchIds().contains(((Number) rows.get(0).get("branch_id")).longValue()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Map<String, Object> c = rows.get(0);
        String stage = (String) c.get("stage");
        boolean finalised = stage.equals("FINALLY_APPROVED") || stage.equals("CLOSED");
        if (!finalised && !stage.equals("FINAL_BILL_RECEIVED")) throw err(HttpStatus.CONFLICT, "a bill can be recalculated once it has been entered and the claim is at FINAL_BILL_RECEIVED or later");
        List<Map<String, Object>> bl = jdbc.queryForList("select * from bill where company_id=? and claim_id=? order by version desc limit 1", u.companyId(), claimId);
        if (bl.isEmpty()) throw err(HttpStatus.CONFLICT, "no bill has been entered");
        Map<String, Object> b = bl.get(0);
        List<String> rules = jdbc.queryForList("""
            select rule from room_rule where company_id=? and insurer_id=? and ? >= effective_from
              and (effective_to is null or ? <= effective_to) order by effective_from desc limit 1""",
            String.class, u.companyId(), c.get("insurer_id"), c.get("admission_date"), c.get("admission_date"));
        String rule = rules.isEmpty() ? "PROPORTIONATE" : rules.get(0);
        if (rule.equals(b.get("room_rule"))) throw err(HttpStatus.CONFLICT, "this bill already uses the rule that applies (" + rule + ")");

        List<BillCalculator.In> lines = new ArrayList<>();
        for (Map<String, Object> l : jdbc.queryForList(
                "select category,description,implant,billed_paise,reason from bill_line where company_id=? and bill_id=? order by line_no", u.companyId(), b.get("id"))) {
            boolean room = "ROOM".equals(l.get("category"));
            lines.add(new BillCalculator.In((String) l.get("category"), (String) l.get("description"), ((Number) l.get("billed_paise")).longValue(),
                (Boolean) l.get("implant"), "Non-payable".equals(l.get("reason")),
                room && b.get("room_days") != null ? ((Number) b.get("room_days")).intValue() : 0,
                room && b.get("room_charged_per_day_paise") != null ? ((Number) b.get("room_charged_per_day_paise")).longValue() : 0));
        }
        Long limit = b.get("room_limit_per_day_paise") == null ? null : ((Number) b.get("room_limit_per_day_paise")).longValue();
        Map<String, Object> fam = jdbc.queryForMap("select balance_paise,held_paise from member_family where company_id=? and id=? for update",
            u.companyId(), c.get("family_id"));
        long balance = ((Number) fam.get("balance_paise")).longValue(), famHeld = ((Number) fam.get("held_paise")).longValue();
        long oldFinal = finalised && c.get("final_approved_paise") != null ? ((Number) c.get("final_approved_paise")).longValue() : 0;
        long available = finalised ? balance - famHeld + oldFinal : balance - famHeld + ((Number) c.get("held_paise")).longValue();
        BillCalculator.Out o = BillCalculator.calc(rule.equals("PROPORTIONATE"), limit, lines, ((Number) b.get("copay_pct")).intValue(), available);
        if (finalised && o.finalPaise() > ApprovalService.SENIOR_THRESHOLD_PAISE && !senior)
            throw err(HttpStatus.FORBIDDEN, "a total above Rs. 2,00,000 needs a senior medical officer");

        if (preview) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("claimId", claimId); p.put("oldRule", b.get("room_rule")); p.put("newRule", rule);
            p.put("oldFinalPaise", b.get("final_paise")); p.put("newFinalPaise", o.finalPaise());
            p.put("oldPatientPaise", b.get("patient_paise")); p.put("newPatientPaise", o.patient()); p.put("capped", o.capped());
            return p;
        }
        int version = ((Number) b.get("version")).intValue();
        int next = jdbc.queryForObject("select coalesce(max(version),0)+1 from bill where company_id=? and claim_id=?", Integer.class, u.companyId(), claimId);
        long billId = jdbc.queryForObject("""
            insert into bill(company_id,claim_id,version,room_rule,room_days,room_charged_per_day_paise,room_limit_per_day_paise,
              proportion_num,proportion_den,billed_paise,deducted_paise,admissible_paise,copay_pct,copay_paise,final_paise,
              capped,patient_paise,entered_by,corrects_version,correction_reason)
            values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id""", Long.class,
            u.companyId(), claimId, next, rule, o.days(), o.chargedPerDay(), o.limitPerDay(), o.propNum(), o.propDen(),
            o.billed(), o.deducted(), o.admissible(), o.copayPct(), o.copay(), o.finalPaise(), o.capped(), o.patient(), u.id(), version, reason.trim());
        for (BillCalculator.LineOut l : o.lines())
            jdbc.update("""
                insert into bill_line(company_id,bill_id,line_no,category,description,implant,billed_paise,deducted_paise,reason,admissible_paise)
                values(?,?,?,?,?,?,?,?,?,?)""", u.companyId(), billId, l.no(), l.category(), l.description(), l.implant(), l.billed(), l.deducted(), l.reason(), l.admissible());
        if (finalised) {   // the difference moves the amount already taken off the balance
            jdbc.update("update member_family set balance_paise=balance_paise-? where company_id=? and id=?", o.finalPaise() - oldFinal, u.companyId(), c.get("family_id"));
            jdbc.update("update claim set final_approved_paise=?, version=version+1 where company_id=? and id=?", o.finalPaise(), u.companyId(), claimId);
        }
        jdbc.update("""
            insert into claim_stage_history(company_id,claim_id,from_stage,to_stage,changed_by,branch_id,reason)
            values(?,?,?,?,?,?,?)""", u.companyId(), claimId, stage, stage, u.id(), ((Number) c.get("branch_id")).longValue(),
            "bill recalculated, version " + version + " to " + next + " (" + b.get("room_rule") + " to " + rule + "): " + reason.trim());
        return bills.view(u.companyId(), claimId, billId);
    }
}
