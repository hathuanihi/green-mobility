package com.greenmobility.modules.fraud.ml.consumer;

import com.greenmobility.config.RabbitMQConfig;
import com.greenmobility.modules.fraud.ml.service.FraudMlService;
import com.greenmobility.modules.trip.api.TripSnapshotDto;
import com.greenmobility.modules.trip.entity.PaymentStatus;
import com.greenmobility.modules.trip.entity.TripStatus;
import com.greenmobility.modules.trip.event.TripCompletedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class TripCompletedFraudConsumer {

    private static final Logger log = LoggerFactory.getLogger(TripCompletedFraudConsumer.class);

    private final FraudMlService fraudMlService;

    public TripCompletedFraudConsumer(FraudMlService fraudMlService) {
        this.fraudMlService = fraudMlService;
    }

    @RabbitListener(queues = RabbitMQConfig.QUEUE_TRIP_COMPLETED_FRAUD)
    public void onTripCompleted(TripCompletedEvent event) {
        if (event == null || event.getTripId() == null) {
            return;
        }
        try {
            TripSnapshotDto snapshot = new TripSnapshotDto(
                    event.getTripId(),
                    event.getTripCode(),
                    event.getCustomerId(),
                    event.getDriverId(),
                    null,
                    event.getFareAmountVnd() != null ? event.getFareAmountVnd() : BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    event.getFinalAmountVnd() != null ? event.getFinalAmountVnd() : BigDecimal.ZERO,
                    event.getPaymentMethod(),
                    PaymentStatus.PAID,
                    TripStatus.COMPLETED,
                    event.getVehicleType(),
                    event.getActualDistanceM(),
                    event.getEstimatedDistanceM(),
                    event.getCompletedAt()
            );
            fraudMlService.evaluateCompletedTrip(snapshot, event.getActualDurationS(), event.getEstimatedDurationS());
        } catch (Exception e) {
            log.error("Failed ML fraud evaluation for trip {}: {}", event.getTripId(), e.getMessage());
            throw e;
        }
    }
}
