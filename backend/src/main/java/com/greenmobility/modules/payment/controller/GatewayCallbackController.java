package com.greenmobility.modules.payment.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.modules.payment.domain.Payment;
import com.greenmobility.modules.payment.domain.PaymentWebhookEvent;
import com.greenmobility.modules.payment.domain.TopupRequest;
import com.greenmobility.modules.payment.gateway.*;
import com.greenmobility.modules.payment.repository.PaymentRepository;
import com.greenmobility.modules.payment.repository.PaymentWebhookEventRepository;
import com.greenmobility.modules.payment.repository.TopupRequestRepository;
import com.greenmobility.modules.payment.service.PaymentService;
import com.greenmobility.modules.payment.service.TopupService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping
public class GatewayCallbackController {

    private final VnPayGateway vnPayGateway;
    private final MomoGateway momoGateway;
    private final PaymentService paymentService;
    private final TopupService topupService;
    private final PaymentRepository paymentRepository;
    private final TopupRequestRepository topupRepository;
    private final PaymentWebhookEventRepository webhookEventRepository;
    private final GatewayProperties gatewayProperties;
    private final ObjectMapper objectMapper;

    public GatewayCallbackController(VnPayGateway vnPayGateway,
                                     MomoGateway momoGateway,
                                     PaymentService paymentService,
                                     TopupService topupService,
                                     PaymentRepository paymentRepository,
                                     TopupRequestRepository topupRepository,
                                     PaymentWebhookEventRepository webhookEventRepository,
                                     GatewayProperties gatewayProperties,
                                     ObjectMapper objectMapper) {
        this.vnPayGateway = vnPayGateway;
        this.momoGateway = momoGateway;
        this.paymentService = paymentService;
        this.topupService = topupService;
        this.paymentRepository = paymentRepository;
        this.topupRepository = topupRepository;
        this.webhookEventRepository = webhookEventRepository;
        this.gatewayProperties = gatewayProperties;
        this.objectMapper = objectMapper;
    }

    @GetMapping(value = "/payments/vnpay/ipn", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, String> handleVnPayIpn(@RequestParam Map<String, String> params, HttpServletRequest request) {
        String clientIp = getClientIp(request);
        IpnResult result = vnPayGateway.verifyIpn(params, null);

        String payloadJson = "";
        try {
            payloadJson = objectMapper.writeValueAsString(params);
        } catch (Exception ignored) {}

        if (!result.isValidSignature()) {
            recordWebhook("VNPAY", result.gatewayTxnRef(), payloadJson, false, "REJECTED_SIGNATURE", clientIp);
            return Map.of("RspCode", "97", "Message", "Invalid signature");
        }

        String txnRef = result.gatewayTxnRef();
        if (txnRef == null) {
            recordWebhook("VNPAY", null, payloadJson, true, "UNKNOWN_ORDER", clientIp);
            return Map.of("RspCode", "01", "Message", "Order not found");
        }

        if (txnRef.startsWith("TOPUP")) {
            Optional<TopupRequest> topupOpt = topupRepository.findByGatewayTxnRef(txnRef);
            if (topupOpt.isEmpty()) {
                recordWebhook("VNPAY", txnRef, payloadJson, true, "UNKNOWN_ORDER", clientIp);
                return Map.of("RspCode", "01", "Message", "Order not found");
            }
            TopupRequest topup = topupOpt.get();
            if (topup.getAmountVnd() != result.amountVnd()) {
                recordWebhook("VNPAY", txnRef, payloadJson, true, "REJECTED_AMOUNT", clientIp);
                return Map.of("RspCode", "04", "Message", "Invalid amount");
            }
            if ("PAID".equals(topup.getStatus())) {
                recordWebhook("VNPAY", txnRef, payloadJson, true, "DUPLICATE", clientIp);
                return Map.of("RspCode", "02", "Message", "Order already confirmed");
            }

            if (result.isSuccess()) {
                topupService.settleTopup(txnRef, result.gatewayTransactionNo());
            } else {
                topup.setStatus("FAILED");
                topupRepository.save(topup);
            }
            recordWebhook("VNPAY", txnRef, payloadJson, true, "APPLIED", clientIp);
            return Map.of("RspCode", "00", "Message", "Confirm Success");
        }

        Optional<Payment> paymentOpt = paymentRepository.findByGatewayAndGatewayTxnRef("VNPAY", txnRef);
        if (paymentOpt.isEmpty()) {
            recordWebhook("VNPAY", txnRef, payloadJson, true, "UNKNOWN_ORDER", clientIp);
            return Map.of("RspCode", "01", "Message", "Order not found");
        }

        Payment payment = paymentOpt.get();
        if (payment.getAmountVnd() != result.amountVnd()) {
            recordWebhook("VNPAY", txnRef, payloadJson, true, "REJECTED_AMOUNT", clientIp);
            return Map.of("RspCode", "04", "Message", "Invalid amount");
        }

        if ("PAID".equals(payment.getStatus())) {
            recordWebhook("VNPAY", txnRef, payloadJson, true, "DUPLICATE", clientIp);
            return Map.of("RspCode", "02", "Message", "Order already confirmed");
        }

        if (result.isSuccess()) {
            paymentService.settle(payment.getId(), "VNPAY_IPN", result.gatewayTransactionNo());
        } else {
            payment.setStatus("FAILED");
            payment.setFailureCode(result.responseCode());
            payment.setFailureMessage(result.message());
            paymentRepository.save(payment);
        }
        recordWebhook("VNPAY", txnRef, payloadJson, true, "APPLIED", clientIp);
        return Map.of("RspCode", "00", "Message", "Confirm Success");
    }

    @GetMapping(value = "/payments/vnpay/return", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> handleVnPayReturn(@RequestParam Map<String, String> params, HttpServletRequest request) {
        String clientIp = getClientIp(request);
        String txnRef = params.get("vnp_TxnRef");
        IpnResult result = vnPayGateway.verifyIpn(params, null);

        String payloadJson = "";
        try {
            payloadJson = objectMapper.writeValueAsString(params);
        } catch (Exception ignored) {}

        UUID targetId = null;
        boolean settledSuccess = false;
        long amountVnd = result.amountVnd();
        String statusText;

        if (!result.isValidSignature()) {
            recordWebhook("VNPAY", txnRef, payloadJson, false, "RETURN_REJECTED_SIGNATURE", clientIp);
            statusText = "Chữ ký xác thực VNPay không hợp lệ.";
        } else if (txnRef != null && txnRef.startsWith("TOPUP")) {
            Optional<TopupRequest> topupOpt = topupRepository.findByGatewayTxnRef(txnRef);
            if (topupOpt.isPresent()) {
                TopupRequest topup = topupOpt.get();
                targetId = topup.getId();
                amountVnd = topup.getAmountVnd();
                if ("PAID".equals(topup.getStatus())) {
                    settledSuccess = true;
                    statusText = "Giao dịch nạp tiền đã được ghi nhận vào Ví Xanh.";
                } else if (topup.getAmountVnd() == result.amountVnd() && result.isSuccess()) {
                    topupService.settleTopup(txnRef, result.gatewayTransactionNo());
                    recordWebhook("VNPAY", txnRef, payloadJson, true, "RETURN_APPLIED", clientIp);
                    settledSuccess = true;
                    statusText = "Nạp tiền vào Ví Xanh thành công!";
                } else {
                    topup.setStatus("FAILED");
                    topupRepository.save(topup);
                    recordWebhook("VNPAY", txnRef, payloadJson, true, "RETURN_FAILED_" + result.responseCode(), clientIp);
                    statusText = "Giao dịch nạp tiền chưa hoàn tất hoặc đã bị hủy (Mã: " + result.responseCode() + ").";
                }
            } else {
                statusText = "Không tìm thấy yêu cầu nạp tiền tương ứng.";
            }
        } else if (txnRef != null) {
            Optional<Payment> paymentOpt = paymentRepository.findByGatewayAndGatewayTxnRef("VNPAY", txnRef);
            if (paymentOpt.isPresent()) {
                Payment payment = paymentOpt.get();
                targetId = payment.getId();
                amountVnd = payment.getAmountVnd();
                if ("PAID".equals(payment.getStatus())) {
                    settledSuccess = true;
                    statusText = "Thanh toán chuyến đi đã được xác nhận.";
                } else if (payment.getAmountVnd() == result.amountVnd() && result.isSuccess()) {
                    paymentService.settle(payment.getId(), "VNPAY_RETURN", result.gatewayTransactionNo());
                    recordWebhook("VNPAY", txnRef, payloadJson, true, "RETURN_APPLIED", clientIp);
                    settledSuccess = true;
                    statusText = "Thanh toán chuyến đi qua VNPay thành công!";
                } else {
                    payment.setStatus("FAILED");
                    payment.setFailureCode(result.responseCode());
                    payment.setFailureMessage(result.message());
                    paymentRepository.save(payment);
                    recordWebhook("VNPAY", txnRef, payloadJson, true, "RETURN_FAILED_" + result.responseCode(), clientIp);
                    statusText = "Thanh toán chưa hoàn tất hoặc đã bị hủy (Mã: " + result.responseCode() + ").";
                }
            } else {
                statusText = "Không tìm thấy giao dịch thanh toán tương ứng.";
            }
        } else {
            statusText = "Thiếu mã tham chiếu giao dịch VNPay.";
        }

        String deepLink = gatewayProperties.getAppReturnScheme() +
                "?gateway=VNPAY&status=" + (settledSuccess ? "SUCCESS" : "FAILED") +
                "&ref=" + (txnRef != null ? txnRef : "") +
                (targetId != null ? "&paymentId=" + targetId : "");

        String formattedAmount = String.format(Locale.US, "%,d", amountVnd);
        String html = """
                <!DOCTYPE html>
                <html lang="vi">
                <head>
                    <meta charset="UTF-8" />
                    <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                    <title>Kết quả thanh toán VNPay — Green Mobility</title>
                    <style>
                        body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #020617; color: #f8fafc; display: flex; align-items: center; justify-content: center; min-height: 100vh; margin: 0; padding: 20px; box-sizing: border-box; }
                        .card { background: #0f172a; border: 1px solid %s; border-radius: 20px; padding: 28px 24px; max-width: 380px; width: 100%%; text-align: center; box-shadow: 0 20px 50px rgba(0,0,0,0.5); }
                        .icon { font-size: 48px; margin-bottom: 12px; }
                        h2 { margin: 0 0 8px; font-size: 20px; color: %s; }
                        .amount { font-size: 26px; font-weight: 800; color: #f8fafc; margin: 12px 0; }
                        p { color: #94a3b8; font-size: 13px; line-height: 1.5; margin: 6px 0; }
                        .btn { display: inline-block; margin-top: 20px; width: 100%%; padding: 14px 18px; background: #10b981; color: #022c22; font-weight: 700; text-decoration: none; border-radius: 12px; box-sizing: border-box; }
                    </style>
                </head>
                <body>
                    <div class="card">
                        <div class="icon">%s</div>
                        <h2>%s</h2>
                        <div class="amount">%s VNĐ</div>
                        <p>%s</p>
                        <p>Mã giao dịch: <code>%s</code></p>
                        <a class="btn" href="%s">Quay lại ứng dụng Green Mobility</a>
                    </div>
                    <script>
                        setTimeout(function() { window.location.href = "%s"; }, 700);
                    </script>
                </body>
                </html>
                """.formatted(
                settledSuccess ? "#10b981" : "#f43f5e",
                settledSuccess ? "#34d399" : "#fb7185",
                settledSuccess ? "✅" : "⚠️",
                settledSuccess ? "Thanh toán thành công!" : "Thanh toán chưa hoàn tất",
                formattedAmount,
                statusText,
                txnRef != null ? txnRef : "N/A",
                deepLink,
                deepLink
        );

        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(html);
    }

    @PostMapping(value = "/payments/momo/ipn", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> handleMomoIpn(@RequestBody String rawBody, HttpServletRequest request) {
        String clientIp = getClientIp(request);
        IpnResult result = momoGateway.verifyIpn(null, rawBody);

        if (!result.isValidSignature()) {
            recordWebhook("MOMO", result.gatewayTxnRef(), rawBody, false, "REJECTED_SIGNATURE", clientIp);
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
        }

        String txnRef = result.gatewayTxnRef();
        if (txnRef == null) {
            recordWebhook("MOMO", null, rawBody, true, "UNKNOWN_ORDER", clientIp);
            return ResponseEntity.noContent().build();
        }

        if (txnRef.startsWith("TOPUP")) {
            Optional<TopupRequest> topupOpt = topupRepository.findByGatewayTxnRef(txnRef);
            if (topupOpt.isEmpty()) {
                recordWebhook("MOMO", txnRef, rawBody, true, "UNKNOWN_ORDER", clientIp);
                return ResponseEntity.noContent().build();
            }
            TopupRequest topup = topupOpt.get();
            if (topup.getAmountVnd() != result.amountVnd()) {
                recordWebhook("MOMO", txnRef, rawBody, true, "REJECTED_AMOUNT", clientIp);
                return ResponseEntity.noContent().build();
            }
            if ("PAID".equals(topup.getStatus())) {
                recordWebhook("MOMO", txnRef, rawBody, true, "DUPLICATE", clientIp);
                return ResponseEntity.noContent().build();
            }
            if (result.isSuccess()) {
                topupService.settleTopup(txnRef, result.gatewayTransactionNo());
            } else {
                topup.setStatus("FAILED");
                topupRepository.save(topup);
            }
            recordWebhook("MOMO", txnRef, rawBody, true, "APPLIED", clientIp);
            return ResponseEntity.noContent().build();
        }

        Optional<Payment> paymentOpt = paymentRepository.findByGatewayAndGatewayTxnRef("MOMO", txnRef);
        if (paymentOpt.isEmpty()) {
            recordWebhook("MOMO", txnRef, rawBody, true, "UNKNOWN_ORDER", clientIp);
            return ResponseEntity.noContent().build();
        }

        Payment payment = paymentOpt.get();
        if (payment.getAmountVnd() != result.amountVnd()) {
            recordWebhook("MOMO", txnRef, rawBody, true, "REJECTED_AMOUNT", clientIp);
            return ResponseEntity.noContent().build();
        }
        if ("PAID".equals(payment.getStatus())) {
            recordWebhook("MOMO", txnRef, rawBody, true, "DUPLICATE", clientIp);
            return ResponseEntity.noContent().build();
        }

        if (result.isSuccess()) {
            paymentService.settle(payment.getId(), "MOMO_IPN", result.gatewayTransactionNo());
        } else {
            payment.setStatus("FAILED");
            payment.setFailureCode(result.responseCode());
            payment.setFailureMessage(result.message());
            paymentRepository.save(payment);
        }
        recordWebhook("MOMO", txnRef, rawBody, true, "APPLIED", clientIp);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/payments/momo/return")
    public ResponseEntity<Void> handleMomoReturn(@RequestParam Map<String, String> params) {
        String orderId = params.get("orderId");
        String deepLink = gatewayProperties.getAppReturnScheme() + "?gateway=MOMO&ref=" + (orderId != null ? orderId : "");
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(deepLink)).build();
    }

    private void recordWebhook(String gateway, String ref, String raw, boolean valid, String result, String ip) {
        PaymentWebhookEvent event = new PaymentWebhookEvent(gateway, ref, raw, valid, result, ip);
        webhookEventRepository.save(event);
    }

    private String getClientIp(HttpServletRequest request) {
        String xf = request.getHeader("X-Forwarded-For");
        if (xf != null && !xf.isBlank()) {
            return xf.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
