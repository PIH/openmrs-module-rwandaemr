package org.openmrs.module.rwandaemr.htmlformentry;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.Encounter;
import org.openmrs.Location;
import org.openmrs.Patient;
import org.openmrs.api.context.Context;
import org.openmrs.module.htmlformentry.CustomFormSubmissionAction;
import org.openmrs.module.htmlformentry.FormEntrySession;
import org.openmrs.module.rwandaemr.queue.QueuePriority;
import org.openmrs.module.rwandaemr.queue.QueueService;

/** Creates a queue entry when an HTML form is submitted with a selected service point. */
public class SendPatientToQueueAction implements CustomFormSubmissionAction {

    private final Log log = LogFactory.getLog(getClass());

    private final Integer servicePointId;
    private final String priorityName;

    public SendPatientToQueueAction(Integer servicePointId, String priorityName) {
        this.servicePointId = servicePointId;
        this.priorityName = priorityName;
    }

    @Override
    public void applyAction(FormEntrySession session) {
        Encounter encounter = session.getEncounter();
        Patient patient = encounter == null ? null : encounter.getPatient();
        if (patient == null) {
            throw new IllegalStateException("Unable to queue a patient without a patient encounter");
        }
        Location servicePoint = Context.getLocationService().getLocation(servicePointId);
        if (servicePoint == null) {
            throw new IllegalStateException("Unable to queue a patient: service point not found with id " + servicePointId);
        }

        QueuePriority priority = resolvePriority(priorityName);
        Context.getService(QueueService.class).addPatientToQueue(encounter, servicePoint, priority, null);
    }

    private QueuePriority resolvePriority(String name) {
        if (name == null || name.isEmpty()) {
            return QueuePriority.NORMAL;
        }
        try {
            return QueuePriority.valueOf(name);
        }
        catch (IllegalArgumentException e) {
            log.warn("Unknown queue priority '" + name + "', falling back to NORMAL");
            return QueuePriority.NORMAL;
        }
    }
}
