package com.greenmobility.modules.dispute.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "trip_disputes")
public class TripDispute {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "dispute_code", nullable = false, unique = true, length = 32)
    private String disputeCode;

    @Column(name = "trip_id", nullable = false)
    private UUID tripId;

    @Column(name = "reporter_id", nullable = false)
    private UUID reporterId;

    @Column(name = "reporter_role", nullable = false, length = 20)
    private String reporterRole; // CUSTOMER, DRIVER

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 40)
    private DisputeCategory category;

    @Column(name = "description", nullable = false, columnDefinition = "text")
    private String description;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evidence_urls", nullable = false, columnDefinition = "jsonb")
    private String evidenceUrls = "[]";

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private DisputeStatus status = DisputeStatus.OPEN;

    @Column(name = "priority", nullable = false, length = 20)
    private String priority = "MEDIUM"; // LOW, MEDIUM, HIGH, URGENT

    @Column(name = "assigned_admin_id")
    private UUID assignedAdminId;

    @Column(name = "resolution_action", length = 40)
    private String resolutionAction;

    @Column(name = "resolution_note", columnDefinition = "text")
    private String resolutionNote;

    @Column(name = "refund_amount_vnd", nullable = false, precision = 12, scale = 0)
    private BigDecimal refundAmountVnd = BigDecimal.ZERO;

    @Column(name = "compensation_eco_points", nullable = false)
    private Integer compensationEcoPoints = 0;

    @Column(name = "refund_payment_id")
    private UUID refundPaymentId;

    @Column(name = "compensation_ledger_tx_id")
    private UUID compensationLedgerTxId;

    @Column(name = "resolved_by")
    private UUID resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }

    public String getDisputeCode() { return disputeCode; }
    public void setDisputeCode(String disputeCode) { this.disputeCode = disputeCode; }

    public UUID getTripId() { return tripId; }
    public void setTripId(UUID tripId) { this.tripId = tripId; }

    public UUID getReporterId() { return reporterId; }
    public void setReporterId(UUID reporterId) { this.reporterId = reporterId; }

    public String getReporterRole() { return reporterRole; }
    public void setReporterRole(String reporterRole) { this.reporterRole = reporterRole; }

    public DisputeCategory getCategory() { return category; }
    public void setCategory(DisputeCategory category) { this.category = category; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getEvidenceUrls() { return evidenceUrls; }
    public void setEvidenceUrls(String evidenceUrls) { this.evidenceUrls = evidenceUrls; }

    public DisputeStatus getStatus() { return status; }
    public void setStatus(DisputeStatus status) { this.status = status; }

    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }

    public UUID getAssignedAdminId() { return assignedAdminId; }
    public void setAssignedAdminId(UUID assignedAdminId) { this.assignedAdminId = assignedAdminId; }

    public String getResolutionAction() { return resolutionAction; }
    public void setResolutionAction(String resolutionAction) { this.resolutionAction = resolutionAction; }

    public String getResolutionNote() { return resolutionNote; }
    public void setResolutionNote(String resolutionNote) { this.resolutionNote = resolutionNote; }

    public BigDecimal getRefundAmountVnd() { return refundAmountVnd; }
    public void setRefundAmountVnd(BigDecimal refundAmountVnd) { this.refundAmountVnd = refundAmountVnd; }

    public Integer getCompensationEcoPoints() { return compensationEcoPoints; }
    public void setCompensationEcoPoints(Integer compensationEcoPoints) { this.compensationEcoPoints = compensationEcoPoints; }

    public UUID getRefundPaymentId() { return refundPaymentId; }
    public void setRefundPaymentId(UUID refundPaymentId) { this.refundPaymentId = refundPaymentId; }

    public UUID getCompensationLedgerTxId() { return compensationLedgerTxId; }
    public void setCompensationLedgerTxId(UUID compensationLedgerTxId) { this.compensationLedgerTxId = compensationLedgerTxId; }

    public UUID getResolvedBy() { return resolvedBy; }
    public void setResolvedBy(UUID resolvedBy) { this.resolvedBy = resolvedBy; }

    public Instant getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
