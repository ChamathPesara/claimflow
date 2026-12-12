package com.logicveda.claimflow;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@ActiveProfiles("dev")
@Testcontainers
class MemberLoadTest {
    @Container @ServiceConnection
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine");
    @Autowired MemberLoadService service;
    @Autowired JdbcTemplate jdbc;

    static final String CSV = """
        MEMBER_ID,POLICY_NO,INSURER,CORPORATE,MEMBER_NAME,RELATION,DOB,SUM_INSURED,ROOM_LIMIT,START_DT,END_DT,COPAY,MOBILE,EMP_NO
        T001,P/A/1,Sahara Health Insurance,Test Co,Test One,SELF,12-08-1988,300000,1%,01-04-2026,31-03-2027,0,,1001
        T001-1,P/A/1,Sahara Health Insurance,Test Co,Test Two,Wife,12-08-1990,"3,00,000",1%,01/04/26,31/03/27,0,,E1001
        T001-2,P/A/1,Sahara Health Insurance,Test Co,Test Three,CHILD 1,27/02/19,3 L,,2026-04-01,2027-03-31,0,,
        T001,P/A/1,Sahara Health Insurance,Test Co,Test One,SELF,12-08-1988,300000,1%,01-04-2026,31-03-2027,0,,1001
        T002,P/A/1,Sahara Health Insurance,Test Co,Test Four,FATHER,1958,500000,SINGLE AC,01-04-2026,31-03-2027,0,,1002
        T003,P/A/1,Sahara Health Insurance,Test Co,Test Five,FATHER,04/11/58,500000,SINGLE AC,01-04-2026,30-09-2025,0,,1003
        T001,P/A/1,Sahara Health Insurance,Test Co,Test One,SELF,12-08-1988,300000,1%,01-04-2027,31-03-2028,0,,1001
        """.stripIndent();

    List<String> report(long run) {
        return jdbc.queryForList("select row_no||':'||status||':'||message from load_row where run_id=? order by row_no",
            String.class, run);
    }

    @Test
    void twoLoadsGiveSameResult() throws Exception {
        long company = jdbc.queryForObject("select company_id from organisation where name like 'Arogya%'", Long.class);
        long r1 = service.createRun(company, "t.csv");
        service.execute(r1, company, CSV.getBytes(StandardCharsets.UTF_8));
        long members1 = jdbc.queryForObject("select count(*) from member where member_id like 'T0%'", Long.class);
        long r2 = service.createRun(company, "t.csv");
        service.execute(r2, company, CSV.getBytes(StandardCharsets.UTF_8));
        assertEquals(3, members1);
        assertEquals(members1, jdbc.queryForObject("select count(*) from member where member_id like 'T0%'", Long.class));
        assertEquals(report(r1), report(r2));
        assertEquals(7, report(r1).size());
        var m = jdbc.queryForMap("select loaded, corrected, left_out from load_run where id=?", r1);
        assertEquals(List.of(2, 1, 4), List.of(m.get("loaded"), m.get("corrected"), m.get("left_out")));
        assertEquals(1L, jdbc.queryForObject("select count(*) from member_family where family_key='1001'", Long.class));
    }

    @Test
    void parsesFormats() {
        assertEquals(LocalDate.of(1958, 11, 4), MemberFileParser.date("04/11/58", true));
        assertEquals(LocalDate.of(2027, 3, 31), MemberFileParser.date("31/03/27", false));
        assertEquals(LocalDate.of(2026, 9, 30), MemberFileParser.date("30-Sep-2026", false));
        assertNull(MemberFileParser.date("31-02-2026", false));
        boolean[] l = {false};
        assertEquals(30000000L, MemberFileParser.paise("3,00,000", l));
        assertEquals(30000000L, MemberFileParser.paise("3 L", l));
        assertEquals(30000000L, MemberFileParser.paise("Rs.300000", l));
        assertEquals("CHILD", MemberFileParser.relation("Dependent child"));
    }
}
