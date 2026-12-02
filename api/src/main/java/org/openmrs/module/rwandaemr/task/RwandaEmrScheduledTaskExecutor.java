package org.openmrs.module.rwandaemr.task;

import org.openmrs.module.rwandaemr.integration.UpdateClientRegistryTask;
import org.openmrs.module.rwandaemr.integration.UpdateShrEncounterTask;
import org.openmrs.module.rwandaemr.integration.UpdateShrObsTask;
import org.openmrs.module.rwandaemr.integration.cancerregistry.CancerRegistryPushTask;
import org.openmrs.module.rwandaemr.integration.insurance.RhipApprovalStatusCheckTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.concurrent.ScheduledExecutorFactoryBean;
import org.springframework.scheduling.concurrent.ScheduledExecutorTask;
import org.springframework.stereotype.Component;

/**
 * Executor that is responsible for scheduling and running the pihcore scheduled tasks
 */
@Component
public class RwandaEmrScheduledTaskExecutor extends ScheduledExecutorFactoryBean {

    private final Logger log = LoggerFactory.getLogger(getClass());

    private static final long oneSecond = 1000;
    private static final long oneMinute = oneSecond * 60;
    private static final long fiveMinutes = oneMinute * 5;
    private static final long tenMinutes = oneMinute * 10;
    private static final long oneHour = oneMinute * 60;

    public RwandaEmrScheduledTaskExecutor() {
        setScheduledExecutorTasks(
                task(fiveMinutes, oneHour, RwandaEmrCloseVisitsTask.class),
                task(fiveMinutes, tenMinutes, UpdateClientRegistryTask.class),
                task(fiveMinutes, tenMinutes, UpdateShrEncounterTask.class),
                task(fiveMinutes, tenMinutes, UpdateShrObsTask.class),
                task(fiveMinutes, fiveMinutes, MarkOrdersAsFulfilledOrExpiredTask.class),
                task(fiveMinutes, fiveMinutes, RhipApprovalStatusCheckTask.class),
                task(fiveMinutes, fiveMinutes, CancerRegistryPushTask.class)
        );
    }

    private ScheduledExecutorTask task(long delay, long period, Class<? extends Runnable> runnable) {
        log.info("Scheduling task " + runnable.getSimpleName() + " with delay " + delay + " and period " + period);
        ScheduledExecutorTask task = new ScheduledExecutorTask();
        task.setDelay(delay);
        task.setPeriod(period);
        task.setRunnable(new RwandaEmrTimerTask(runnable));
        return task;
    }
}
