package com.logicveda.claimflow;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Testcontainers
class SliceOneTest {
    @Container @ServiceConnection
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ClaimService service;
    @Autowired JdbcTemplate jdbc;
    static final String PW = "Dev#12345";
    static final LocalDate ADMISSION = LocalDate.of(2026, 12, 1);

    long one(String sql, String arg) { return jdbc.queryForObject(sql, Long.class, arg); }
    long member(String id) { return one("select id from member where member_id=?", id); }
    long branch() { return one("select id from branch where code=?", "HYD1"); }

    long register(String memberId) throws Exception {
        String body = mvc.perform(post("/api/claims").with(httpBasic("desk1", PW)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberPk\":%d,\"branchId\":%d,\"admissionDate\":\"%s\"}".formatted(member(memberId), branch(), ADMISSION)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    ResultActions move(String user, long claim, String to, String reason) throws Exception {
        String json = "{\"toStage\":\"%s\",\"reason\":%s}".formatted(to, reason == null ? "null" : "\"" + reason + "\"");
        return mvc.perform(post("/api/claims/" + claim + "/stage").with(httpBasic(user, PW))
            .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    String stage(long claim) { return jdbc.queryForObject("select stage from claim where id=?", String.class, claim); }

    // ---- cover on the admission date
    @Test
    void memberInForceCanRegister() {
        long company = one("select company_id from branch where code=?", "HYD1");
        long user = one("select id from app_user where username=?", "desk1");
        Map<String, Object> r = service.register(company, user, branch(), member("DEV-A1"), ADMISSION);
        assertEquals("REGISTERED", r.get("stage"));
    }

    @Test
    void memberNotInForceIsRefused() {
        long company = one("select company_id from branch where code=?", "HYD1");
        long user = one("select id from app_user where username=?", "desk1");
        long before = one("select count(*) from claim where ?='x'", "x");
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> service.register(company, user, branch(), member("DEV-A-OLD"), ADMISSION));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.getStatusCode());
        assertEquals(before, one("select count(*) from claim where ?='x'", "x"));
    }

    // ---- isolation
    @Test
    void otherCompanyGetsNotFound() throws Exception {
        long claim = register("DEV-A1");
        mvc.perform(get("/api/claims/" + claim).with(httpBasic("desk1", PW))).andExpect(status().isOk());
        mvc.perform(get("/api/claims/" + claim).with(httpBasic("otherdesk", PW))).andExpect(status().isNotFound());
        move("otherdesk", claim, "UNDER_REVIEW", null).andExpect(status().isNotFound());
        assertEquals("REGISTERED", stage(claim));
    }

    @Test
    void insurerViewerSeesOnlyOwnInsurer() throws Exception {
        long a = register("DEV-A1"), b = register("DEV-B1");
        mvc.perform(get("/api/claims/" + a).with(httpBasic("viewerA", PW))).andExpect(status().isOk());
        mvc.perform(get("/api/claims/" + b).with(httpBasic("viewerA", PW))).andExpect(status().isNotFound());
    }

    // ---- numbering
    @Test
    void twentyParallelRegistrationsGetConsecutiveNumbers() throws Exception {
        long company = one("select company_id from branch where code=?", "HYD1");
        long user = one("select id from app_user where username=?", "desk1");
        long b = branch(), m = member("DEV-A1");
        ExecutorService pool = Executors.newFixedThreadPool(20);
        List<Future<Map<String, Object>>> fs = new ArrayList<>();
        for (int i = 0; i < 20; i++) fs.add(pool.submit(() -> service.register(company, user, b, m, ADMISSION)));
        TreeSet<Integer> seq = new TreeSet<>();
        for (var f : fs) {
            String n = (String) f.get().get("claimNumber");
            seq.add(Integer.parseInt(n.substring(n.lastIndexOf('/') + 1)));
        }
        pool.shutdown();
        assertEquals(20, seq.size());
        assertEquals(19, seq.last() - seq.first());
    }

    // ---- stages
    @Test
    void allowedMoveIsAcceptedAndRecorded() throws Exception {
        long claim = register("DEV-A1");
        move("desk1", claim, "UNDER_REVIEW", null).andExpect(status().isOk());
        assertEquals("UNDER_REVIEW", stage(claim));
        assertEquals(1L, jdbc.queryForObject("""
            select count(*) from claim_stage_history h where h.claim_id=? and h.to_stage='UNDER_REVIEW'
            and h.changed_by=(select id from app_user where username='desk1') and h.changed_at is not null""", Long.class, claim));
    }

    @Test
    void disallowedMoveIsRefusedAndStageUnchanged() throws Exception {
        long claim = register("DEV-A1");
        move("smo1", claim, "FINALLY_APPROVED", null).andExpect(status().isConflict());
        assertEquals("REGISTERED", stage(claim));
        assertEquals(1L, jdbc.queryForObject("select count(*) from claim_stage_history where claim_id=?", Long.class, claim));
    }

    @Test
    void onlySeniorMedicalOfficerCanDenyAndReasonIsNeeded() throws Exception {
        long claim = register("DEV-A1");
        move("desk1", claim, "UNDER_REVIEW", null).andExpect(status().isOk());
        move("mo1", claim, "DENIED", "not covered").andExpect(status().isForbidden());
        move("smo1", claim, "DENIED", null).andExpect(status().isBadRequest());
        assertEquals("UNDER_REVIEW", stage(claim));
        move("smo1", claim, "DENIED", "not covered").andExpect(status().isOk());
        assertEquals("DENIED", stage(claim));
    }
}
