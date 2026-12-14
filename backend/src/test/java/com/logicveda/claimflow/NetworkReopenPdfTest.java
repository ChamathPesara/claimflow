package com.logicveda.claimflow;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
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
class NetworkReopenPdfTest {
    @Container @ServiceConnection
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine");
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    static final String PW = "Dev#12345";
    static final byte[] PDF = "%PDF-1.4 test".getBytes(StandardCharsets.UTF_8);

    long one(String sql, Object a) { return jdbc.queryForObject(sql, Long.class, a); }
    ResultActions send(String user, String url, String json) throws Exception {
        return mvc.perform(post(url).with(httpBasic(user, PW)).contentType(MediaType.APPLICATION_JSON).content(json));
    }
    String claimBody(String extra) {
        return "{\"memberPk\":%d,\"branchId\":%d,\"admissionDate\":\"2026-12-01\"%s}".formatted(
            one("select id from member where member_id=?", "DEV-A1"), one("select id from branch where code=?", "HYD1"), extra);
    }
    long approvedClaim() throws Exception {
        String b = send("desk1", "/api/claims", claimBody("")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(b, "$.id")).longValue();
        String base = "/api/claims/" + id;
        send("desk1", base + "/stage", "{\"toStage\":\"UNDER_REVIEW\"}").andExpect(status().isOk());
        send("mo1", base + "/approve", "{\"amountPaise\":1000000}").andExpect(status().isOk());
        send("desk1", base + "/stage", "{\"toStage\":\"FINAL_BILL_RECEIVED\"}").andExpect(status().isOk());
        send("desk1", base + "/bill", "{\"lines\":[{\"category\":\"PHARMACY\",\"description\":\"Medicines\",\"billedPaise\":100000}]}").andExpect(status().isOk());
        send("mo1", base + "/final-approve", "{}").andExpect(status().isOk());
        return id;
    }
    long closedClaim() throws Exception {
        long id = approvedClaim();
        for (String t : new String[]{"Discharge summary", "Final bill with break-up"})
            mvc.perform(multipart("/api/claims/" + id + "/documents").file(new MockMultipartFile("file", "x.pdf", "application/pdf", PDF))
                .param("docType", t).with(httpBasic("desk1", PW))).andExpect(status().isOk());
        send("desk1", "/api/claims/" + id + "/stage", "{\"toStage\":\"CLOSED\"}").andExpect(status().isOk());
        return id;
    }

    @Test
    void registrationNeedsANetworkHospitalOnceTheListExists() throws Exception {
        long company = one("select company_id from branch where code=?", "HYD1");
        jdbc.update("insert into hospital(company_id,name,name_key,active) values(?,'Test Network Hospital','test network hospital',true),(?,'Old Hospital','old hospital',false)", company, company);
        try {
            long good = one("select id from hospital where name=?", "Test Network Hospital"), old = one("select id from hospital where name=?", "Old Hospital");
            send("desk1", "/api/claims", claimBody("")).andExpect(status().isUnprocessableEntity());
            send("desk1", "/api/claims", claimBody(",\"hospitalId\":" + old)).andExpect(status().isUnprocessableEntity());
            send("desk1", "/api/claims", claimBody(",\"hospitalId\":" + good + ",\"diagnosis\":\"Test\"")).andExpect(status().isOk());
        } finally { jdbc.update("update hospital set active=false"); }
    }

    @Test
    void closedClaimCanBeReopenedWithinFifteenDaysByASeniorOfficer() throws Exception {
        long fam = one("select family_id from member where member_id=?", "DEV-A1");
        long before = one("select balance_paise from member_family where id=?", fam);
        long id = closedClaim();
        String url = "/api/claims/" + id + "/reopen";
        send("mo1", url, "{\"reason\":\"x\"}").andExpect(status().isForbidden());
        send("smo1", url, "{\"reason\":\"\"}").andExpect(status().isBadRequest());
        send("smo1", url, "{\"reason\":\"hospital sent a corrected bill\"}").andExpect(status().isOk());
        assertEquals("UNDER_REVIEW", jdbc.queryForObject("select stage from claim where id=?", String.class, id));
        assertEquals(before, one("select balance_paise from member_family where id=?", fam));
    }

    @Test
    void reopeningAfterFifteenDaysIsRefused() throws Exception {
        long id = closedClaim();
        jdbc.update("update claim set closed_at = now() - interval '16 days' where id=?", id);
        send("smo1", "/api/claims/" + id + "/reopen", "{\"reason\":\"late\"}").andExpect(status().isConflict());
    }

    @Test
    void printedDocumentsAreRealPdfsAndRespectIsolation() throws Exception {
        long id = approvedClaim();
        for (String p : new String[]{"authorisation.pdf", "bill-sheet.pdf"}) {
            byte[] b = mvc.perform(get("/api/claims/" + id + "/" + p).with(httpBasic("desk1", PW)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            assertEquals("%PDF", new String(b, 0, 4, StandardCharsets.US_ASCII));
            mvc.perform(get("/api/claims/" + id + "/" + p).with(httpBasic("otherdesk", PW))).andExpect(status().isNotFound());
        }
    }
}
