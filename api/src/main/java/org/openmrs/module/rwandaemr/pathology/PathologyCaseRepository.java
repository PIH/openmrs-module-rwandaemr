package org.openmrs.module.rwandaemr.pathology;

import org.hibernate.FlushMode;
import org.hibernate.Session;
import org.openmrs.api.db.hibernate.DbSessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The cases of the pathology lab and the history of their statuses (Pathology.hbm.xml)
 */
@Component
public class PathologyCaseRepository {

	private final DbSessionFactory dbSessionFactory;

	public PathologyCaseRepository(@Autowired DbSessionFactory dbSessionFactory) {
		this.dbSessionFactory = dbSessionFactory;
	}

	/**
	 * @return the case of the request encounter, or null if the lab has not received or rejected its specimen
	 */
	@Transactional(readOnly = true)
	public PathologyCase getCase(Integer encounterId) {
		List<PathologyCase> found = getSession().createQuery("from PathologyCase c where c.voided = false " +
				"and c.encounterId = :encounterId", PathologyCase.class).setParameter("encounterId", encounterId).list();
		return found.isEmpty() ? null : found.get(0);
	}

	/**
	 * @return the case whose report is the given encounter, or null if it is not the report of a case
	 */
	@Transactional(readOnly = true)
	public PathologyCase getCaseByReport(Integer reportEncounterId) {
		// Read while an encounter or obs is being saved (see PathologyReportLockHandler): nothing is flushed first
		List<PathologyCase> found = getSession().createQuery("from PathologyCase c where c.voided = false " +
				"and c.reportEncounter.encounterId = :reportEncounterId", PathologyCase.class)
				.setParameter("reportEncounterId", reportEncounterId).setHibernateFlushMode(FlushMode.MANUAL).list();
		return found.isEmpty() ? null : found.get(0);
	}

	/**
	 * @return the cases of the patient's requests, oldest first
	 */
	@Transactional(readOnly = true)
	public List<PathologyCase> getCasesOfPatient(Integer patientId) {
		return getSession().createQuery("select c from PathologyCase c, Encounter e where c.voided = false " +
				"and e.encounterId = c.encounterId and e.patient.patientId = :patientId and e.voided = false " +
				"order by c.dateCreated, c.pathologyCaseId", PathologyCase.class).setParameter("patientId", patientId).list();
	}

	/**
	 * @return the cases of the given request encounters, by encounter id
	 */
	@Transactional(readOnly = true)
	public Map<Integer, PathologyCase> getCases(Collection<Integer> encounterIds) {
		Map<Integer, PathologyCase> ret = new HashMap<Integer, PathologyCase>();
		if (encounterIds == null || encounterIds.isEmpty()) {
			return ret;
		}
		for (PathologyCase pathologyCase : getSession().createQuery("from PathologyCase c where c.voided = false " +
				"and c.encounterId in (:encounterIds)", PathologyCase.class).setParameterList("encounterIds", encounterIds).list()) {
			ret.put(pathologyCase.getEncounterId(), pathologyCase);
		}
		return ret;
	}

	/**
	 * @return the history of the statuses of the given cases, oldest first, by case id
	 */
	@Transactional(readOnly = true)
	public Map<Integer, List<PathologyCaseStatusChange>> getHistories(Collection<Integer> caseIds) {
		Map<Integer, List<PathologyCaseStatusChange>> ret = new HashMap<Integer, List<PathologyCaseStatusChange>>();
		if (caseIds == null || caseIds.isEmpty()) {
			return ret;
		}
		for (PathologyCaseStatusChange change : getSession().createQuery("from PathologyCaseStatusChange s " +
				"where s.voided = false and s.pathologyCase.pathologyCaseId in (:caseIds) " +
				"order by s.dateCreated, s.pathologyCaseStatusId", PathologyCaseStatusChange.class)
				.setParameterList("caseIds", caseIds).list()) {
			ret.computeIfAbsent(change.getPathologyCase().getPathologyCaseId(),
					k -> new ArrayList<PathologyCaseStatusChange>()).add(change);
		}
		return ret;
	}

	/**
	 * Saves a new case, or the status of an existing one, and records the change in the case's history
	 */
	@Transactional
	public void saveCase(PathologyCase pathologyCase) {
		getSession().saveOrUpdate(pathologyCase);
		getSession().save(new PathologyCaseStatusChange(pathologyCase, pathologyCase.getStatus(),
				pathologyCase.getStatus() == PathologyStatus.REJECTED ? pathologyCase.getRejectionReason() : null));
	}

	/**
	 * Records the report of the case.  This is not a change of status, so it is not recorded in the case's history.
	 */
	@Transactional
	public void saveReportEncounter(PathologyCase pathologyCase) {
		getSession().saveOrUpdate(pathologyCase);
	}

	/**
	 * Records that the patient was told of the result, or why they could not be.  Not a change of status.
	 */
	@Transactional
	public void savePatientNotification(PathologyCase pathologyCase) {
		getSession().saveOrUpdate(pathologyCase);
	}

	private Session getSession() {
		return dbSessionFactory.getHibernateSessionFactory().getCurrentSession();
	}
}
