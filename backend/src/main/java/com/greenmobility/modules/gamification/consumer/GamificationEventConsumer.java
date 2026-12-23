package com.greenmobility.modules.gamification.consumer;

import com.greenmobility.config.RabbitMQConfig;
import com.greenmobility.modules.gamification.service.GamificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Component
public class GamificationEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(GamificationEventConsumer.class);

    private final GamificationService gamificationService;

    public GamificationEventConsumer(GamificationService gamificationService) {
        this.gamificationService = gamificationService;
    }

    @RabbitListener(queues = RabbitMQConfig.QUEUE_INCENTIVE_EVENTS)
    public void handleIncentiveEvent(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return;
        }
        try {
            if (payload.containsKey("co2SavedGrams") && payload.containsKey("customerId")) {
                UUID tripId = parseUuid(payload.get("tripId"));
                UUID customerId = parseUuid(payload.get("customerId"));
                UUID driverUserId = parseUuid(payload.get("driverUserId"));
                BigDecimal co2SavedGrams = parseBigDecimal(payload.get("co2SavedGrams"));
                Instant creditedAt = parseInstant(payload.get("creditedAt"));

                log.info("[Gamification] Received incentive.event.credited tripId={}, customerId={}, driverUserId={}, co2={}g",
                        tripId, customerId, driverUserId, co2SavedGrams);
                gamificationService.onIncentiveCredited(tripId, customerId, driverUserId, co2SavedGrams, creditedAt);
            } else if (payload.containsKey("redemptionId") && payload.containsKey("userId")) {
                UUID userId = parseUuid(payload.get("userId"));
                log.info("[Gamification] Received incentive.event.redeemed userId={}", userId);
                gamificationService.onIncentiveRedeemed(userId);
            }
        } catch (Exception e) {
            log.error("[Gamification] Error processing incentive event payload={}: {}", payload, e.getMessage(), e);
        }
    }

    private UUID parseUuid(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        return UUID.fromString(s);
    }

    private BigDecimal parseBigDecimal(Object raw) {
        if (raw == null) return BigDecimal.ZERO;
        if (raw instanceof BigDecimal bd) return bd;
        if (raw instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return new BigDecimal(String.valueOf(raw));
    }

    private Instant parseInstant(Object raw) {
        if (raw == null) return Instant.now();
        try {
            return Instant.parse(String.valueOf(raw));
        } catch (Exception ignored) {
            return Instant.now();
        }
    }
}
