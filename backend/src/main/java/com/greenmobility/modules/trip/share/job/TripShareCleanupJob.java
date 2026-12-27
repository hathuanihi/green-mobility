package com.greenmobility.modules.trip.share.job;

import com.greenmobility.modules.trip.share.service.TripShareService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class TripShareCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(TripShareCleanupJob.class);

    private final TripShareService tripShareService;

    public TripShareCleanupJob(TripShareService tripShareService) {
        this.tripShareService = tripShareService;
    }

    @Scheduled(cron = "0 0 * * * *", zone = "Asia/Ho_Chi_Minh")
    @SchedulerLock(name = "tripShareCleanup", lockAtMostFor = "PT2M", lockAtLeastFor = "PT10S")
    public void cleanupExpired() {
        int cleaned = tripShareService.cleanupExpiredLinks();
        if (cleaned > 0) {
            log.info("Cleaned up {} expired trip share links", cleaned);
        }
    }
}
