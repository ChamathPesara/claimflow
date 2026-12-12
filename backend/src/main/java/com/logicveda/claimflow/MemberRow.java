package com.logicveda.claimflow;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

class MemberRow {
    int rowNo; String memberId = "", policyNo, insurer, corporate, corporateKey, name, mobile,
        relation, roomType, familyKey, raw, insurerRaw, empRaw;
    LocalDate dob, start, end; boolean dobApprox; Long siPaise; BigDecimal roomValue; int copay;
    List<String> notes = new ArrayList<>(); String error;
    MemberRow fail(String why) { error = why; return this; }
}
