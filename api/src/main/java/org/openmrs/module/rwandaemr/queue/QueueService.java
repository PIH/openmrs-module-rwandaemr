package org.openmrs.module.rwandaemr.queue;

import java.util.Collection;
import java.util.Date;
import java.util.List;

import org.openmrs.Concept;
import org.openmrs.Encounter;
import org.openmrs.Location;
import org.openmrs.Patient;
import org.openmrs.Provider;
import org.openmrs.Visit;
import org.openmrs.api.OpenmrsService;
import org.openmrs.module.rwandaemr.queue.model.QueueEntry;
import org.openmrs.module.rwandaemr.queue.model.QueueServicePointConceptMap;
import org.openmrs.module.rwandaemr.queue.model.QueueStatusHistory;

public interface QueueService extends OpenmrsService {

    QueueEntry addPatientToQueueFromRegistration(Encounter encounter);

    /**
     * Sends the patient of a new lab test order to the Laboratory. Called by the system after the order is
     * committed, in a transaction of its own, so a failure here never affects the order.
     * Does nothing for an order entered after the fact: its encounter is not today, or its visit has ended.
     * No {@code @Authorized} on purpose: it runs for whoever saved the order, who may not have the queue privileges.
     * @see #addPatientToLaboratoryQueue(Patient, Encounter, String)
     */
    QueueEntry sendPatientToLaboratoryForOrder(String orderUuid, String reason);

    /**
     * Adds the patient to the Laboratory service point queue (e.g. when a lab test is ordered).
     * <ul>
     * <li>If the patient is already actively queued at the Laboratory, that entry is returned.</li>
     * <li>If the patient has an active queue entry elsewhere (the visit's, or else today's), it is the same as a
     * manual "send to lab" ({@link #transferPatient(QueueEntry, Location, String, Provider)}): that entry is
     * updated too, and the Laboratory can send the patient back.</li>
     * <li>Otherwise the patient gets a Laboratory entry of their own.</li>
     * </ul>
     * No {@code @Authorized} on purpose, as for {@link #sendPatientToLaboratoryForOrder(String, String)}.
     * @return the Laboratory entry, or null if global property rwandaemr.queue.laboratoryServicePoint is not set
     */
    QueueEntry addPatientToLaboratoryQueue(Patient patient, Encounter encounter, String reason);

    /**
     * @return the Laboratory login location set in global property rwandaemr.queue.laboratoryServicePoint
     * (its uuid), or null if it is not set or not a login location. The location is never guessed from names.
     */
    Location getLaboratoryServicePoint();

    QueueEntry addPatientToQueue(Encounter encounter, Location servicePoint, QueuePriority priority,
                                 String comments);

    Location resolveServicePointFromServiceRequestedConcept(Concept concept);

    QueueEntry getActiveQueueEntry(Patient patient, Location servicePoint, Date date);

    QueueEntry getActiveQueueEntry(Patient patient, Date date);

    QueueEntry getActiveQueueEntry(Visit visit);

    String generateQueueNumber(Location servicePoint, Date date);

    List<QueueEntry> getQueueEntriesForCurrentSessionLocation(QueueStatus status, Date date);

    List<QueueEntry> getQueueEntriesByLocation(Location location, QueueStatus status, Date date);

    int countQueueEntriesByLocation(Location location, QueueStatus status, Date date);

    List<QueueEntry> getQueueEntriesByLocation(Location location, QueueStatus status, Date date,
                                                int firstResult, int maxResults);

    List<QueueEntry> getQueueEntriesByLocation(Location location, QueueStatus status, Date startDate, Date endDate);

    int countQueueEntriesByLocation(Location location, QueueStatus status, Date startDate, Date endDate);

    int countQueueEntriesByLocation(Location location, QueueStatus status, Date startDate, Date endDate,
                                    String patientName);

    int countQueueEntriesByLocation(Location location, QueueStatus status, Date startDate, Date endDate,
                                    String patientName, QueueAssignmentFilter assignmentFilter,
                                    Collection<Integer> currentProviderIds);

    int countActiveQueueEntriesByLocation(Location location, Date startDate, Date endDate,
                                          String patientName, QueueAssignmentFilter assignmentFilter,
                                          Collection<Integer> currentProviderIds);

    List<QueueEntry> getQueueEntriesByLocation(Location location, QueueStatus status, Date startDate, Date endDate,
                                                int firstResult, int maxResults);

    List<QueueEntry> getQueueEntriesByLocation(Location location, QueueStatus status, Date startDate, Date endDate,
                                                String patientName, int firstResult, int maxResults);

    List<QueueEntry> getQueueEntriesByLocation(Location location, QueueStatus status, Date startDate, Date endDate,
                                                String patientName, QueueAssignmentFilter assignmentFilter,
                                                Collection<Integer> currentProviderIds,
                                                int firstResult, int maxResults);

    List<QueueEntry> getActiveQueueEntriesByLocation(Location location, Date startDate, Date endDate,
                                                      String patientName, QueueAssignmentFilter assignmentFilter,
                                                      Collection<Integer> currentProviderIds,
                                                      int firstResult, int maxResults);

    List<QueueEntry> getQueueEntriesByServicePoint(Location servicePoint, Location visibleLocation,
                                                   QueueStatus status, Date date);

    List<QueueEntry> getQueueEntriesByVisits(Collection<Visit> visits);

    QueueEntry callNextPatient(Location servicePoint, Location location);

    QueueEntry callPatient(QueueEntry queueEntry);

    QueueEntry callPatientAfterVitals(QueueEntry queueEntry, Encounter vitalsEncounter);

    QueueEntry startService(QueueEntry queueEntry);

    QueueEntry completeService(QueueEntry queueEntry);

    QueueEntry transferPatient(QueueEntry queueEntry, Location destinationServicePoint, String reason);

    QueueEntry transferPatient(QueueEntry queueEntry, Location destinationServicePoint, String reason,
                               Provider assignedProvider);

    QueueEntry markPatientTransferred(QueueEntry queueEntry, String reason);

    QueueEntry putOnHold(QueueEntry queueEntry, String reason);

    QueueEntry cancelQueueEntry(QueueEntry queueEntry, String reason);

    QueueEntry updatePriority(QueueEntry queueEntry, QueuePriority priority);

    QueueEntry updateAssignedProvider(QueueEntry queueEntry, Provider assignedProvider);

    QueueStatusHistory createQueueStatusHistory(QueueEntry queueEntry, QueueStatus previousStatus,
                                                QueueStatus newStatus, String reason);

    QueueEntry getQueueEntry(Integer id);

    QueueEntry getQueueEntryByUuid(String uuid);

    List<QueueStatusHistory> getQueueStatusHistory(QueueEntry queueEntry);

    List<Location> getServicePointLocations();

    boolean isLaboratoryServicePoint(Location location);

    QueueServicePointConceptMap saveServicePointConceptMap(QueueServicePointConceptMap conceptMap);

    QueueServicePointConceptMap getServicePointConceptMapByUuid(String uuid);

    List<QueueServicePointConceptMap> getAllServicePointConceptMaps(boolean includeInactive);
}
