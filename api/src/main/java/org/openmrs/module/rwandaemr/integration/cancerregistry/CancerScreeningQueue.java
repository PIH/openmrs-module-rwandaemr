package org.openmrs.module.rwandaemr.integration.cancerregistry;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Date;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.codehaus.jackson.map.DeserializationConfig;
import org.codehaus.jackson.map.ObjectMapper;
import org.hl7.fhir.r4.model.Bundle;
import org.openmrs.Encounter;
import org.openmrs.api.context.Context;
import org.openmrs.util.OpenmrsUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import ca.uhn.fhir.context.FhirContext;
import lombok.Data;

/**
 * File queue of encounters to send to the Cancer Registry, in
 * &lt;application data&gt;/cancer-registry-queue. Like the SHR encounter queue, one JSON file is kept per
 * encounter, so editing a form before it was sent does not send it twice. The Bundle is built when
 * the item is sent, so it always holds the latest saved answers. Items that keep failing are moved
 * to the "failed" sub-folder instead of being deleted.
 */
@Component
public class CancerScreeningQueue {

    protected final Log log = LogFactory.getLog(getClass());

    static final String QUEUE_DIR = "cancer-registry-queue";
    static final String FAILED_DIR = "failed";
    static final int MAX_ATTEMPTS = 10;
    static final int MAX_ITEMS_PER_RUN = 100;

    private static final AtomicBoolean processing = new AtomicBoolean(false);

    private final CancerRegistryConfig config;
    private final CancerScreeningBundleBuilder bundleBuilder;
    private final CancerRegistryClient client;
    private final FhirContext fhirContext;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationConfig.Feature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public CancerScreeningQueue(@Autowired CancerRegistryConfig config,
                                @Autowired CancerScreeningBundleBuilder bundleBuilder,
                                @Autowired CancerRegistryClient client,
                                @Autowired @Qualifier("fhirR4") FhirContext fhirContext) {
        this.config = config;
        this.bundleBuilder = bundleBuilder;
        this.client = client;
        this.fhirContext = fhirContext;
    }

    /**
     * Adds the encounter to the queue if the push is enabled and its form is in the mapping.
     *
     * @return true if it was queued
     */
    public boolean enqueue(Encounter encounter) {
        if (encounter == null || encounter.getUuid() == null || !config.isEnabled()) {
            return false;
        }
        String formUuid = encounter.getForm() == null ? null : encounter.getForm().getUuid();
        if (!config.getMapping().isMappedForm(formUuid)) {
            log.debug("Form " + formUuid + " is not in the cancer registry mapping, encounter not queued");
            return false;
        }
        QueueItem item = new QueueItem();
        item.setEncounterUuid(encounter.getUuid());
        item.setQueuedDatetime(new Date());
        item.setNumAttempts(0);
        write(item);
        return true;
    }

    /**
     * Sends up to {@link #MAX_ITEMS_PER_RUN} queued encounters, oldest first. Needs an open session.
     */
    public void processQueue() {
        if (!config.isEnabled()) {
            log.debug("Cancer registry push is disabled (" + CancerRegistryConfig.ENABLED_PROPERTY + ")");
            return;
        }
        if (!processing.compareAndSet(false, true)) {
            log.warn("Cancer registry queue is already being processed, skipping this run");
            return;
        }
        try {
            File[] files = getQueueDir().listFiles((dir, name) -> name.endsWith(".json"));
            if (files == null || files.length == 0) {
                return;
            }
            Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            CancerScreeningMapping mapping = config.getMapping();
            int toProcess = Math.min(files.length, MAX_ITEMS_PER_RUN);
            int sent = 0;
            int failed = 0;
            for (int i = 0; i < toProcess; i++) {
                if (processFile(files[i], mapping)) {
                    sent++;
                }
                else {
                    failed++;
                }
            }
            log.info("Cancer registry push: " + sent + " sent, " + failed + " failed, "
                    + (files.length - toProcess) + " left for the next run");
        }
        finally {
            processing.set(false);
        }
    }

    private boolean processFile(File file, CancerScreeningMapping mapping) {
        QueueItem item = null;
        try {
            item = mapper.readValue(file, QueueItem.class);
            Encounter encounter = Context.getEncounterService().getEncounterByUuid(item.getEncounterUuid());
            if (encounter == null || encounter.getVoided()) {
                log.info("Encounter " + item.getEncounterUuid() + " was deleted or voided, removing it from the cancer registry queue");
                FileUtils.deleteQuietly(file);
                return true;
            }
            Bundle bundle = bundleBuilder.build(encounter, mapping);
            String json = fhirContext.newJsonParser().encodeResourceToString(bundle);
            client.postScreeningVisit(json);
            FileUtils.deleteQuietly(file);
            log.info("Sent encounter " + encounter.getUuid() + " to the cancer registry");
            return true;
        }
        catch (Exception e) {
            // The Bundle holds patient data, so only the encounter uuid and the error are logged.
            log.warn("Unable to send " + file.getName() + " to the cancer registry: " + e.getMessage());
            if (item == null) {
                moveToFailed(file);
                return false;
            }
            item.setNumAttempts(item.getNumAttempts() == null ? 1 : item.getNumAttempts() + 1);
            item.setLatestAttemptDatetime(new Date());
            item.setLatestAttemptResponse(StringUtils.abbreviate(e.getMessage(), 2000));
            write(item);
            if (item.getNumAttempts() >= MAX_ATTEMPTS) {
                log.error("Encounter " + item.getEncounterUuid() + " failed " + item.getNumAttempts()
                        + " times and was moved to " + QUEUE_DIR + "/" + FAILED_DIR + "; move the file back to retry");
                moveToFailed(getFile(item.getEncounterUuid()));
            }
            return false;
        }
    }

    private void write(QueueItem item) {
        try {
            File file = getFile(item.getEncounterUuid());
            Files.write(file.toPath(), mapper.writeValueAsString(item).getBytes(StandardCharsets.UTF_8));
        }
        catch (Exception e) {
            log.error("Unable to queue encounter " + item.getEncounterUuid() + " for the cancer registry", e);
        }
    }

    private void moveToFailed(File file) {
        try {
            File failedDir = new File(getQueueDir(), FAILED_DIR);
            failedDir.mkdirs();
            File target = new File(failedDir, file.getName());
            FileUtils.deleteQuietly(target);
            FileUtils.moveFile(file, target);
        }
        catch (Exception e) {
            log.error("Unable to move " + file.getName() + " to the failed folder", e);
        }
    }

    private File getFile(String encounterUuid) {
        return new File(getQueueDir(), encounterUuid + ".json");
    }

    protected File getQueueDir() {
        File dir = OpenmrsUtil.getDirectoryInApplicationDataDirectory(QUEUE_DIR);
        dir.mkdirs();
        return dir;
    }

    @Data
    public static class QueueItem {

        private String encounterUuid;

        private Date queuedDatetime;

        private Integer numAttempts;

        private Date latestAttemptDatetime;

        private String latestAttemptResponse;
    }
}
