package com.greenmobility.modules.payment.api;

import com.greenmobility.common.platform.service.PlatformSettingsService;
import com.greenmobility.modules.ledger.domain.AccountType;
import com.greenmobility.modules.ledger.domain.LedgerAccount;
import com.greenmobility.modules.ledger.repository.LedgerAccountRepository;
import com.greenmobility.modules.payment.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentModuleApiImpl implements PaymentModuleApi {

    private final PaymentRepository paymentRepository;
    private final LedgerAccountRepository accountRepository;
    private final PlatformSettingsService settingsService;
    private final com.greenmobility.modules.payment.service.RefundService refundService;

    public PaymentModuleApiImpl(PaymentRepository paymentRepository,
                                LedgerAccountRepository accountRepository,
                                PlatformSettingsService settingsService) {
        this(paymentRepository, accountRepository, settingsService, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public PaymentModuleApiImpl(PaymentRepository paymentRepository,
                                LedgerAccountRepository accountRepository,
                                PlatformSettingsService settingsService,
                                @org.springframework.beans.factory.annotation.Autowired(required = false)
                                com.greenmobility.modules.payment.service.RefundService refundService) {
        this.paymentRepository = paymentRepository;
        this.accountRepository = accountRepository;
        this.settingsService = settingsService;
        this.refundService = refundService;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasOutstandingPayment(UUID customerId) {
        return getOutstandingTripId(customerId).isPresent();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> getOutstandingTripId(UUID customerId) {
        Instant cutoff = Instant.now().minusSeconds(15 * 60L);
        return paymentRepository.findFirstOutstandingTripId(customerId, cutoff);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean canAcceptCashTrips(UUID driverUserId) {
        long debt = getCashDebtVnd(driverUserId);
        return debt <= getCashDebtLimitVnd();
    }

    @Override
    @Transactional(readOnly = true)
    public long getCashDebtVnd(UUID driverUserId) {
        Optional<LedgerAccount> acc = accountRepository.findByOwnerIdAndAccountTypeAndCurrency(
                driverUserId, AccountType.DRIVER_EARNINGS, "VND"
        );
        if (acc.isPresent() && acc.get().getBalance().longValue() < 0) {
            return Math.abs(acc.get().getBalance().longValue());
        }
        return 0L;
    }

    @Override
    public long getCashDebtLimitVnd() {
        return settingsService.getCashDebtLimitVnd();
    }

    @Override
    public UUID refundTripForDispute(UUID adminId, String adminEmail, UUID tripId, long amountVnd, String reason, String ipAddress) {
        var payment = paymentRepository.findFirstByTripIdOrderByCreatedAtDesc(tripId)
                .orElseThrow(() -> new com.greenmobility.common.exception.PaymentBusinessException(
                        org.springframework.http.HttpStatus.NOT_FOUND,
                        "PAYMENT_NOT_FOUND",
                        "Không tìm thấy giao dịch thanh toán của chuyến đi để hoàn tiền"));
        refundService.refund(adminId, adminEmail, payment.getId(),
                new com.greenmobility.modules.payment.dto.AdminFinanceDtos.RefundRequest(amountVnd, reason, true),
                ipAddress);
        return payment.getId();
    }
}
