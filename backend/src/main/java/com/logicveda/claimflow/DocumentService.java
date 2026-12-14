package com.logicveda.claimflow;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DocumentService {
    static final List<String> DEFAULTS = List.of("Discharge summary", "Final bill with break-up");
    static final long MAX_BYTES = 15L * 1024 * 1024;
    private final JdbcTemplate jdbc;
    public DocumentService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }

    List<String> required(long companyId, String claimType) {
        List<String> l = jdbc.queryForList("select name from required_document where company_id=? and claim_type=? order by id",
            String.class, companyId, claimType);
        return l.isEmpty() ? DEFAULTS : l;
    }

    /** Required document types with no file yet. */
    public List<String> missing(long companyId, long claimId) {
        String type = jdbc.queryForObject("select claim_type from claim where company_id=? and id=?", String.class, companyId, claimId);
        Set<String> have = new HashSet<>();
        for (String t : jdbc.queryForList("select doc_type from claim_document where company_id=? and claim_id=?", String.class, companyId, claimId))
            have.add(t.toLowerCase());
        return required(companyId, type).stream().filter(n -> !have.contains(n.toLowerCase())).toList();
    }

    /** What the file really is, from its first bytes, not from its name. Null if not PDF, JPEG or PNG. */
    static String detect(byte[] d) {
        if (d.length >= 5 && d[0] == '%' && d[1] == 'P' && d[2] == 'D' && d[3] == 'F' && d[4] == '-') return "application/pdf";
        if (d.length >= 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) return "image/jpeg";
        if (d.length >= 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G'
            && d[4] == 0x0D && d[5] == 0x0A && d[6] == 0x1A && d[7] == 0x0A) return "image/png";
        return null;
    }

    @Transactional
    public Map<String, Object> upload(AppUser u, long claimId, String docType, String fileName, byte[] data) {
        if (!Set.of("DESK_EXECUTIVE", "MEDICAL_OFFICER", "SENIOR_MEDICAL_OFFICER").contains(u.role()))
            throw err(HttpStatus.FORBIDDEN, "your role cannot attach documents");
        List<Map<String, Object>> rows = jdbc.queryForList(
            "select stage, branch_id, claim_type from claim where company_id=? and id=?", u.companyId(), claimId);
        if (rows.isEmpty() || !u.branchIds().contains(((Number) rows.get(0).get("branch_id")).longValue()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String stage = (String) rows.get(0).get("stage");
        if (stage.equals("CLOSED") || stage.equals("CANCELLED")) throw err(HttpStatus.CONFLICT, "no documents can be added to a " + stage + " claim");
        List<String> allowed = new ArrayList<>(required(u.companyId(), (String) rows.get(0).get("claim_type")));
        allowed.add("Other");
        String chosen = allowed.stream().filter(a -> a.equalsIgnoreCase(docType == null ? "" : docType.trim())).findFirst()
            .orElseThrow(() -> err(HttpStatus.BAD_REQUEST, "document type must be one of: " + String.join(", ", allowed)));
        if (data.length == 0) throw err(HttpStatus.BAD_REQUEST, "the file is empty");
        if (data.length > MAX_BYTES) throw err(HttpStatus.PAYLOAD_TOO_LARGE, "file is larger than 15 MB");
        String real = detect(data);
        if (real == null) throw err(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "only PDF, JPEG and PNG files are accepted; the content of this file is something else");
        String name = (fileName == null ? "file" : fileName).replaceAll(".*[\\\\/]", "").replaceAll("\\p{Cntrl}", "");
        if (name.length() > 200) name = name.substring(name.length() - 200);
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase();
        String byName = switch (ext) { case "pdf" -> "application/pdf"; case "jpg", "jpeg" -> "image/jpeg"; case "png" -> "image/png"; default -> null; };
        if (byName != null && !byName.equals(real))
            throw err(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "the file name says ." + ext + " but the content is " + real);
        long id = jdbc.queryForObject("""
            insert into claim_document(company_id,claim_id,doc_type,file_name,content_type,size_bytes,content,uploaded_by)
            values(?,?,?,?,?,?,?,?) returning id""", Long.class, u.companyId(), claimId, chosen, name, real, (long) data.length, data, u.id());
        return Map.of("id", id, "docType", chosen, "fileName", name, "contentType", real, "sizeBytes", data.length);
    }
}
