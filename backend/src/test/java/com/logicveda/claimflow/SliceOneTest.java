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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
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

    long id(String sql, String arg) { return jdbc.queryForObject(sql, Long.class, arg); }

    long register(String insurerName) throws Exception {
        long branch = id("select id from branch where code=?", "HYD1");
        long insurer = id("select id from insurer where name=?", insurerName);
        String body = mvc.perform(post("/api/claims").with(httpBasic("desk1", PW))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"branchId\":%d,\"insurerId\":%d,\"admissionDate\":\"2026-12-01\"}".formatted(branch, insurer)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    @Test
    void otherCompanyGetsNotFound() throws Exception {
        long claim = register("Insurer A (dev)");
        mvc.perform(get("/api/claims/" + claim).with(httpBasic("desk1", PW))).andExpect(status().isOk());
        mvc.perform(get("/api/claims/" + claim).with(httpBasic("otherdesk", PW))).andExpect(status().isNotFound());
    }

    @Test
    void insurerViewerSeesOnlyOwnInsurer() throws Exception {
        long a = register("Insurer A (dev)");
        long b = register("Insurer B (dev)");
        mvc.perform(get("/api/claims/" + a).with(httpBasic("viewerA", PW))).andExpect(status().isOk());
        mvc.perform(get("/api/claims/" + b).with(httpBasic("viewerA", PW))).andExpect(status().isNotFound());
    }

    @Test
    void twentyParallelRegistrationsGetConsecutiveNumbers() throws Exception {
        long company = id("select company_id from branch where code=?", "HYD1");
        long user = id("select id from app_user where username=?", "desk1");
        long branch = id("select id from branch where code=?", "HYD1");
        long insurer = id("select id from insurer where name=?", "Insurer A (dev)");
        ExecutorService pool = Executors.newFixedThreadPool(20);
        List<Future<Map<String, Object>>> fs = new ArrayList<>();
        for (int i = 0; i < 20; i++)
            fs.add(pool.submit(() -> service.register(company, user, branch, insurer, LocalDate.now())));
        TreeSet<Integer> seq = new TreeSet<>();
        for (var f : fs) {
            String n = (String) f.get().get("claimNumber");
            seq.add(Integer.parseInt(n.substring(n.lastIndexOf('/') + 1)));
        }
        pool.shutdown();
        assertEquals(20, seq.size());
        assertEquals(19, seq.last() - seq.first());
    }
}
