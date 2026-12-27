package com.greenmobility.modules.fraud.ml.job;

import com.greenmobility.modules.fraud.ml.service.FraudMlService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class FraudModelRetrainJob {

    private static final Logger log = LoggerFactory.getLogger(FraudModelRetrainJob.class);

    private final FraudMlService fraudMlService;

    public FraudModelRetrainJob(FraudMlService fraudMlService) {
        this.fraudMlService = fraudMlService;
    }

    @Scheduled(cron = "0 0 3 ? * SUN", zone = "Asia/Ho_Chi_Minh")
    @SchedulerLock(name = "fraudModelRetrain", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    public void retrainWeekly() {
        log.info("Starting scheduled weekly Isolation Forest retraining...");
        fraudMlService.retrainModel(null);
    }
}
