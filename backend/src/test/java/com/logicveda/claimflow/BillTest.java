package com.logicveda.claimflow;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
class BillTest {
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

    void setUp() {
        jdbc.update("update member set room_limit_type='AMOUNT', room_limit_value=3000, copay_pct=10 where member_id='DEV-A1'");
        jdbc.update("insert into non_payable_item(company_id,name_key,name) select company_id,'gloves, masks','Gloves, masks' from organisation where name like 'Arogya%' on conflict do nothing");
    }
    ResultActions call(String user, String url, String json) throws Exception {
        return mvc.perform(post(url).with(httpBasic(user, PW)).contentType(MediaType.APPLICATION_JSON).content(json == null ? "{}" : json));
    }
    /** Registers, approves and moves a claim to FINAL_BILL_RECEIVED. */
    long claimAtBill(String admission) throws Exception {
        long member = one("select id from member where member_id=?", "DEV-A1"), branch = one("select id from branch where code=?", "HYD1");
        String body = call("desk1", "/api/claims", "{\"memberPk\":%d,\"branchId\":%d,\"admissionDate\":\"%s\"}".formatted(member, branch, admission))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();
        call("desk1", "/api/claims/" + id + "/stage", "{\"toStage\":\"UNDER_REVIEW\"}").andExpect(status().isOk());
        call("mo1", "/api/claims/" + id + "/approve", "{\"amountPaise\":1000000}").andExpect(status().isOk());
        call("desk1", "/api/claims/" + id + "/stage", "{\"toStage\":\"FINAL_BILL_RECEIVED\"}").andExpect(status().isOk());
        return id;
    }
    long finalOf(long claim) throws Exception {
        String b = call("desk1", "/api/claims/" + claim + "/bill", BILL).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(b, "$.final_paise")).longValue();
    }

    @Test
    void ruleDependsOnInsurerAndAdmissionDate() throws Exception {
        setUp();
        long insurer = one("select id from insurer where name=?", "Insurer A (dev)");
        call("admin1", "/api/admin/room-rules", "{\"insurerId\":%d,\"rule\":\"DIFFERENCE_ONLY\",\"effectiveFrom\":\"2026-12-01\"}".formatted(insurer))
            .andExpect(status().isOk());
        assertEquals(4_626_000, finalOf(claimAtBill("2026-11-30")));   // before the change: proportionate
        assertEquals(6_246_000, finalOf(claimAtBill("2026-12-01")));   // from 1 December: difference only
    }

    @Test
    void finalApprovalReplacesHoldWithFinalAmount() throws Exception {
        setUp();
        long fam = one("select family_id from member where member_id=?", "DEV-A1");
        long balanceBefore = one("select balance_paise from member_family where id=?", fam);
        long heldBefore = one("select held_paise from member_family where id=?", fam);
        long claim = claimAtBill("2026-11-30");
        long fin = finalOf(claim);
        call("desk1", "/api/claims/" + claim + "/stage", "{\"toStage\":\"FINALLY_APPROVED\"}").andExpect(status().isBadRequest());
        call("mo1", "/api/claims/" + claim + "/final-approve", null).andExpect(status().isOk());
        assertEquals(balanceBefore - fin, one("select balance_paise from member_family where id=?", fam));
        assertEquals(heldBefore, one("select held_paise from member_family where id=?", fam));
        mvc.perform(get("/api/claims/" + claim + "/bill").with(httpBasic("otherdesk", PW))).andExpect(status().isNotFound());
    }
}