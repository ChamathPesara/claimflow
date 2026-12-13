package com.logicveda.claimflow;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class BillController {
    record RoomRuleIn(long insurerId, String rule, String effectiveFrom, String effectiveTo) {}
    private final BillService bills;
    private final JdbcTemplate jdbc;
    public BillController(BillService b, JdbcTemplate j) { bills = b; jdbc = j; }

    @PostMapping("/api/claims/{id}/bill")
    public Map<String, Object> enter(@AuthenticationPrincipal AppUser u, @PathVariable long id, @RequestBody BillService.BillIn in) {
        return bills.enter(u, id, in);
    }

    @GetMapping("/api/claims/{id}/bill")
    public Map<String, Object> latest(@AuthenticationPrincipal AppUser u, @PathVariable long id) {
        List<Long> b = jdbc.queryForList("""
            select b.id from bill b join claim c on c.company_id=b.company_id and c.id=b.claim_id
            where b.company_id=? and b.claim_id=? and (?::bigint is null or c.insurer_id=?)
            order by b.version desc limit 1""", Long.class, u.companyId(), id, u.insurerId(), u.insurerId());
        if (b.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return bills.view(u.companyId(), id, b.get(0));
    }

    @PostMapping("/api/claims/{id}/final-approve")
    public Map<String, Object> finalApprove(@AuthenticationPrincipal AppUser u, @PathVariable long id) {
        return bills.finalApprove(u, id);
    }

    /** One item name per line. */
    @PostMapping(value = "/api/admin/non-payable", consumes = "text/plain")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> nonPayable(@AuthenticationPrincipal AppUser u, @RequestBody String text) {
        int n = 0;
        for (String line : text.split("\\R")) {
            String name = line.trim();
            if (name.isEmpty()) continue;
            n += jdbc.update("insert into non_payable_item(company_id,name_key,name) values(?,?,?) on conflict do nothing",
                u.companyId(), BillService.key(name), name);
        }
        return Map.of("added", n);
    }

    @PostMapping("/api/admin/room-rules")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> roomRule(@AuthenticationPrincipal AppUser u, @RequestBody RoomRuleIn r) {
        if (!Set.of("PROPORTIONATE", "DIFFERENCE_ONLY").contains(r.rule())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown rule");
        jdbc.update("""
            insert into room_rule(company_id,insurer_id,rule,effective_from,effective_to)
            select ?,i.id,?,?::date,?::date from insurer i where i.company_id=? and i.id=?""",
            u.companyId(), r.rule(), r.effectiveFrom(), r.effectiveTo(), u.companyId(), r.insurerId());
        return Map.of("ok", true);
    }
}
