package org.openmrs.module.rwandaemr.integration.cancerregistry;

import java.util.List;

import org.openmrs.api.context.Context;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sends the queued cancer screening encounters to the Cancer Registry. Scheduled by
 * RwandaEmrScheduledTaskExecutor, which runs it in a daemon thread with an open session.
 */
public class CancerRegistryPushTask implements Runnable {

    private final Logger log = LoggerFactory.getLogger(getClass());

    @Override
    public void run() {
        try {
            List<CancerScreeningQueue> queues = Context.getRegisteredComponents(CancerScreeningQueue.class);
            if (queues == null || queues.isEmpty()) {
                log.debug("CancerScreeningQueue not found, skipping {}", getClass().getSimpleName());
                return;
            }
            queues.get(0).processQueue();
        }
        catch (Exception e) {
            log.error("Error in " + getClass().getSimpleName(), e);
        }
    }
}
