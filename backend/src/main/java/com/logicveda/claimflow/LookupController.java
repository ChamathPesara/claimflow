package com.logicveda.claimflow;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class LookupController {
    private final JdbcTemplate jdbc;
    public LookupController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/me")
    public Map<String, Object> me(@AuthenticationPrincipal AppUser u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.id()); m.put("username", u.username()); m.put("role", u.role());
        m.put("branchIds", u.branchIds()); m.put("insurerId", u.insurerId());
        return m;
    }

    @GetMapping("/hospitals")
    public List<Map<String, Object>> hospitals(@AuthenticationPrincipal AppUser u) {
        return jdbc.queryForList("select id,name from hospital where company_id=? and active order by name", u.companyId());
    }

    @GetMapping("/branches")
    public List<Map<String, Object>> branches(@AuthenticationPrincipal AppUser u) {
        return jdbc.queryForList("select id,code,name from branch where company_id=? order by code", u.companyId())
            .stream().filter(b -> u.branchIds().contains(((Number) b.get("id")).longValue())).toList();
    }

    /** Every word must match member id, name, mobile or corporate. An insurer viewer only finds own insurer's members. */
    @GetMapping("/members/search")
    public List<Map<String, Object>> search(@AuthenticationPrincipal AppUser u, @RequestParam String q) {
        String[] words = q.trim().replaceAll("[%_]", "").split("\\s+");
        if (q.trim().length() < 3 || words.length > 4) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "type at least 3 characters, up to 4 words");
        StringBuilder sql = new StringBuilder("""
            select m.id,m.member_id,m.name,m.relation,p.policy_no,p.corporate_name,i.name as insurer,m.start_dt,m.end_dt
            from member m join policy p on p.company_id=m.company_id and p.id=m.policy_id
            join insurer i on i.company_id=p.company_id and i.id=p.insurer_id
            where m.company_id=? and (?::bigint is null or p.insurer_id=?)""");
        List<Object> args = new ArrayList<>(List.of(u.companyId()));
        args.add(u.insurerId()); args.add(u.insurerId());
        for (String w : words) {
            sql.append(" and (m.member_id ilike ? or m.name ilike ? or m.mobile like ? or p.corporate_name ilike ?)");
            for (int k = 0; k < 4; k++) args.add("%" + w + "%");
        }
        sql.append(" order by m.name, m.start_dt limit 20");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }
}
