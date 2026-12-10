package com.logicveda.claimflow;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/claims")
public class ClaimController {
    record NewClaim(long branchId, long insurerId, LocalDate admissionDate) {}

    private static final String SELECT = """
        select id,claim_number,stage,admission_date,branch_id,insurer_id from claim
        where company_id=? and (?::bigint is null or insurer_id=?)""";
    private final ClaimService service;
    private final JdbcTemplate jdbc;
    public ClaimController(ClaimService service, JdbcTemplate jdbc) { this.service = service; this.jdbc = jdbc; }

    @PostMapping
    @PreAuthorize("hasRole('DESK_EXECUTIVE')")
    public Map<String, Object> register(@AuthenticationPrincipal AppUser u, @RequestBody NewClaim r) {
        if (!u.branchIds().contains(r.branchId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return service.register(u.companyId(), u.id(), r.branchId(), r.insurerId(), r.admissionDate());
    }

    /** Other company's or other insurer's claim gives 404, never 403. */
    @GetMapping("/{id}")
    public Map<String, Object> one(@AuthenticationPrincipal AppUser u, @PathVariable long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(SELECT + " and id=?",
            u.companyId(), u.insurerId(), u.insurerId(), id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal AppUser u) {
        return jdbc.queryForList(SELECT + " order by id desc limit 100",
            u.companyId(), u.insurerId(), u.insurerId());
    }
}
