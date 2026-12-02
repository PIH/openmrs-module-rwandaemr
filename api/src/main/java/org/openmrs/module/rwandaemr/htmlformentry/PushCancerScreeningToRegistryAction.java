package org.openmrs.module.rwandaemr.htmlformentry;

import java.util.List;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.Encounter;
import org.openmrs.api.context.Context;
import org.openmrs.module.htmlformentry.CustomFormSubmissionAction;
import org.openmrs.module.htmlformentry.FormEntryContext;
import org.openmrs.module.htmlformentry.FormEntrySession;
import org.openmrs.module.rwandaemr.integration.cancerregistry.CancerScreeningQueue;

/**
 * Queues a cancer screening encounter to be sent to the MoH Cancer Registry. Add to a form with:
 * <pre>
 * &lt;postSubmissionAction class="org.openmrs.module.rwandaemr.htmlformentry.PushCancerScreeningToRegistryAction"/&gt;
 * </pre>
 * Nothing is sent during the submission: CancerRegistryPushTask builds the FHIR Bundle and sends it,
 * so a slow or unavailable registry never blocks or fails the form.
 */
public class PushCancerScreeningToRegistryAction implements CustomFormSubmissionAction {

    protected final Log log = LogFactory.getLog(getClass());

    @Override
    public void applyAction(FormEntrySession session) {
        if (session == null || session.getContext() == null || !isSupportedMode(session.getContext().getMode())) {
            return;
        }
        Encounter encounter = session.getEncounter();
        if (encounter == null) {
            return;
        }
        try {
            CancerScreeningQueue queue = getQueue();
            if (queue != null && queue.enqueue(encounter)) {
                log.debug("Queued encounter " + encounter.getUuid() + " for the cancer registry");
            }
        }
        catch (Exception e) {
            // Never fail the form submission because of the registry.
            log.error("Unable to queue encounter " + encounter.getUuid() + " for the cancer registry", e);
        }
    }

    protected boolean isSupportedMode(FormEntryContext.Mode mode) {
        return mode == FormEntryContext.Mode.ENTER || mode == FormEntryContext.Mode.EDIT;
    }

    protected CancerScreeningQueue getQueue() {
        List<CancerScreeningQueue> queues = Context.getRegisteredComponents(CancerScreeningQueue.class);
        return queues == null || queues.isEmpty() ? null : queues.get(0);
    }
}
