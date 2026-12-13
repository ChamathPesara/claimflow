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
    record NewClaim(long memberPk, long branchId, LocalDate admissionDate) {}
    record StageMove(String toStage, String reason) {}
    record Approve(long amountPaise) {}

    private static final String SELECT = """
        select id,claim_number,stage,admission_date,branch_id,insurer_id,member_pk,held_paise,
          round(extract(epoch from first_response_at - created_at) - query_seconds) as response_seconds from claim
        where company_id=? and (?::bigint is null or insurer_id=?)""";
    private final ClaimService service;
    private final StageService stages;
    private final ApprovalService approvals;
    private final JdbcTemplate jdbc;
    public ClaimController(ClaimService s, StageService st, ApprovalService a, JdbcTemplate j) { service = s; stages = st; approvals = a; jdbc = j; }

    @PostMapping
    @PreAuthorize("hasRole('DESK_EXECUTIVE')")
    public Map<String, Object> register(@AuthenticationPrincipal AppUser u, @RequestBody NewClaim r) {
        if (!u.branchIds().contains(r.branchId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return service.register(u.companyId(), u.id(), r.branchId(), r.memberPk(), r.admissionDate());
    }

    @PostMapping("/{id}/stage")
    public Map<String, Object> move(@AuthenticationPrincipal AppUser u, @PathVariable long id, @RequestBody StageMove m) {
        return stages.move(u, id, m.toStage(), m.reason());
    }

    @PostMapping("/{id}/approve")
    public Map<String, Object> approve(@AuthenticationPrincipal AppUser u, @PathVariable long id, @RequestBody Approve a) {
        return approvals.approve(u, id, a.amountPaise());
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
        return out;
    }

    @GetMapping("/{id}/history")
    public List<Map<String, Object>> history(@AuthenticationPrincipal AppUser u, @PathVariable long id) {
        one(u, id);
        return jdbc.queryForList("""
            select from_stage,to_stage,changed_by,branch_id,reason,changed_at from claim_stage_history
            where company_id=? and claim_id=? order by id""", u.companyId(), id);
    }

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal AppUser u) {
        return jdbc.queryForList(SELECT + " order by id desc limit 100", u.companyId(), u.insurerId(), u.insurerId());
    }
}
