package com.logicveda.claimflow;

import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class BillCorrectionController {
    record Recalc(String reason, Boolean preview) {}
    private final BillCorrectionService service;
    public BillCorrectionController(BillCorrectionService s) { service = s; }

    @GetMapping("/api/bill-corrections")
    public List<Map<String, Object>> list(@AuthenticationPrincipal AppUser u) { return service.affected(u); }

    @PostMapping("/api/claims/{id}/recalculate-bill")
    public Map<String, Object> recalculate(@AuthenticationPrincipal AppUser u, @PathVariable long id, @RequestBody Recalc r) {
        return service.recalculate(u, id, r.reason(), Boolean.TRUE.equals(r.preview()));
    }
}
