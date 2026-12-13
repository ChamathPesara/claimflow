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
class ApprovalTest {
    @Container @ServiceConnection
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ClaimService claims;
    @Autowired StageService stages;
    @Autowired ApprovalService approvals;
    @Autowired JdbcTemplate jdbc;
    static final String PW = "Dev#12345";
    static final LocalDate ADMISSION = LocalDate.of(2026, 12, 1);

    long one(String sql, Object arg) { return jdbc.queryForObject(sql, Long.class, arg); }
    long member(String id) { return one("select id from member where member_id=?", id); }
    long family(String memberId) { return one("select family_id from member where member_id=?", memberId); }
    long held(long family) { return one("select held_paise from member_family where id=?", family); }
    long branch() { return one("select id from branch where code=?", "HYD1"); }
    AppUser user(String name, String role) {
        return new AppUser(one("select id from app_user where username=?", name),
            one("select company_id from app_user where username=?", name), name, "", role, null, List.of(branch()), true);
    }

    long register(String memberId) throws Exception {
        String body = mvc.perform(post("/api/claims").with(httpBasic("desk1", PW)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberPk\":%d,\"branchId\":%d,\"admissionDate\":\"%s\"}".formatted(member(memberId), branch(), ADMISSION)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }
    ResultActions move(String user, long claim, String to, String reason) throws Exception {
        return mvc.perform(post("/api/claims/" + claim + "/stage").with(httpBasic(user, PW)).contentType(MediaType.APPLICATION_JSON)
            .content("{\"toStage\":\"%s\",\"reason\":%s}".formatted(to, reason == null ? "null" : "\"" + reason + "\"")));
    }
    ResultActions approve(String user, long claim, long paise) throws Exception {
        return mvc.perform(post("/api/claims/" + claim + "/approve").with(httpBasic(user, PW))
            .contentType(MediaType.APPLICATION_JSON).content("{\"amountPaise\":" + paise + "}"));
    }
    long underReview(String memberId) throws Exception {
        long c = register(memberId);
        move("desk1", c, "UNDER_REVIEW", null).andExpect(status().isOk());
        return c;
    }
    String view(long claim) throws Exception {
        return mvc.perform(get("/api/claims/" + claim).with(httpBasic("desk1", PW))).andReturn().getResponse().getContentAsString();
    }

    @Test
    void approvalIsHeldAndSecondClaimSeesReducedBalance() throws Exception {
        long fam = family("DEV-A1"), before = held(fam);
        long c1 = underReview("DEV-A1");
        approve("mo1", c1, 5_000_000).andExpect(status().isOk());
        assertEquals(before + 5_000_000, held(fam));
        long c2 = register("DEV-A1");
        assertEquals(30_000_000 - held(fam), ((Number) JsonPath.read(view(c2), "$.available_paise")).longValue());
    }

    @Test
    void twoApprovalsAtOnceCannotExceedSumInsured() throws Exception {
        long company = one("select company_id from app_user where username=?", "desk1");
        AppUser desk = user("desk1", "DESK_EXECUTIVE"), mo = user("mo1", "MEDICAL_OFFICER");
        long[] ids = new long[2];
        for (int i = 0; i < 2; i++) {
            ids[i] = (Long) claims.register(company, desk.id(), branch(), member("DEV-B1"), ADMISSION).get("id");
            stages.move(desk, ids[i], "UNDER_REVIEW", null);
        }
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Object>> fs = new ArrayList<>();
        for (long id : ids) fs.add(pool.submit(() -> { go.await(); return approvals.approve(mo, id, 20_000_000); }));
        go.countDown();
        int ok = 0, refused = 0;
        for (var f : fs) {
            try { f.get(); ok++; }
            catch (ExecutionException e) {
                assertEquals(HttpStatus.CONFLICT, ((ResponseStatusException) e.getCause()).getStatusCode());
                refused++;
            }
        }
        pool.shutdown();
        assertEquals(1, ok);
        assertEquals(1, refused);
        assertEquals(20_000_000, held(family("DEV-B1")));
    }

    @Test
    void totalAboveTwoLakhNeedsSeniorOfficer() throws Exception {
        long c = underReview("DEV-A1");
        approve("mo1", c, 20_000_001).andExpect(status().isForbidden());
        approve("smo1", c, 20_000_001).andExpect(status().isOk());
    }

    @Test
    void denialReleasesHoldAndInitialApprovalNeedsAmount() throws Exception {
        long fam = family("DEV-A1"), before = held(fam);
        long c = underReview("DEV-A1");
        move("mo1", c, "INITIALLY_APPROVED", null).andExpect(status().isBadRequest());
        approve("mo1", c, 1_000_000).andExpect(status().isOk());
        assertEquals(before + 1_000_000, held(fam));
        move("desk1", c, "FINAL_BILL_RECEIVED", null).andExpect(status().isOk());
        move("smo1", c, "DENIED", "test").andExpect(status().isOk());
        assertEquals(before, held(fam));
    }

    @Test
    void enhancementAddsToHeldAmount() throws Exception {
        long fam = family("DEV-A1"), before = held(fam);
        long c = underReview("DEV-A1");
        approve("mo1", c, 1_000_000).andExpect(status().isOk());
        move("desk1", c, "ENHANCEMENT_REQUESTED", null).andExpect(status().isOk());
        approve("mo1", c, 500_000).andExpect(status().isOk());
        assertEquals(before + 1_500_000, held(fam));
        assertEquals(2L, one("select count(*) from claim_approval where claim_id=?", c));
    }

    @Test
    void responseTimeLeavesOutQueryTime() throws Exception {
        long c = register("DEV-A1");
        jdbc.update("update claim set created_at = now() - interval '30 minutes' where id=?", c);
        move("desk1", c, "UNDER_REVIEW", null).andExpect(status().isOk());
        move("mo1", c, "QUERY_RAISED", null).andExpect(status().isOk());
        jdbc.update("update claim set query_started_at = now() - interval '10 minutes' where id=?", c);
        move("desk1", c, "UNDER_REVIEW", null).andExpect(status().isOk());
        approve("mo1", c, 100_000).andExpect(status().isOk());
        double secs = ((Number) JsonPath.read(view(c), "$.response_seconds")).doubleValue();
        assertTrue(secs > 1190 && secs < 1215, "response seconds was " + secs);
    }
}
