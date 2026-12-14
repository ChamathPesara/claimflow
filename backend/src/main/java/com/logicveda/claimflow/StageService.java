package com.logicveda.claimflow;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StageService {
    // Allowed moves. Reopening (R13) and the document check (R16) are not built yet.
    static final Map<String, Set<String>> NEXT = Map.of(
        "REGISTERED", Set.of("UNDER_REVIEW", "CANCELLED"),
        "UNDER_REVIEW", Set.of("QUERY_RAISED", "INITIALLY_APPROVED", "DENIED", "CANCELLED"),
        "QUERY_RAISED", Set.of("UNDER_REVIEW", "CANCELLED"),
        "INITIALLY_APPROVED", Set.of("ENHANCEMENT_REQUESTED", "FINAL_BILL_RECEIVED"),
        "ENHANCEMENT_REQUESTED", Set.of("INITIALLY_APPROVED"),
        "FINAL_BILL_RECEIVED", Set.of("FINALLY_APPROVED", "DENIED"),
        "FINALLY_APPROVED", Set.of("CLOSED"),
        "DENIED", Set.of("CLOSED"));
    static final String DESK = "DESK_EXECUTIVE", MO = "MEDICAL_OFFICER", SMO = "SENIOR_MEDICAL_OFFICER";
    static final Map<String, Set<String>> WHO = Map.of(
        "UNDER_REVIEW", Set.of(DESK, MO, SMO), "QUERY_RAISED", Set.of(MO, SMO),
        "INITIALLY_APPROVED", Set.of(MO, SMO), "ENHANCEMENT_REQUESTED", Set.of(DESK, MO, SMO),
        "FINAL_BILL_RECEIVED", Set.of(DESK), "FINALLY_APPROVED", Set.of(MO, SMO),
        "DENIED", Set.of(SMO), "CLOSED", Set.of(DESK, MO, SMO), "CANCELLED", Set.of(DESK, SMO));
    static final Set<String> NEEDS_REASON = Set.of("DENIED", "CANCELLED");

    private final JdbcTemplate jdbc;
    private final DocumentService docs;
    public StageService(JdbcTemplate jdbc, DocumentService docs) { this.jdbc = jdbc; this.docs = docs; }

    @Transactional
    public Map<String, Object> move(AppUser u, long claimId, String to, String reason) {
        if (to == null || !WHO.containsKey(to)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown stage");
        if (to.equals("INITIALLY_APPROVED"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "use the approve call with an amount");
        List<Map<String, Object>> rows = jdbc.queryForList(
            "select stage, branch_id, member_pk, held_paise from claim where company_id=? and id=? for update", u.companyId(), claimId);
        if (rows.isEmpty() || !u.branchIds().contains(((Number) rows.get(0).get("branch_id")).longValue()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String from = (String) rows.get(0).get("stage");
        long branch = ((Number) rows.get(0).get("branch_id")).longValue();
        if (!NEXT.getOrDefault(from, Set.of()).contains(to))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "move from " + from + " to " + to + " is not allowed");
        if (to.equals("FINALLY_APPROVED"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "use final-approve, which uses the entered bill");
        if (!WHO.get(to).contains(u.role()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "your role cannot move a claim to " + to);
        if (from.equals("FINALLY_APPROVED") && to.equals("CLOSED")) {   // R16: not past final approval without the documents
            List<String> missing = docs.missing(u.companyId(), claimId);
            if (!missing.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "required documents missing: " + String.join(", ", missing));
        }
        if (NEEDS_REASON.contains(to) && (reason == null || reason.isBlank()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "a reason is required");
        jdbc.update("update claim set stage=?, version=version+1 where company_id=? and id=?", to, u.companyId(), claimId);
        // First-response clock: query time is left out (assumed: first response is approval or denial).
        if (to.equals("CLOSED"))
            jdbc.update("update claim set closed_at=now() where company_id=? and id=?", u.companyId(), claimId);
        if (to.equals("QUERY_RAISED"))
            jdbc.update("update claim set query_started_at=now() where company_id=? and id=?", u.companyId(), claimId);
        if (from.equals("QUERY_RAISED"))
            jdbc.update("""
                update claim set query_seconds=query_seconds+extract(epoch from now()-query_started_at), query_started_at=null
                where company_id=? and id=?""", u.companyId(), claimId);
        if (to.equals("DENIED"))
            jdbc.update("update claim set first_response_at=coalesce(first_response_at,now()) where company_id=? and id=?", u.companyId(), claimId);
        long held = ((Number) rows.get(0).get("held_paise")).longValue();
        if (held > 0 && (to.equals("DENIED") || to.equals("CANCELLED"))) {   // release the hold
            jdbc.update("""
                update member_family f set held_paise=f.held_paise-? from member m
                where m.company_id=? and m.id=? and f.company_id=m.company_id and f.id=m.family_id""",
                held, u.companyId(), ((Number) rows.get(0).get("member_pk")).longValue());
            jdbc.update("update claim set held_paise=0 where company_id=? and id=?", u.companyId(), claimId);
        }
        jdbc.update("""
            insert into claim_stage_history(company_id,claim_id,from_stage,to_stage,changed_by,branch_id,reason)
            values(?,?,?,?,?,?,?)""", u.companyId(), claimId, from, to, u.id(), branch, reason);
        return Map.of("id", claimId, "stage", to);
    }

    /** R13: a closed claim can be reopened within 15 days, with a reason. It returns to UNDER_REVIEW (assumed);
     *  an amount already taken off the balance by the final approval is given back, so a new final approval takes it again. */
    @Transactional
    public Map<String, Object> reopen(AppUser u, long claimId, String reason) {
        if (!u.role().equals("SENIOR_MEDICAL_OFFICER")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "only a senior medical officer can reopen a claim");
        if (reason == null || reason.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "a reason is required");
        List<Map<String, Object>> rows = jdbc.queryForList("""
            select c.stage,c.branch_id,c.final_approved_paise,m.family_id,
                   (c.closed_at is not null and c.closed_at > now() - interval '15 days') as in_time
            from claim c left join member m on m.company_id=c.company_id and m.id=c.member_pk
            where c.company_id=? and c.id=? for update of c""", u.companyId(), claimId);
        if (rows.isEmpty() || !u.branchIds().contains(((Number) rows.get(0).get("branch_id")).longValue()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Map<String, Object> c = rows.get(0);
        if (!"CLOSED".equals(c.get("stage"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "only a closed claim can be reopened");
        if (!Boolean.TRUE.equals(c.get("in_time"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "a claim can be reopened only within 15 days of closing");
        if (c.get("final_approved_paise") != null)
            jdbc.update("update member_family set balance_paise=balance_paise+? where company_id=? and id=?",
                ((Number) c.get("final_approved_paise")).longValue(), u.companyId(), ((Number) c.get("family_id")).longValue());
        jdbc.update("update claim set stage='UNDER_REVIEW', final_approved_paise=null, closed_at=null, version=version+1 where company_id=? and id=?",
            u.companyId(), claimId);
        jdbc.update("""
            insert into claim_stage_history(company_id,claim_id,from_stage,to_stage,changed_by,branch_id,reason)
            values(?,?,'CLOSED','UNDER_REVIEW',?,?,?)""", u.companyId(), claimId, u.id(), ((Number) c.get("branch_id")).longValue(), "reopened: " + reason);
        return Map.of("id", claimId, "stage", "UNDER_REVIEW");
    }
}
