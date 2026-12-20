package com.logicveda.claimflow;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Testcontainers
class BillCorrectionTest {
    @Container @ServiceConnection
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine");
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    static final String PW = "Dev#12345";
    static final String BILL = """
        {"lines":[{"category":"ROOM","description":"Room rent","days":4,"ratePaise":500000},
        {"category":"PROFESSIONAL_FEES","description":"Surgeon fee","billedPaise":4500000},
        {"category":"CONSUMABLES","description":"Gloves, masks","billedPaise":185000},
        {"category":"PHARMACY","description":"Medicines","billedPaise":1240000}]}""";

    long one(String sql, Object a) { return jdbc.queryForObject(sql, Long.class, a); }
    ResultActions send(String user, String url, String json) throws Exception {
        return mvc.perform(post(url).with(httpBasic(user, PW)).contentType(MediaType.APPLICATION_JSON).content(json));
    }
    void setUp() {
        jdbc.update("delete from room_rule");
        jdbc.update("update member set room_limit_type='AMOUNT', room_limit_value=3000, copay_pct=10 where member_id='DEV-A1'");
        jdbc.update("insert into non_payable_item(company_id,name_key,name) select company_id,'gloves, masks','Gloves, masks' from organisation where name like 'Arogya%' on conflict do nothing");
    }
    void newRule() {
        jdbc.update("insert into room_rule(company_id,insurer_id,rule,effective_from) select company_id,id,'DIFFERENCE_ONLY','2026-12-01' from insurer where name='Insurer A (dev)'");
    }
    /** A claim admitted on 1 December with its bill entered under the old rule (no rule row yet). */
    long claimWithOldRuleBill() throws Exception {
        String b = send("desk1", "/api/claims", "{\"memberPk\":%d,\"branchId\":%d,\"admissionDate\":\"2026-12-01\"}"
            .formatted(one("select id from member where member_id=?", "DEV-A1"), one("select id from branch where code=?", "HYD1")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(b, "$.id")).longValue();
        String base = "/api/claims/" + id;
        send("desk1", base + "/stage", "{\"toStage\":\"UNDER_REVIEW\"}").andExpect(status().isOk());
        send("mo1", base + "/approve", "{\"amountPaise\":1000000}").andExpect(status().isOk());
        send("desk1", base + "/stage", "{\"toStage\":\"FINAL_BILL_RECEIVED\"}").andExpect(status().isOk());
        send("desk1", base + "/bill", BILL).andExpect(status().isOk()).andExpect(jsonPath("$.final_paise").value(4_626_000));
        return id;
    }
    long balance() { return one("select balance_paise from member_family where id=(select family_id from member where member_id=?)", "DEV-A1"); }

    @Test
    void listPreviewAndRecalculateBeforeFinalApproval() throws Exception {
        setUp();
        long id = claimWithOldRuleBill();
        newRule();
        mvc.perform(get("/api/bill-corrections").with(httpBasic("mo1", PW))).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.id==" + id + ")].should_be").value("DIFFERENCE_ONLY"));
        send("mo1", "/api/claims/" + id + "/recalculate-bill", "{\"preview\":true}").andExpect(status().isOk())
            .andExpect(jsonPath("$.oldFinalPaise").value(4_626_000)).andExpect(jsonPath("$.newFinalPaise").value(6_246_000))
            .andExpect(jsonPath("$.newPatientPaise").value(1_679_000));
        assertEquals(1L, one("select count(*) from bill where claim_id=?", id));        // a preview stores nothing
        send("mo1", "/api/claims/" + id + "/recalculate-bill", "{\"reason\":\"insurer wording from 1 December\"}")
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.final_paise").value(6_246_000))
            .andExpect(jsonPath("$.corrects_version").value(1));
        mvc.perform(get("/api/bill-corrections").with(httpBasic("mo1", PW))).andExpect(jsonPath("$[?(@.id==" + id + ")]").isEmpty());
        long before = balance();
        send("mo1", "/api/claims/" + id + "/final-approve", "{}").andExpect(status().isOk());
        assertEquals(before - 6_246_000, balance());
    }

    @Test
    void finalApprovedClaimIsCorrectedAndTheBalanceFollows() throws Exception {
        setUp();
        long start = balance();
        long id = claimWithOldRuleBill();
        send("mo1", "/api/claims/" + id + "/final-approve", "{}").andExpect(status().isOk());
        assertEquals(start - 4_626_000, balance());
        newRule();
        send("smo1", "/api/claims/" + id + "/recalculate-bill", "{\"reason\":\"corrected under new wording\"}").andExpect(status().isOk());
        assertEquals(start - 6_246_000, balance());
        assertEquals(6_246_000L, one("select final_approved_paise from claim where id=?", id));
        assertEquals(1L, one("select count(*) from claim_stage_history where claim_id=? and reason like 'bill recalculated%'", id));
    }

    @Test
    void roleReasonAndAlreadyCorrectChecks() throws Exception {
        setUp();
        long id = claimWithOldRuleBill();
        newRule();
        send("desk1", "/api/claims/" + id + "/recalculate-bill", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
        send("mo1", "/api/claims/" + id + "/recalculate-bill", "{\"reason\":\"\"}").andExpect(status().isBadRequest());
        send("mo1", "/api/claims/" + id + "/recalculate-bill", "{\"reason\":\"first\"}").andExpect(status().isOk());
        send("mo1", "/api/claims/" + id + "/recalculate-bill", "{\"reason\":\"again\"}").andExpect(status().isConflict());
        send("otherdesk", "/api/claims/" + id + "/recalculate-bill", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
    }
}
