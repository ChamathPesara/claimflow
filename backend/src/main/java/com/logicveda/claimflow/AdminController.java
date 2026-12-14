package com.logicveda.claimflow;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {
    private final JdbcTemplate jdbc;
    public AdminController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/insurers")
    public List<Map<String, Object>> insurers(@AuthenticationPrincipal AppUser u) {
        return jdbc.queryForList("select id,name from insurer where company_id=? order by name", u.companyId());
    }
    @GetMapping("/non-payable")
    public List<String> nonPayable(@AuthenticationPrincipal AppUser u) {
        return jdbc.queryForList("select name from non_payable_item where company_id=? order by name", String.class, u.companyId());
    }
    @GetMapping("/required-documents")
    public List<String> required(@AuthenticationPrincipal AppUser u) {
        List<String> l = jdbc.queryForList("select name from required_document where company_id=? and claim_type='CASHLESS' order by id", String.class, u.companyId());
        return l.isEmpty() ? DocumentService.DEFAULTS : l;
    }
    @GetMapping("/room-rules")
    public List<Map<String, Object>> rules(@AuthenticationPrincipal AppUser u) {
        return jdbc.queryForList("""
            select r.id,i.name as insurer,r.rule,r.effective_from,r.effective_to from room_rule r
            join insurer i on i.company_id=r.company_id and i.id=r.insurer_id where r.company_id=? order by r.effective_from desc""", u.companyId());
    }
    @GetMapping("/hospitals")
    public List<String> hospitals(@AuthenticationPrincipal AppUser u) {
        return jdbc.queryForList("select name from hospital where company_id=? and active order by name", String.class, u.companyId());
    }
    /** One hospital per line. The list given becomes the network list; hospitals not in it are switched off, not deleted. */
    @PostMapping(value = "/hospitals", consumes = "text/plain")
    public Map<String, Object> setHospitals(@AuthenticationPrincipal AppUser u, @RequestBody String text) {
        jdbc.update("update hospital set active=false where company_id=?", u.companyId());
        int n = 0;
        for (String line : text.split("\\R")) {
            String name = line.trim();
            if (name.isEmpty()) continue;
            n += jdbc.update("""
                insert into hospital(company_id,name,name_key) values(?,?,?)
                on conflict (company_id,name_key) do update set active=true, name=excluded.name""", u.companyId(), name, BillService.key(name));
        }
        return Map.of("count", n);
    }
    @GetMapping("/member-load")
    public List<Map<String, Object>> loads(@AuthenticationPrincipal AppUser u) {
        return jdbc.queryForList("select id,file_name,status,total,loaded,corrected,left_out,error,started_at from load_run where company_id=? order by id desc limit 10", u.companyId());
    }
}
