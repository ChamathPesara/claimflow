package com.logicveda.claimflow;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ApprovalService {
    /** Rs. 2,00,000. Assumed to apply to the total held including enhancements (not yet confirmed by the client). */
    static final long SENIOR_THRESHOLD_PAISE = 20_000_000L;
    private final JdbcTemplate jdbc;
    public ApprovalService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }

    /** Initial approval (from UNDER_REVIEW) or enhancement approval (from ENHANCEMENT_REQUESTED). */
    @Transactional
    public Map<String, Object> approve(AppUser u, long claimId, long amount) {
        if (amount <= 0) throw err(HttpStatus.BAD_REQUEST, "amount must be above zero");
        List<Map<String, Object>> rows = jdbc.queryForList("""
            select c.stage,c.branch_id,c.held_paise,m.family_id from claim c
            join member m on m.company_id=c.company_id and m.id=c.member_pk
            where c.company_id=? and c.id=? for update of c""", u.companyId(), claimId);
        if (rows.isEmpty() || !u.branchIds().contains(((Number) rows.get(0).get("branch_id")).longValue()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Map<String, Object> c = rows.get(0);
        String stage = (String) c.get("stage");
        boolean initial = stage.equals("UNDER_REVIEW");
        if (!initial && !stage.equals("ENHANCEMENT_REQUESTED"))
            throw err(HttpStatus.CONFLICT, "a claim in " + stage + " cannot be approved");
        boolean senior = u.role().equals("SENIOR_MEDICAL_OFFICER");
        if (!senior && !u.role().equals("MEDICAL_OFFICER"))
            throw err(HttpStatus.FORBIDDEN, "your role cannot approve");
        long held = ((Number) c.get("held_paise")).longValue();
        if (held + amount > SENIOR_THRESHOLD_PAISE && !senior)
            throw err(HttpStatus.FORBIDDEN, "a total above Rs. 2,00,000 needs a senior medical officer");
        long family = ((Number) c.get("family_id")).longValue();
        // Lock the family row: two approvals for one family at the same moment queue here.
        long available = jdbc.queryForObject(
            "select balance_paise - held_paise from member_family where company_id=? and id=? for update",
            Long.class, u.companyId(), family);
        if (amount > available)
            throw err(HttpStatus.CONFLICT, "amount exceeds the balance of sum insured; available " + available + " paise");
        jdbc.update("update member_family set held_paise=held_paise+? where company_id=? and id=?", amount, u.companyId(), family);
        jdbc.update("""
            update claim set stage='INITIALLY_APPROVED', held_paise=held_paise+?, version=version+1,
              first_response_at=coalesce(first_response_at, now()) where company_id=? and id=?""", amount, u.companyId(), claimId);
        jdbc.update("insert into claim_approval(company_id,claim_id,kind,amount_paise,approved_by) values(?,?,?,?,?)",
            u.companyId(), claimId, initial ? "INITIAL" : "ENHANCEMENT", amount, u.id());
        jdbc.update("""
            insert into claim_stage_history(company_id,claim_id,from_stage,to_stage,changed_by,branch_id,reason)
            values(?,?,?,'INITIALLY_APPROVED',?,?,?)""", u.companyId(), claimId, stage, u.id(),
            ((Number) c.get("branch_id")).longValue(), (initial ? "initial approval " : "enhancement approval ") + amount + " paise");
        return Map.of("id", claimId, "stage", "INITIALLY_APPROVED", "heldPaise", held + amount, "availablePaise", available - amount);
    }
}
