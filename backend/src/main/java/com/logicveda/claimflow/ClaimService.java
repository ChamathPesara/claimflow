package com.logicveda.claimflow;

import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ClaimService {
    private final JdbcTemplate jdbc;
    public ClaimService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }

    @Transactional
    public Map<String, Object> register(long companyId, long userId, long branchId, long memberPk, LocalDate admission) {
        return register(companyId, userId, branchId, memberPk, admission, null, null, null);
    }

    /**
     * Cover is judged on the admission date, from 00:00 on the start date to 23:59 on the end date.
     * The hospital must be on the network list once that list has been supplied (R10).
     */
    @Transactional
    public Map<String, Object> register(long companyId, long userId, long branchId, long memberPk, LocalDate admission,
                                        Long hospitalId, String diagnosis, String plannedTreatment) {
        return register(companyId, userId, branchId, memberPk, admission, hospitalId, diagnosis, plannedTreatment, null);
    }

    @Transactional
    public Map<String, Object> register(long companyId, long userId, long branchId, long memberPk, LocalDate admission,
                                        Long hospitalId, String diagnosis, String plannedTreatment, String claimType) {
        List<Long> ins = jdbc.queryForList("""
            select p.insurer_id from member m join policy p on p.company_id=m.company_id and p.id=m.policy_id
            where m.company_id=? and m.id=?""", Long.class, companyId, memberPk);
        Integer branchOk = jdbc.queryForObject("select count(*) from branch where company_id=? and id=?", Integer.class, companyId, branchId);
        if (ins.isEmpty() || branchOk == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Integer covered = jdbc.queryForObject("""
            select count(*) from member x join member y on y.company_id=x.company_id
              and y.policy_id=x.policy_id and y.member_id=x.member_id
            where x.company_id=? and x.id=? and ? between y.start_dt and y.end_dt""",
            Integer.class, companyId, memberPk, java.sql.Date.valueOf(admission));
        if (covered == null || covered == 0) throw err(HttpStatus.UNPROCESSABLE_ENTITY, "member not covered on admission date");

        Integer network = jdbc.queryForObject("select count(*) from hospital where company_id=? and active", Integer.class, companyId);
        if (hospitalId != null) {
            Integer ok = jdbc.queryForObject("select count(*) from hospital where company_id=? and id=? and active", Integer.class, companyId, hospitalId);
            if (ok == 0) throw err(HttpStatus.UNPROCESSABLE_ENTITY, "hospital is not on the network list");
        } else if (network > 0) throw err(HttpStatus.UNPROCESSABLE_ENTITY, "choose a network hospital");

        String type = claimType == null || claimType.isBlank() ? "CASHLESS" : claimType.trim().toUpperCase();
        if (!type.equals("CASHLESS") && jdbc.queryForObject("select count(*) from required_document where company_id=? and claim_type=?", Integer.class, companyId, type) == 0)
            throw err(HttpStatus.UNPROCESSABLE_ENTITY, "unknown claim type");
        LocalDate today = LocalDate.now();
        int fy = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1; // assumed Apr-Mar
        int n = jdbc.queryForObject("""
            insert into claim_number_counter(company_id,branch_id,financial_year,last_number) values(?,?,?,1)
            on conflict (company_id,branch_id,financial_year)
            do update set last_number = claim_number_counter.last_number + 1
            returning last_number""", Integer.class, companyId, branchId, fy);
        String code = jdbc.queryForObject("select code from branch where company_id=? and id=?", String.class, companyId, branchId);
        String number = "%s/%d-%02d/%06d".formatted(code, fy, (fy + 1) % 100, n); // format assumed
        long id = jdbc.queryForObject("""
            insert into claim(company_id,branch_id,insurer_id,member_pk,claim_number,stage,admission_date,hospital_id,diagnosis,planned_treatment,claim_type)
            values(?,?,?,?,?,'REGISTERED',?,?,?,?,?) returning id""", Long.class,
            companyId, branchId, ins.get(0), memberPk, number, java.sql.Date.valueOf(admission), hospitalId, diagnosis, plannedTreatment, type);
        jdbc.update("""
            insert into claim_stage_history(company_id,claim_id,from_stage,to_stage,changed_by,branch_id)
            values(?,?,null,'REGISTERED',?,?)""", companyId, id, userId, branchId);
        return Map.of("id", id, "claimNumber", number, "stage", "REGISTERED");
    }
}
