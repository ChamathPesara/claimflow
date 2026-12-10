package com.logicveda.claimflow;

import java.time.LocalDate;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ClaimService {
    private final JdbcTemplate jdbc;
    public ClaimService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** Number, claim and history row are written in one transaction, so a failure leaves no gap. */
    @Transactional
    public Map<String, Object> register(long companyId, long userId, long branchId,
                                        long insurerId, LocalDate admission) {
        Integer ok = jdbc.queryForObject("""
            select count(*) from branch b join insurer i on i.company_id=b.company_id
            where b.company_id=? and b.id=? and i.id=?""", Integer.class, companyId, branchId, insurerId);
        if (ok == null || ok == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        LocalDate today = LocalDate.now();
        int fy = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1; // assumed Apr-Mar
        int n = jdbc.queryForObject("""
            insert into claim_number_counter(company_id,branch_id,financial_year,last_number)
            values(?,?,?,1)
            on conflict (company_id,branch_id,financial_year)
            do update set last_number = claim_number_counter.last_number + 1
            returning last_number""", Integer.class, companyId, branchId, fy);
        String code = jdbc.queryForObject(
            "select code from branch where company_id=? and id=?", String.class, companyId, branchId);
        String number = "%s/%d-%02d/%06d".formatted(code, fy, (fy + 1) % 100, n); // format assumed
        long id = jdbc.queryForObject("""
            insert into claim(company_id,branch_id,insurer_id,claim_number,stage,admission_date)
            values(?,?,?,?,'REGISTERED',?) returning id""", Long.class,
            companyId, branchId, insurerId, number, admission);
        jdbc.update("""
            insert into claim_stage_history(company_id,claim_id,from_stage,to_stage,changed_by,branch_id)
            values(?,?,null,'REGISTERED',?,?)""", companyId, id, userId, branchId);
        return Map.of("id", id, "claimNumber", number, "stage", "REGISTERED");
    }
}
