package com.logicveda.claimflow;

import java.io.IOException;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/member-load")
@PreAuthorize("hasRole('ADMIN')")
public class MemberLoadController {
    private final MemberLoadService service;
    private final MemberLoadJob job;
    private final JdbcTemplate jdbc;
    public MemberLoadController(MemberLoadService s, MemberLoadJob j, JdbcTemplate jdbc) { service = s; job = j; this.jdbc = jdbc; }

    @PostMapping
    public Map<String, Object> start(@AuthenticationPrincipal AppUser u, @RequestParam("file") MultipartFile file) throws IOException {
        long run = service.createRun(u.companyId(), file.getOriginalFilename());
        job.start(run, u.companyId(), file.getBytes());
        return Map.of("runId", run, "status", "RUNNING");
    }

    @GetMapping("/{runId}")
    public Map<String, Object> status(@AuthenticationPrincipal AppUser u, @PathVariable long runId) {
        List<Map<String, Object>> r = jdbc.queryForList(
            "select id,status,total,loaded,corrected,left_out,error from load_run where company_id=? and id=?", u.companyId(), runId);
        if (r.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return r.get(0);
    }

    @GetMapping(value = "/{runId}/report.csv", produces = "text/csv")
    public String report(@AuthenticationPrincipal AppUser u, @PathVariable long runId) {
        status(u, runId);
        StringBuilder sb = new StringBuilder("row_no,member_id,status,message\n");
        jdbc.query("select row_no,member_id,status,message from load_row where company_id=? and run_id=? order by row_no",
            rs -> { sb.append(rs.getInt(1)).append(',').append(q(rs.getString(2))).append(',')
                .append(rs.getString(3)).append(',').append(q(rs.getString(4))).append('\n'); }, u.companyId(), runId);
        return sb.toString();
    }
    private static String q(String s) { return '"' + (s == null ? "" : s.replace("\"", "\"\"")) + '"'; }
}
