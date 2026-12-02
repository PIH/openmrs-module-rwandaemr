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
