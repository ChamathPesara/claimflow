package com.logicveda.claimflow;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Component
public class MemberLoadJob {
    private final MemberLoadService service;
    public MemberLoadJob(MemberLoadService service) { this.service = service; }

    @Async
    public void start(long runId, long companyId, byte[] data) {
        try { service.execute(runId, companyId, data); }
        catch (Exception e) { service.fail(runId, e.getClass().getSimpleName()); }
    }
}
