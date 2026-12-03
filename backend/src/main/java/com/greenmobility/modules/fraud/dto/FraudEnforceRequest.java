package com.greenmobility.modules.fraud.dto;

public class FraudEnforceRequest {
    /**
     * Supported actions:
     * WARN_DRIVER, FORCE_OFFLINE, FREEZE_WALLET, UNFREEZE_WALLET,
     * LOCK_ACCOUNT, UNLOCK_ACCOUNT, LOCK_AND_FREEZE
     */
    private String action;
    private String reason;
    private Boolean markResolved;

    public FraudEnforceRequest() {}

    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public Boolean getMarkResolved() { return markResolved; }
    public void setMarkResolved(Boolean markResolved) { this.markResolved = markResolved; }
}
