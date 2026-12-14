package com.logicveda.claimflow;

import java.util.List;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class PdfController {
    private final PdfService pdf;
    private final JdbcTemplate jdbc;
    public PdfController(PdfService p, JdbcTemplate j) { pdf = p; jdbc = j; }

    private void access(AppUser u, long id) {   // 404 for another company or insurer
        List<Long> r = jdbc.queryForList("select id from claim where company_id=? and id=? and (?::bigint is null or insurer_id=?)",
            Long.class, u.companyId(), id, u.insurerId(), u.insurerId());
        if (r.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    private ResponseEntity<byte[]> ok(byte[] b, String name) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(name).build().toString()).body(b);
    }

    @GetMapping("/api/claims/{id}/authorisation.pdf")
    public ResponseEntity<byte[]> letter(@AuthenticationPrincipal AppUser u, @PathVariable long id) {
        access(u, id); return ok(pdf.authorisation(u.companyId(), id), "authorisation-letter.pdf");
    }

    @GetMapping("/api/claims/{id}/bill-sheet.pdf")
    public ResponseEntity<byte[]> sheet(@AuthenticationPrincipal AppUser u, @PathVariable long id) {
        access(u, id); return ok(pdf.billSheet(u.companyId(), id), "final-bill-processing-sheet.pdf");
    }
}
