package org.openmrs.module.rwandaemr.pathology;

import lombok.Getter;
import lombok.Setter;
import org.apache.commons.lang.BooleanUtils;
import org.openmrs.BaseOpenmrsData;
import org.openmrs.Encounter;

import java.util.Date;

/**
 * A pathology request, from the time the lab receives its specimen.  There is one case for each request encounter, and
 * its accession number is recorded on each pathology order of the encounter.
 */
@Getter
@Setter
public class PathologyCase extends BaseOpenmrsData {

	private Integer pathologyCaseId;

	/**
	 * The request encounter
	 */
	private Integer encounterId;

	/**
	 * Null for a specimen rejected before it was received, so that it uses no number
	 */
	private String accessionNumber;

	/**
	 * Histopathology or cytology, from the tests of the request when the lab received or rejected its specimen
	 */
	private PathologyCaseKind kind = PathologyCaseKind.PATHOLOGY;

	private PathologyStatus status;

	private String rejectionReason;

	/**
	 * The pathology report, whose results move the case through the lab, or null until the report is first saved
	 */
	private Encounter reportEncounter;

	/**
	 * When the patient was sent the SMS that their result is available, after the case was signed out
	 */
	private Date datePatientNotified;

	/**
	 * Why the SMS could not be sent, if it failed
	 */
	private String patientNotificationError;

	@Override
	public Integer getId() {
		return pathologyCaseId;
	}

	@Override
	public void setId(Integer id) {
		this.pathologyCaseId = id;
	}

	/**
	 * @return the report of the case, or null if it has none or it was voided: a voided report no longer reports the case,
	 * which can then be reported again
	 */
	public Encounter getActiveReportEncounter() {
		return reportEncounter == null || BooleanUtils.isTrue(reportEncounter.getVoided()) ? null : reportEncounter;
	}

	public Integer getReportEncounterId() {
		Encounter report = getActiveReportEncounter();
		return report == null ? null : report.getEncounterId();
	}

	public String getReportEncounterUuid() {
		Encounter report = getActiveReportEncounter();
		return report == null ? null : report.getUuid();
	}
}
