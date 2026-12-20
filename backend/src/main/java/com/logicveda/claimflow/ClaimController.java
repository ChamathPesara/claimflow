package com.logicveda.claimflow;

import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/claims")
public class ClaimController {
    record NewClaim(long memberPk, long branchId, LocalDate admissionDate, Long hospitalId, String diagnosis, String plannedTreatment, String claimType) {}
    record StageMove(String toStage, String reason) {}
    record Approve(long amountPaise) {}
    record Reopen(String reason) {}

    private static final String SELECT = """
        select id,claim_number,stage,admission_date,branch_id,insurer_id,member_pk,held_paise,final_approved_paise,created_at,
          round(extract(epoch from first_response_at - created_at) - query_seconds) as response_seconds from claim
        where company_id=? and (?::bigint is null or insurer_id=?)""";
    private static final String LIST = """
        select c.id,c.claim_number,c.stage,c.admission_date,c.created_at,m.name as member_name,p.corporate_name,i.name as insurer
        from claim c left join member m on m.company_id=c.company_id and m.id=c.member_pk
        left join policy p on p.company_id=m.company_id and p.id=m.policy_id
        join insurer i on i.company_id=c.company_id and i.id=c.insurer_id
        where c.company_id=? and (?::bigint is null or c.insurer_id=?) order by c.id desc limit 100""";
    private final ClaimService service;
    private final StageService stages;
    private final ApprovalService approvals;
    private final JdbcTemplate jdbc;
    public ClaimController(ClaimService s, StageService st, ApprovalService a, JdbcTemplate j) { service = s; stages = st; approvals = a; jdbc = j; }

    @PostMapping
    @PreAuthorize("hasRole('DESK_EXECUTIVE')")
    public Map<String, Object> register(@AuthenticationPrincipal AppUser u, @RequestBody NewClaim r) {
        if (!u.branchIds().contains(r.branchId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return service.register(u.companyId(), u.id(), r.branchId(), r.memberPk(), r.admissionDate(), r.hospitalId(), r.diagnosis(), r.plannedTreatment(), r.claimType());
    }

    @PostMapping("/{id}/stage")
    public Map<String, Object> move(@AuthenticationPrincipal AppUser u, @PathVariable long id, @RequestBody StageMove m) {
        return stages.move(u, id, m.toStage(), m.reason());
    }

    @PostMapping("/{id}/approve")
    public Map<String, Object> approve(@AuthenticationPrincipal AppUser u, @PathVariable long id, @RequestBody Approve a) {
        return approvals.approve(u, id, a.amountPaise());
    }

    @PostMapping("/{id}/reopen")
    public Map<String, Object> reopen(@AuthenticationPrincipal AppUser u, @PathVariable long id, @RequestBody Reopen r) {
        return stages.reopen(u, id, r.reason());
    }

    /** Other company's or other insurer's claim gives 404, never 403. */
    @GetMapping("/{id}")
    public Map<String, Object> one(@AuthenticationPrincipal AppUser u, @PathVariable long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(SELECT + " and id=?", u.companyId(), u.insurerId(), u.insurerId(), id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Map<String, Object> out = new LinkedHashMap<>(rows.get(0));
        if (out.get("member_pk") != null) {
            jdbc.query("""
                select f.balance_paise, f.used_amount_supplied, f.held_paise from member m
                join member_family f on f.company_id=m.company_id and f.id=m.family_id
                where m.company_id=? and m.id=?""", rs -> {
                    out.put("balance_paise", rs.getLong(1));
                    out.put("available_paise", rs.getLong(1) - rs.getLong(3));
                    if (!rs.getBoolean(2)) out.put("warning", "Amount already used this year not supplied; balance equals sum insured");
                }, u.companyId(), out.get("member_pk"));
        }
        jdbc.query("""
            select m.name,m.relation,m.copay_pct,m.room_limit_type,m.room_limit_value,p.corporate_name,p.policy_no,i.name,h.name,c.diagnosis,c.planned_treatment
            from claim c left join member m on m.company_id=c.company_id and m.id=c.member_pk
            left join policy p on p.company_id=m.company_id and p.id=m.policy_id
            join insurer i on i.company_id=c.company_id and i.id=c.insurer_id
            left join hospital h on h.company_id=c.company_id and h.id=c.hospital_id
            where c.company_id=? and c.id=?""", rs -> {
                out.put("member_name", rs.getString(1)); out.put("relation", rs.getString(2)); out.put("copay_pct", rs.getObject(3));
                out.put("room_limit_type", rs.getString(4)); out.put("room_limit_value", rs.getBigDecimal(5));
                out.put("corporate_name", rs.getString(6)); out.put("policy_no", rs.getString(7)); out.put("insurer", rs.getString(8));
                out.put("hospital", rs.getString(9)); out.put("diagnosis", rs.getString(10)); out.put("planned_treatment", rs.getString(11));
            }, u.companyId(), id);
        return out;
    }

    @GetMapping("/{id}/history")
    public List<Map<String, Object>> history(@AuthenticationPrincipal AppUser u, @PathVariable long id) {
        one(u, id);
        return jdbc.queryForList("""
            select h.from_stage,h.to_stage,h.changed_by,a.username as changed_by_name,h.branch_id,h.reason,h.changed_at
            from claim_stage_history h join app_user a on a.company_id=h.company_id and a.id=h.changed_by
            where h.company_id=? and h.claim_id=? order by h.id""", u.companyId(), id);
    }

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal AppUser u) {
        return jdbc.queryForList(LIST, u.companyId(), u.insurerId(), u.insurerId());
    }
}
