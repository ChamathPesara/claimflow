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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Testcontainers
class DocumentTest {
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
    ResultActions upload(String user, long claim, String type, String name, byte[] data) throws Exception {
        return mvc.perform(multipart("/api/claims/" + claim + "/documents").file(new MockMultipartFile("file", name, "application/octet-stream", data))
            .param("docType", type).with(httpBasic(user, PW)));
    }
    long newClaim() throws Exception {
        String b = send("desk1", "/api/claims", "{\"memberPk\":%d,\"branchId\":%d,\"admissionDate\":\"2026-12-01\"}"
            .formatted(one("select id from member where member_id=?", "DEV-A1"), one("select id from branch where code=?", "HYD1")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(b, "$.id")).longValue();
    }

    @Test
    void realPdfIsAcceptedAndOtherCompanyCannotSeeIt() throws Exception {
        long c = newClaim();
        upload("desk1", c, "Discharge summary", "ds.pdf", PDF).andExpect(status().isOk());
        mvc.perform(get("/api/claims/" + c + "/documents").with(httpBasic("desk1", PW)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.required[0].present").value(true));
        mvc.perform(get("/api/claims/" + c + "/documents").with(httpBasic("otherdesk", PW))).andExpect(status().isNotFound());
    }

    @Test
    void fileIsJudgedByContentNotName() throws Exception {
        long c = newClaim();
        upload("desk1", c, "Other", "bill.pdf", new byte[]{'M', 'Z', 0, 1, 2, 3}).andExpect(status().isUnsupportedMediaType());
        upload("desk1", c, "Other", "scan.pdf", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1}).andExpect(status().isUnsupportedMediaType());
        upload("desk1", c, "Other", "photo.jpg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1}).andExpect(status().isOk());
    }

    @Test
    void fileOverFifteenMegabytesIsRefused() throws Exception {
        long c = newClaim();
        byte[] big = new byte[15 * 1024 * 1024 + 1];
        System.arraycopy(PDF, 0, big, 0, PDF.length);
        upload("desk1", c, "Other", "big.pdf", big).andExpect(status().isPayloadTooLarge());
    }

    @Test
    void claimCannotBeClosedUntilRequiredDocumentsArePresent() throws Exception {
        long c = newClaim();
        String base = "/api/claims/" + c;
        send("desk1", base + "/stage", "{\"toStage\":\"UNDER_REVIEW\"}").andExpect(status().isOk());
        send("mo1", base + "/approve", "{\"amountPaise\":1000000}").andExpect(status().isOk());
        send("desk1", base + "/stage", "{\"toStage\":\"FINAL_BILL_RECEIVED\"}").andExpect(status().isOk());
        send("desk1", base + "/bill", "{\"lines\":[{\"category\":\"PHARMACY\",\"description\":\"Medicines\",\"billedPaise\":100000}]}").andExpect(status().isOk());
        send("mo1", base + "/final-approve", "{}").andExpect(status().isOk());
        send("desk1", base + "/stage", "{\"toStage\":\"CLOSED\"}").andExpect(status().isConflict());
        upload("desk1", c, "Discharge summary", "ds.pdf", PDF).andExpect(status().isOk());
        send("desk1", base + "/stage", "{\"toStage\":\"CLOSED\"}").andExpect(status().isConflict());
        upload("desk1", c, "Final bill with break-up", "bill.pdf", PDF).andExpect(status().isOk());
        send("desk1", base + "/stage", "{\"toStage\":\"CLOSED\"}").andExpect(status().isOk());
    }
}
