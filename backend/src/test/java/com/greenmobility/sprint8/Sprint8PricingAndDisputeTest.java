package com.greenmobility.sprint8;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.greenmobility.common.exception.PaymentBusinessException;
import com.greenmobility.common.platform.service.AuditLogService;
import com.greenmobility.modules.dispute.dto.DisputeDtos;
import com.greenmobility.modules.dispute.entity.DisputeCategory;
import com.greenmobility.modules.dispute.entity.DisputeStatus;
import com.greenmobility.modules.dispute.entity.TripDispute;
import com.greenmobility.modules.dispute.repository.TripDisputeRepository;
import com.greenmobility.modules.dispute.service.DisputeService;
import com.greenmobility.modules.drivervehicle.entity.VehicleType;
import com.greenmobility.modules.fraud.api.FraudModuleApi;
import com.greenmobility.modules.ledger.api.LedgerModuleApi;
import com.greenmobility.modules.ledger.api.PostingRequest;
import com.greenmobility.modules.ledger.domain.AccountType;
import com.greenmobility.modules.ledger.domain.LedgerAccount;
import com.greenmobility.modules.ledger.domain.LedgerTransaction;
import com.greenmobility.modules.ledger.domain.LedgerTxType;
import com.greenmobility.modules.payment.api.PaymentModuleApi;
import com.greenmobility.modules.pricing.api.PricingModuleApi;
import com.greenmobility.modules.pricing.dto.PricingDtos;
import com.greenmobility.modules.pricing.entity.FareConfig;
import com.greenmobility.modules.pricing.entity.PromoCampaign;
import com.greenmobility.modules.pricing.entity.PromoUsage;
import com.greenmobility.modules.pricing.repository.FareConfigRepository;
import com.greenmobility.modules.pricing.repository.PromoCampaignRepository;
import com.greenmobility.modules.pricing.repository.PromoUsageRepository;
import com.greenmobility.modules.pricing.service.FareConfigService;
import com.greenmobility.modules.pricing.service.PromoCampaignService;
import com.greenmobility.modules.trip.api.TripModuleApi;
import com.greenmobility.modules.trip.api.TripSnapshotDto;
import com.greenmobility.modules.trip.entity.PaymentStatus;
import com.greenmobility.modules.trip.entity.TripStatus;
import com.greenmobility.modules.trip.service.FareCalculationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class Sprint8PricingAndDisputeTest {

    private ObjectMapper objectMapper;

    @Mock private FareConfigRepository fareConfigRepository;
    @Mock private PromoCampaignRepository promoCampaignRepository;
    @Mock private PromoUsageRepository promoUsageRepository;
    @Mock private TripDisputeRepository disputeRepository;
    @Mock private TripModuleApi tripModuleApi;
    @Mock private PaymentModuleApi paymentModuleApi;
    @Mock private LedgerModuleApi ledgerModuleApi;
    @Mock private FraudModuleApi fraudModuleApi;
    @Mock private AuditLogService auditLogService;
    @Mock private SimpMessagingTemplate messagingTemplate;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    }

    @Test
    @DisplayName("AC-11: Cập nhật biểu giá đóng phiên bản cũ, tạo phiên bản mới và xóa cache")
    void fareConfigVersioningAndSurgeCalculation() {
        FareConfig oldCfg = new FareConfig();
        oldCfg.setId(UUID.randomUUID());
        oldCfg.setVehicleType(VehicleType.ELECTRIC_MOTORBIKE);
        oldCfg.setBaseFareVnd(BigDecimal.valueOf(12000));
        oldCfg.setRatePerKmVnd(BigDecimal.valueOf(4500));
        oldCfg.setNightSurchargeVnd(BigDecimal.valueOf(5000));
        oldCfg.setPeakMultiplier(BigDecimal.ONE);
        oldCfg.setIsActive(true);
        oldCfg.setChangeReason("Old version");

        when(fareConfigRepository.findByVehicleTypeAndIsActiveTrue(VehicleType.ELECTRIC_MOTORBIKE))
                .thenReturn(Optional.of(oldCfg));
        when(fareConfigRepository.save(any(FareConfig.class))).thenAnswer(inv -> {
            FareConfig saved = inv.getArgument(0);
            if (saved.getId() == null) saved.setId(UUID.randomUUID());
            return saved;
        });

        FareConfigService service = new FareConfigService(fareConfigRepository, objectMapper, auditLogService);
        PricingDtos.UpdateFareConfigRequest req = new PricingDtos.UpdateFareConfigRequest(
                BigDecimal.valueOf(15000), new BigDecimal("2.00"), BigDecimal.valueOf(5000),
                BigDecimal.ZERO, BigDecimal.valueOf(6000), 22, 6, new BigDecimal("1.50"),
                List.of(new PricingDtos.PeakWindow(7, 9), new PricingDtos.PeakWindow(17, 19)),
                BigDecimal.valueOf(15000), BigDecimal.valueOf(5000),
                "Điều chỉnh giá cao điểm tháng 12/2026 theo nhu cầu TP.HCM"
        );

        PricingDtos.FareConfigDto updated = service.updateFareConfig(
                VehicleType.ELECTRIC_MOTORBIKE, req, UUID.randomUUID(), "admin@gm.vn", "127.0.0.1");

        assertThat(oldCfg.getIsActive()).isFalse();
        assertThat(oldCfg.getEffectiveTo()).isNotNull();
        assertThat(updated.isActive()).isTrue();
        assertThat(updated.peakMultiplier()).isEqualByComparingTo("1.50");
        verify(auditLogService).record(any(), any(), eq("FARE_CONFIG_UPDATED"), eq("FareConfig"), any(), any(), any(), any());

        // Verify FareCalculationService applies dynamic peak multiplier (8:00 AM GMT+7)
        PricingModuleApi pricingApi = mock(PricingModuleApi.class);
        when(pricingApi.getActiveFareConfig(VehicleType.ELECTRIC_MOTORBIKE)).thenReturn(Optional.of(
                new PricingModuleApi.ActiveFareConfig(
                        VehicleType.ELECTRIC_MOTORBIKE, BigDecimal.valueOf(15000), 2.0,
                        BigDecimal.valueOf(5000), BigDecimal.ZERO, BigDecimal.valueOf(6000),
                        22, 6, new BigDecimal("1.50"),
                        List.of(new PricingDtos.PeakWindow(7, 9)), BigDecimal.valueOf(15000)
                )
        ));
        FareCalculationService calc = new FareCalculationService();
        ReflectionTestUtils.setField(calc, "pricingModuleApi", pricingApi);

        Instant peakMorning = ZonedDateTime.of(2026, 12, 15, 8, 15, 0, 0, ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
        // base 15000 + 2km * 5000 = 25000; * 1.5 peak = 37500 -> round up to 38000
        BigDecimal peakFare = calc.calculateFare(VehicleType.ELECTRIC_MOTORBIKE, 4.0, peakMorning);
        assertThat(peakFare).isEqualByComparingTo("38000");
    }

    @Test
    @DisplayName("AC-12: Reserve & release promo nguyên tử, chặn vượt tổng lượt")
    void promoReserveReleaseAndExhausted() {
        UUID customerId = UUID.randomUUID();
        UUID tripId = UUID.randomUUID();
        PromoCampaign camp = new PromoCampaign();
        camp.setId(UUID.randomUUID());
        camp.setCode("GREENNEW20");
        camp.setTitle("Giảm 20% chuyến xanh");
        camp.setDiscountType("PERCENT");
        camp.setDiscountValue(BigDecimal.valueOf(20));
        camp.setMaxDiscountVnd(BigDecimal.valueOf(15000));
        camp.setMinFareVnd(BigDecimal.valueOf(20000));
        camp.setApplicableVehicleTypes("[\"ELECTRIC_MOTORBIKE\",\"ELECTRIC_CAR_4SEAT\"]");
        camp.setMaxTotalUses(2);
        camp.setUsedCount(1);
        camp.setMaxUsesPerUser(1);
        camp.setStartsAt(Instant.now().minusSeconds(3600));
        camp.setEndsAt(Instant.now().plusSeconds(3600));
        camp.setIsActive(true);

        when(promoCampaignRepository.findByCodeIgnoreCaseWithLock("GREENNEW20")).thenReturn(Optional.of(camp));
        when(promoCampaignRepository.findByIdWithLock(camp.getId())).thenReturn(Optional.of(camp));
        when(promoUsageRepository.countByCampaignIdAndUserIdAndStatusIn(eq(camp.getId()), eq(customerId), any()))
                .thenReturn(0L);
        when(promoCampaignRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(promoUsageRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        PromoCampaignService promoService = new PromoCampaignService(
                promoCampaignRepository, promoUsageRepository, objectMapper, auditLogService);

        // 20% of 100,000 = 20,000 capped at maxDiscount 15,000
        PricingModuleApi.PromoReservationDto res = promoService.reservePromoForTrip(
                customerId, tripId, "GREENNEW20", VehicleType.ELECTRIC_CAR_4SEAT, BigDecimal.valueOf(100000));
        assertThat(res.discountAmountVnd()).isEqualByComparingTo("15000");
        assertThat(res.finalFareVnd()).isEqualByComparingTo("85000");
        assertThat(camp.getUsedCount()).isEqualTo(2);

        // Now exhausted -> 409 PROMO_EXHAUSTED
        assertThatThrownBy(() -> promoService.reservePromoForTrip(
                UUID.randomUUID(), UUID.randomUUID(), "GREENNEW20", VehicleType.ELECTRIC_CAR_4SEAT, BigDecimal.valueOf(50000)))
                .isInstanceOf(PaymentBusinessException.class)
                .hasMessageContaining("hết lượt");

        // Release brings usedCount back to 1
        PromoUsage usage = new PromoUsage(camp.getId(), customerId, tripId, BigDecimal.valueOf(15000), "RESERVED");
        when(promoUsageRepository.findByTripId(tripId)).thenReturn(Optional.of(usage));
        promoService.releasePromoForCancelledTrip(tripId);
        assertThat(usage.getStatus()).isEqualTo("RELEASED");
        assertThat(camp.getUsedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("AC-13: Chặn IDOR khi user ngoài chuyến gửi khiếu nại & chặn mở trùng 409")
    void disputeCreationChecksOwnershipAndDuplicate() {
        UUID tripId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID driverUserId = UUID.randomUUID();
        UUID strangerId = UUID.randomUUID();

        TripSnapshotDto trip = new TripSnapshotDto(
                tripId, "GM-20261215-0001", customerId, UUID.randomUUID(), driverUserId,
                BigDecimal.valueOf(50000), "VNPAY", PaymentStatus.PAID, TripStatus.COMPLETED
        );
        when(tripModuleApi.getTrip(tripId)).thenReturn(Optional.of(trip));

        DisputeService disputeService = new DisputeService(
                disputeRepository, tripModuleApi, paymentModuleApi, ledgerModuleApi,
                fraudModuleApi, objectMapper, auditLogService, messagingTemplate);

        DisputeDtos.CreateDisputeRequest req = new DisputeDtos.CreateDisputeRequest(
                tripId, DisputeCategory.OVERCHARGE, "Tài xế đi vòng và thu cước cao hơn dự kiến", List.of());

        // Stranger rejected 403
        assertThatThrownBy(() -> disputeService.createDispute(strangerId, "CUSTOMER", req))
                .isInstanceOf(PaymentBusinessException.class)
                .extracting(e -> ((PaymentBusinessException) e).getErrorCode())
                .isEqualTo("FORBIDDEN");

        // Duplicate open rejected 409
        when(disputeRepository.existsByTripIdAndReporterIdAndStatusIn(eq(tripId), eq(customerId), any()))
                .thenReturn(true);
        assertThatThrownBy(() -> disputeService.createDispute(customerId, "CUSTOMER", req))
                .isInstanceOf(PaymentBusinessException.class)
                .extracting(e -> ((PaymentBusinessException) e).getErrorCode())
                .isEqualTo("DISPUTE_ALREADY_OPEN");
    }

    @Test
    @DisplayName("AC-14: Giải quyết khiếu nại hoàn tiền (RefundService) và đền bù EcoPoints (DISPUTE_COMPENSATION)")
    void disputeResolveRefundAndEcoPointsCompensation() {
        UUID disputeId = UUID.randomUUID();
        UUID tripId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();

        TripDispute d1 = new TripDispute();
        d1.setId(disputeId);
        d1.setDisputeCode("DSP-20261215-1111");
        d1.setTripId(tripId);
        d1.setReporterId(customerId);
        d1.setReporterRole("CUSTOMER");
        d1.setCategory(DisputeCategory.OVERCHARGE);
        d1.setStatus(DisputeStatus.INVESTIGATING);
        d1.setDescription("Cước bị tính sai");

        when(disputeRepository.findById(disputeId)).thenReturn(Optional.of(d1));
        when(disputeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(paymentModuleApi.refundTripForDispute(eq(adminId), any(), eq(tripId), eq(15000L), any(), any()))
                .thenReturn(paymentId);

        DisputeService disputeService = new DisputeService(
                disputeRepository, tripModuleApi, paymentModuleApi, ledgerModuleApi,
                fraudModuleApi, objectMapper, auditLogService, messagingTemplate);

        DisputeDtos.TripDisputeDto refunded = disputeService.resolveDispute(
                disputeId, adminId, "admin@gm.vn",
                new DisputeDtos.ResolveDisputeRequest(DisputeStatus.RESOLVED_REFUNDED,
                        "Đã kiểm tra GPS Replay, đồng ý hoàn 15.000đ chênh lệch", 15000L, null),
                "127.0.0.1");
        assertThat(refunded.status()).isEqualTo(DisputeStatus.RESOLVED_REFUNDED);
        assertThat(refunded.refundPaymentId()).isEqualTo(paymentId);
        assertThat(refunded.refundAmountVnd()).isEqualByComparingTo("15000");

        // EcoPoints compensation case
        UUID dispute2Id = UUID.randomUUID();
        TripDispute d2 = new TripDispute();
        d2.setId(dispute2Id);
        d2.setDisputeCode("DSP-20261215-2222");
        d2.setTripId(tripId);
        d2.setReporterId(customerId);
        d2.setReporterRole("CUSTOMER");
        d2.setCategory(DisputeCategory.DRIVER_BEHAVIOR);
        d2.setStatus(DisputeStatus.OPEN);
        d2.setDescription("Tài xế đến trễ 15 phút");

        LedgerAccount reserveAcc = mock(LedgerAccount.class);
        when(reserveAcc.getId()).thenReturn(UUID.randomUUID());
        LedgerAccount userPtsAcc = mock(LedgerAccount.class);
        when(userPtsAcc.getId()).thenReturn(UUID.randomUUID());
        LedgerTransaction tx = mock(LedgerTransaction.class);
        UUID txId = UUID.randomUUID();
        when(tx.getId()).thenReturn(txId);

        when(disputeRepository.findById(dispute2Id)).thenReturn(Optional.of(d2));
        when(ledgerModuleApi.getSystemAccount(AccountType.SYSTEM_LOYALTY_RESERVE, "ECO_POINT")).thenReturn(reserveAcc);
        when(ledgerModuleApi.getOrCreatePointsWallet(customerId)).thenReturn(userPtsAcc);
        when(ledgerModuleApi.post(any(PostingRequest.class))).thenReturn(tx);

        DisputeDtos.TripDisputeDto compensated = disputeService.resolveDispute(
                dispute2Id, adminId, "admin@gm.vn",
                new DisputeDtos.ResolveDisputeRequest(DisputeStatus.RESOLVED_COMPENSATED,
                        "Tặng 200 EcoPoints thiện chí vì tài xế đến trễ", null, 200),
                "127.0.0.1");

        ArgumentCaptor<PostingRequest> captor = ArgumentCaptor.forClass(PostingRequest.class);
        verify(ledgerModuleApi).post(captor.capture());
        assertThat(captor.getValue().transactionType()).isEqualTo(LedgerTxType.DISPUTE_COMPENSATION);
        assertThat(compensated.status()).isEqualTo(DisputeStatus.RESOLVED_COMPENSATED);
        assertThat(compensated.compensationEcoPoints()).isEqualTo(200);
        assertThat(compensated.compensationLedgerTxId()).isEqualTo(txId);
    }
}
