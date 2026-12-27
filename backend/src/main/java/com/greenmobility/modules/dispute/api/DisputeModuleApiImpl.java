package com.greenmobility.modules.dispute.api;

import com.greenmobility.modules.dispute.dto.DisputeDtos;
import com.greenmobility.modules.dispute.service.DisputeService;
import org.springframework.stereotype.Service;

@Service
public class DisputeModuleApiImpl implements DisputeModuleApi {

    private final DisputeService disputeService;

    public DisputeModuleApiImpl(DisputeService disputeService) {
        this.disputeService = disputeService;
    }

    @Override
    public DisputeDtos.DisputeSummaryStatsDto getSummaryStats() {
        return disputeService.getSummaryStats();
    }
}
