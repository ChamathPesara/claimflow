package com.logicveda.claimflow;

import java.io.IOException;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class DocumentController {
    private final DocumentService docs;
    private final JdbcTemplate jdbc;
    public DocumentController(DocumentService d, JdbcTemplate j) { docs = d; jdbc = j; }

    private String claimType(AppUser u, long claimId) {   // 404 for another company or insurer
        List<String> t = jdbc.queryForList("select claim_type from claim where company_id=? and id=? and (?::bigint is null or insurer_id=?)",
            String.class, u.companyId(), claimId, u.insurerId(), u.insurerId());
        if (t.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return t.get(0);
    }

    @PostMapping("/api/claims/{id}/documents")
    public Map<String, Object> upload(@AuthenticationPrincipal AppUser u, @PathVariable long id,
                                      @RequestParam String docType, @RequestParam("file") MultipartFile file) throws IOException {
        return docs.upload(u, id, docType, file.getOriginalFilename(), file.getBytes());
    }

    @GetMapping("/api/claims/{id}/documents")
    public Map<String, Object> list(@AuthenticationPrincipal AppUser u, @PathVariable long id) {
        String type = claimType(u, id);
        List<String> missing = docs.missing(u.companyId(), id);
        List<Map<String, Object>> req = new ArrayList<>();
        for (String n : docs.required(u.companyId(), type)) req.add(Map.of("name", n, "present", !missing.contains(n)));
        return Map.of("required", req, "documents", jdbc.queryForList("""
            select id,doc_type,file_name,content_type,size_bytes,uploaded_by,uploaded_at from claim_document
            where company_id=? and claim_id=? order by id""", u.companyId(), id));
    }

    @GetMapping("/api/claims/{id}/documents/{docId}/file")
    public ResponseEntity<byte[]> file(@AuthenticationPrincipal AppUser u, @PathVariable long id, @PathVariable long docId) {
        claimType(u, id);
        List<Map<String, Object>> r = jdbc.queryForList(
            "select file_name,content_type,content from claim_document where company_id=? and claim_id=? and id=?", u.companyId(), id, docId);
        if (r.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType((String) r.get(0).get("content_type")))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename((String) r.get(0).get("file_name")).build().toString())
            .body((byte[]) r.get(0).get("content"));
    }

    /** One document name per line; replaces the list for the claim type (default CASHLESS, the only type in Release 1.0 scope). */
    @PostMapping(value = "/api/admin/required-documents", consumes = "text/plain")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> setRequired(@AuthenticationPrincipal AppUser u, @RequestBody String text,
                                           @RequestParam(defaultValue = "CASHLESS") String claimType) {
        if (!claimType.matches("[A-Z_]{3,30}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "claim type must be capital letters and underscores");
        jdbc.update("delete from required_document where company_id=? and claim_type=?", u.companyId(), claimType);
        int n = 0;
        for (String line : text.split("\\R")) if (!line.isBlank())
            n += jdbc.update("insert into required_document(company_id,claim_type,name) values(?,?,?) on conflict do nothing", u.companyId(), claimType, line.trim());
        return Map.of("count", n);
    }

    /** Claim types that can be chosen at registration: cashless, plus any type that has a required-document list. */
    @GetMapping("/api/claim-types")
    public List<String> claimTypes(@AuthenticationPrincipal AppUser u) {
        Set<String> t = new TreeSet<>(jdbc.queryForList("select distinct claim_type from required_document where company_id=?", String.class, u.companyId()));
        t.add("CASHLESS");
        return new ArrayList<>(t);
    }
}
