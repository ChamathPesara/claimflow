package com.logicveda.claimflow;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.util.*;
import java.util.stream.Collectors;
import org.apache.commons.csv.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemberLoadService {
    private final JdbcTemplate jdbc;
    public MemberLoadService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public long createRun(long companyId, String fileName) {
        return jdbc.queryForObject("insert into load_run(company_id,file_name,status) values(?,?,'RUNNING') returning id",
            Long.class, companyId, fileName);
    }

    public void fail(long runId, String why) {
        jdbc.update("update load_run set status='FAILED', error=?, finished_at=now() where id=?", why, runId);
    }

    static List<MemberRow> read(byte[] data) throws IOException {
        List<MemberRow> rows = new ArrayList<>();
        CSVFormat f = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true)
            .setIgnoreEmptyLines(true).setTrim(true).build();
        try (CSVParser p = f.parse(new InputStreamReader(new ByteArrayInputStream(data), StandardCharsets.UTF_8))) {
            for (CSVRecord rec : p) {
                Map<String, String> m = new LinkedHashMap<>();
                rec.toMap().forEach((k, v) -> m.put(k.replace("\uFEFF", "").trim().toUpperCase(), v));
                rows.add(MemberFileParser.parse((int) rec.getRecordNumber(), m));
            }
        }
        return rows;
    }

    @Transactional
    public void execute(long runId, long companyId, byte[] data) throws IOException {
        List<MemberRow> rows = read(data);

        // Same member id with another start date is a separate period of cover and loads.
        Map<String, MemberRow> first = new HashMap<>();
        for (MemberRow r : rows) {
            if (r.error != null) continue;
            MemberRow f = first.putIfAbsent(r.policyNo + "|" + r.memberId + "|" + r.start, r);
            if (f != null) r.fail(f.raw.equals(r.raw)
                ? "exact duplicate from merged list (repeat of row " + f.rowNo + ")"
                : "same member id and start date as row " + f.rowNo + " with different data");
        }
        List<MemberRow> ok = rows.stream().filter(r -> r.error == null).toList();

        // One sum insured per family: the most common value.
        Map<String, List<MemberRow>> fam = ok.stream()
            .collect(Collectors.groupingBy(r -> r.policyNo + "|" + r.familyKey, LinkedHashMap::new, Collectors.toList()));
        Map<String, Long> famSi = new HashMap<>();
        fam.forEach((k, list) -> {
            Map<Long, Long> freq = list.stream().collect(Collectors.groupingBy(r -> r.siPaise, Collectors.counting()));
            long best = freq.entrySet().stream().max(Map.Entry.<Long, Long>comparingByValue()
                .thenComparing(Map.Entry.comparingByKey())).get().getKey();
            famSi.put(k, best);
            for (MemberRow r : list) if (r.siPaise != best) {
                r.notes.add("sum insured differed within family; family value used");
                r.siPaise = best;
            }
        });

        // Policies
        Map<String, MemberRow> pol = new LinkedHashMap<>();
        for (MemberRow r : ok) pol.putIfAbsent(r.policyNo, r);
        for (MemberRow r : ok)
            if (!r.corporate.equals(pol.get(r.policyNo).corporate)) r.notes.add("corporate name standardised");
        for (MemberRow r : pol.values()) {
            jdbc.update("insert into insurer(company_id,name) values(?,?) on conflict (company_id,name) do nothing",
                companyId, r.insurer);
            jdbc.update("""
                insert into policy(company_id,insurer_id,policy_no,corporate_name,corporate_key)
                values(?,(select id from insurer where company_id=? and name=?),?,?,?)
                on conflict (company_id,policy_no) do update set corporate_name=excluded.corporate_name""",
                companyId, companyId, r.insurer, r.policyNo, r.corporate, r.corporateKey);
        }
        Map<String, Long> polId = new HashMap<>();
        jdbc.query("select id,policy_no from policy where company_id=?",
            rs -> { polId.put(rs.getString(2), rs.getLong(1)); }, companyId);

        // Families (balance is set on first insert only; a reload never resets it)
        List<Object[]> fb = new ArrayList<>();
        fam.forEach((k, list) -> {
            MemberRow r = list.get(0);
            fb.add(new Object[]{companyId, polId.get(r.policyNo), r.familyKey, famSi.get(k), famSi.get(k)});
        });
        jdbc.batchUpdate("""
            insert into member_family(company_id,policy_id,family_key,sum_insured_paise,balance_paise,floater)
            values(?,?,?,?,?,true) on conflict (company_id,policy_id,family_key)
            do update set sum_insured_paise=excluded.sum_insured_paise""", fb);
        Map<String, Long> famId = new HashMap<>();
        jdbc.query("select id,policy_id,family_key from member_family where company_id=?",
            rs -> { famId.put(rs.getLong(2) + "|" + rs.getString(3), rs.getLong(1)); }, companyId);

        // Members
        List<Object[]> mb = new ArrayList<>();
        for (MemberRow r : ok) {
            long pid = polId.get(r.policyNo);
            mb.add(new Object[]{companyId, famId.get(pid + "|" + r.familyKey), pid, r.memberId, r.name,
                r.mobile.isEmpty() ? null : r.mobile, r.relation, r.dob == null ? null : Date.valueOf(r.dob),
                r.dobApprox, Date.valueOf(r.start), Date.valueOf(r.end), r.copay, r.roomType, r.roomValue, r.empRaw});
        }
        jdbc.batchUpdate("""
            insert into member(company_id,family_id,policy_id,member_id,name,mobile,relation,dob,dob_approx,
              start_dt,end_dt,copay_pct,room_limit_type,room_limit_value,emp_no_raw)
            values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            on conflict (company_id,policy_id,member_id,start_dt) do update set
              family_id=excluded.family_id, name=excluded.name, mobile=excluded.mobile, relation=excluded.relation,
              dob=excluded.dob, dob_approx=excluded.dob_approx, start_dt=excluded.start_dt, end_dt=excluded.end_dt,
              copay_pct=excluded.copay_pct, room_limit_type=excluded.room_limit_type,
              room_limit_value=excluded.room_limit_value""", mb);

        // Row report: no names or phone numbers
        int loaded = 0, corrected = 0, left = 0;
        List<Object[]> rep = new ArrayList<>();
        for (MemberRow r : rows) {
            String st = r.error != null ? "LEFT_OUT" : r.notes.isEmpty() ? "LOADED" : "LOADED_WITH_CORRECTION";
            if (st.equals("LEFT_OUT")) left++; else if (st.equals("LOADED")) loaded++; else corrected++;
            rep.add(new Object[]{runId, companyId, r.rowNo, r.memberId, st,
                r.error != null ? r.error : String.join("; ", r.notes)});
        }
        jdbc.batchUpdate("insert into load_row(run_id,company_id,row_no,member_id,status,message) values(?,?,?,?,?,?)", rep);
        jdbc.update("""
            update load_run set status='DONE', total=?, loaded=?, corrected=?, left_out=?, finished_at=now()
            where id=?""", rows.size(), loaded, corrected, left, runId);
    }
}
