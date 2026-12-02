package org.openmrs.module.rwandaemr.pathology;

import lombok.Getter;
import lombok.Setter;
import org.apache.commons.lang.BooleanUtils;
import org.openmrs.BaseOpenmrsData;
import org.openmrs.Encounter;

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

	private PathologyStatus status;

	private String rejectionReason;

	/**
	 * The pathology report, whose results move the case through the lab, or null until the report is first saved
	 */
	private Encounter reportEncounter;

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
