package com.greenmobility.modules.payment.service;

import com.greenmobility.common.exception.PaymentBusinessException;
import com.greenmobility.common.platform.service.PlatformSettingsService;
import com.greenmobility.modules.ledger.domain.AccountType;
import com.greenmobility.modules.ledger.domain.LedgerAccount;
import com.greenmobility.modules.ledger.repository.LedgerAccountRepository;
import com.greenmobility.modules.payment.domain.Payment;
import com.greenmobility.modules.payment.dto.DriverEarningsDtos;
import com.greenmobility.modules.payment.dto.WalletDtos;
import com.greenmobility.modules.payment.repository.PaymentRepository;
import com.greenmobility.modules.trip.api.TripModuleApi;
import com.greenmobility.modules.trip.api.TripSnapshotDto;
import com.greenmobility.modules.trip.entity.TripStatus;
import com.greenmobility.modules.trip.event.TripCompletedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class DriverEarningsService {

    private static final Logger log = LoggerFactory.getLogger(DriverEarningsService.class);
    private static final ZoneId GMT7_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final PaymentRepository paymentRepository;
    private final LedgerAccountRepository accountRepository;
    private final PlatformSettingsService settingsService;
    private final PaymentService paymentService;
    private final TripModuleApi tripModuleApi;

    public DriverEarningsService(PaymentRepository paymentRepository,
                                 LedgerAccountRepository accountRepository,
                                 PlatformSettingsService settingsService,
                                 PaymentService paymentService,
                                 TripModuleApi tripModuleApi) {
        this.paymentRepository = paymentRepository;
        this.accountRepository = accountRepository;
        this.settingsService = settingsService;
        this.paymentService = paymentService;
        this.tripModuleApi = tripModuleApi;
    }

    @Transactional(readOnly = true)
    public DriverEarningsDtos.EarningsSummaryResponse getSummary(UUID driverUserId, String range) {
        ZonedDateTime now = ZonedDateTime.now(GMT7_ZONE);
        ZonedDateTime startTime;

        if ("TODAY".equalsIgnoreCase(range)) {
            startTime = now.toLocalDate().atStartOfDay(GMT7_ZONE);
        } else if ("MONTH".equalsIgnoreCase(range)) {
            startTime = now.toLocalDate().withDayOfMonth(1).atStartOfDay(GMT7_ZONE);
        } else {
            startTime = now.minusDays(6).toLocalDate().atStartOfDay(GMT7_ZONE);
        }

        List<Payment> paidPayments = paymentRepository.findDriverPaidPaymentsInWindow(
                driverUserId, startTime.toInstant(), now.toInstant());

        long grossFare = 0;
        long commission = 0;
        long netEarnings = 0;
        long cashCollected = 0;
        long onlineCollected = 0;

        Map<String, DailyAccumulator> dailyMap = new LinkedHashMap<>();
        LocalDate curDate = startTime.toLocalDate();
        LocalDate endDate = now.toLocalDate();
        while (!curDate.isAfter(endDate)) {
            dailyMap.put(curDate.format(DATE_FMT), new DailyAccumulator());
            curDate = curDate.plusDays(1);
        }

        for (Payment p : paidPayments) {
            long gross = p.getGrossFareVnd() != null ? p.getGrossFareVnd() : p.getAmountVnd();
            long comm = p.getCommissionVnd() != null ? p.getCommissionVnd() : 0L;
            long net = p.getDriverAmountVnd() != null ? p.getDriverAmountVnd() : (gross - comm);

            grossFare += gross;
            commission += comm;
            netEarnings += net;

            if ("CASH".equalsIgnoreCase(p.getMethod())) {
                cashCollected += p.getAmountVnd();
            } else {
                onlineCollected += p.getAmountVnd();
            }

            if (p.getPaidAt() != null) {
                String dayKey = p.getPaidAt().atZone(GMT7_ZONE).toLocalDate().format(DATE_FMT);
                DailyAccumulator acc = dailyMap.get(dayKey);
                if (acc != null) {
                    acc.netVnd += net;
                    acc.trips += 1;
                }
            }
        }

        int tripCount = paidPayments.size();
        long avgPerTrip = tripCount > 0 ? (netEarnings / tripCount) : 0L;

        List<DriverEarningsDtos.DailySeries> series = dailyMap.entrySet().stream()
                .map(e -> new DriverEarningsDtos.DailySeries(e.getKey(), e.getValue().netVnd, e.getValue().trips))
                .toList();

        return new DriverEarningsDtos.EarningsSummaryResponse(
                grossFare,
                commission,
                netEarnings,
                tripCount,
                cashCollected,
                onlineCollected,
                avgPerTrip,
                series
        );
    }

    @Transactional(readOnly = true)
    public WalletDtos.CursorPaginationResponse<DriverEarningsDtos.DriverTripEarningResponse> getTrips(
            UUID driverUserId, int limit, String cursor) {
        int pageSize = Math.min(Math.max(limit, 1), 50);
        Instant cursorTime = null;
        UUID cursorId = null;
        if (cursor != null && !cursor.isBlank()) {
            try {
                String decoded = new String(Base64.getDecoder().decode(cursor), StandardCharsets.UTF_8);
                String[] parts = decoded.split("\\|");
                cursorTime = Instant.parse(parts[0]);
                if (parts.length > 1) cursorId = UUID.fromString(parts[1]);
            } catch (Exception ignored) {}
        }

        List<Payment> rows = paymentRepository.findDriverPaidPaymentsCursor(
                driverUserId, cursorTime, cursorId, pageSize + 1);
        boolean hasMore = rows.size() > pageSize;
        List<Payment> pageItems = hasMore ? rows.subList(0, pageSize) : rows;

        List<DriverEarningsDtos.DriverTripEarningResponse> dtoList = new ArrayList<>();
        for (Payment p : pageItems) {
            String tripCode = tripModuleApi.getTrip(p.getTripId()).map(TripSnapshotDto::tripCode).orElse("N/A");
            long gross = p.getGrossFareVnd() != null ? p.getGrossFareVnd() : p.getAmountVnd();
            dtoList.add(new DriverEarningsDtos.DriverTripEarningResponse(
                    p.getTripId(),
                    tripCode,
                    gross,
                    p.getCommissionVnd() != null ? p.getCommissionVnd() : 0L,
                    p.getDriverAmountVnd() != null ? p.getDriverAmountVnd() : 0L,
                    p.getMethod(),
                    p.getPaidAt()
            ));
        }

        String nextCursor = null;
        if (hasMore && !pageItems.isEmpty()) {
            Payment last = pageItems.get(pageItems.size() - 1);
            if (last.getPaidAt() != null) {
                String raw = last.getPaidAt().toString() + "|" + last.getId().toString();
                nextCursor = Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
            }
        }

        return new WalletDtos.CursorPaginationResponse<>(dtoList, nextCursor, hasMore);
    }

    @Transactional(readOnly = true)
    public DriverEarningsDtos.CashEligibilityResponse getEligibility(UUID driverUserId) {
        Optional<LedgerAccount> accOpt = accountRepository.findByOwnerIdAndAccountTypeAndCurrency(
                driverUserId, AccountType.DRIVER_EARNINGS, "VND"
        );

        long debt = 0;
        if (accOpt.isPresent() && accOpt.get().getBalance().longValue() < 0) {
            debt = Math.abs(accOpt.get().getBalance().longValue());
        }

        long limit = settingsService.getCashDebtLimitVnd();
        boolean allowed = debt <= limit;

        return new DriverEarningsDtos.CashEligibilityResponse(allowed, debt, limit);
    }

    @Transactional
    public void confirmCashCollected(UUID driverUserId, UUID tripId) {
        Payment payment = paymentRepository.findActivePaymentByTripIdWithLock(tripId).orElse(null);

        // Nếu Outbox/RabbitMQ chưa kịp tạo bản ghi Payment ngay sau khi bấm Hoàn thành, tự khởi tạo đồng bộ
        if (payment == null) {
            TripSnapshotDto trip = tripModuleApi.getTrip(tripId)
                    .orElseThrow(() -> new PaymentBusinessException(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", "Không tìm thấy chuyến đi để xác nhận thanh toán"));

            if (trip.driverUserId() == null || !trip.driverUserId().equals(driverUserId)) {
                throw new PaymentBusinessException(HttpStatus.FORBIDDEN, "PAYMENT_FORBIDDEN", "Bạn không phải tài xế của chuyến đi này");
            }
            if (trip.tripStatus() != TripStatus.COMPLETED) {
                throw new PaymentBusinessException(HttpStatus.CONFLICT, "TRIP_NOT_COMPLETED", "Chuyến đi chưa hoàn thành nên chưa thể xác nhận thu tiền mặt");
            }
            String method = trip.paymentMethod() != null ? trip.paymentMethod() : "CASH";
            if (!"CASH".equalsIgnoreCase(method)) {
                throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PAYMENT_INVALID_METHOD", "Chuyến đi này không thanh toán bằng tiền mặt");
            }

            TripCompletedEvent syntheticEvent = new TripCompletedEvent(
                    trip.id(),
                    trip.tripCode(),
                    trip.customerId(),
                    trip.driverId(),
                    null,
                    trip.vehicleType(),
                    trip.estimatedDistanceM(),
                    trip.actualDistanceM(),
                    null,
                    null,
                    trip.fareAmount(),
                    trip.finalAmount(),
                    method,
                    null,
                    null,
                    trip.completedAt()
            );
            payment = paymentService.initiatePaymentForTrip(syntheticEvent);
        }

        if (payment.getDriverUserId() == null || !payment.getDriverUserId().equals(driverUserId)) {
            throw new PaymentBusinessException(HttpStatus.FORBIDDEN, "PAYMENT_FORBIDDEN", "Bạn không phải tài xế của chuyến đi này");
        }

        if (!"CASH".equalsIgnoreCase(payment.getMethod())) {
            throw new PaymentBusinessException(HttpStatus.BAD_REQUEST, "PAYMENT_INVALID_METHOD", "Chuyến đi này không thanh toán bằng tiền mặt");
        }

        if ("PAID".equals(payment.getStatus())) {
            log.info("Trip {} cash payment is already paid. Idempotent return.", tripId);
            return;
        }

        if (!"PENDING".equals(payment.getStatus())) {
            throw new PaymentBusinessException(HttpStatus.CONFLICT, "PAYMENT_INVALID_STATE",
                    "Trạng thái thanh toán không hợp lệ để xác nhận tiền mặt: " + payment.getStatus());
        }

        paymentService.settle(payment.getId(), "DRIVER_CASH_CONFIRMED", null);
    }

    private static class DailyAccumulator {
        long netVnd = 0;
        int trips = 0;
    }
}
