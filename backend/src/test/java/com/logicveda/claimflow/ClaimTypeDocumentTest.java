package com.logicveda.claimflow;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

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

/** The required-document list belongs to the claim type: another type has its own list and its own gate. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Testcontainers
class ClaimTypeDocumentTest {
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
    ResultActions upload(long claim, String type) throws Exception {
        return mvc.perform(multipart("/api/claims/" + claim + "/documents").file(new MockMultipartFile("file", "x.pdf", "application/pdf", PDF))
            .param("docType", type).with(httpBasic("desk1", PW)));
    }
    long finalApproved(String claimType) throws Exception {
        String b = send("desk1", "/api/claims", "{\"memberPk\":%d,\"branchId\":%d,\"admissionDate\":\"2026-12-01\"%s}"
            .formatted(one("select id from member where member_id=?", "DEV-A1"), one("select id from branch where code=?", "HYD1"),
                claimType == null ? "" : ",\"claimType\":\"" + claimType + "\""))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(b, "$.id")).longValue();
        String base = "/api/claims/" + id;
        send("desk1", base + "/stage", "{\"toStage\":\"UNDER_REVIEW\"}").andExpect(status().isOk());
        send("mo1", base + "/approve", "{\"amountPaise\":1000000}").andExpect(status().isOk());
        send("desk1", base + "/stage", "{\"toStage\":\"FINAL_BILL_RECEIVED\"}").andExpect(status().isOk());
        send("desk1", base + "/bill", "{\"lines\":[{\"category\":\"PHARMACY\",\"description\":\"Medicines\",\"billedPaise\":100000}]}").andExpect(status().isOk());
        send("mo1", base + "/final-approve", "{}").andExpect(status().isOk());
        return id;
    }

    @Test
    void eachClaimTypeHasItsOwnRequiredList() throws Exception {
        mvc.perform(post("/api/admin/required-documents?claimType=PLANNED").with(httpBasic("admin1", PW))
            .contentType("text/plain").content("Planned admission letter")).andExpect(status().isOk());
        mvc.perform(get("/api/claim-types").with(httpBasic("desk1", PW))).andExpect(jsonPath("$[1]").value("PLANNED"));

        send("desk1", "/api/claims", "{\"memberPk\":%d,\"branchId\":%d,\"admissionDate\":\"2026-12-01\",\"claimType\":\"NOPE\"}"
            .formatted(one("select id from member where member_id=?", "DEV-A1"), one("select id from branch where code=?", "HYD1")))
            .andExpect(status().isUnprocessableEntity()).andExpect(status().reason("unknown claim type"));

        long planned = finalApproved("PLANNED");
        send("desk1", "/api/claims/" + planned + "/stage", "{\"toStage\":\"CLOSED\"}").andExpect(status().isConflict())
            .andExpect(status().reason("required documents missing: Planned admission letter"));
        upload(planned, "Discharge summary").andExpect(status().isBadRequest());   // not on this type's list
        upload(planned, "Planned admission letter").andExpect(status().isOk());
        send("desk1", "/api/claims/" + planned + "/stage", "{\"toStage\":\"CLOSED\"}").andExpect(status().isOk());

        long cashless = finalApproved(null);                                         // the default type keeps its own two
        send("desk1", "/api/claims/" + cashless + "/stage", "{\"toStage\":\"CLOSED\"}").andExpect(status().isConflict());
        upload(cashless, "Planned admission letter").andExpect(status().isBadRequest());
    }
}