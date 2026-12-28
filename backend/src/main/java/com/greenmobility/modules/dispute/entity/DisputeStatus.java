package com.greenmobility.modules.dispute.entity;

public enum DisputeStatus {
    OPEN,
    INVESTIGATING,
    RESOLVED_REFUNDED,
    RESOLVED_COMPENSATED,
    RESOLVED_NO_ACTION,
    REJECTED;

    public boolean isTerminal() {
        return this == RESOLVED_REFUNDED
                || this == RESOLVED_COMPENSATED
                || this == RESOLVED_NO_ACTION
                || this == REJECTED;
    }
}
