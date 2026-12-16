package org.openmrs.module.rwandaemr.pathology;

import org.openmrs.Encounter;
import org.openmrs.Form;
import org.openmrs.Obs;
import org.openmrs.api.APIException;
import org.openmrs.api.context.Context;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * A signed out pathology report is final: only a pathologist can change or void it, however it is saved (the report
 * form, REST, the legacy UI...).  Checked when an encounter or obs is saved or voided through the OpenMRS services, by
 * {@link PathologyReportLockSaveHandler} and {@link PathologyReportLockVoidHandler}.
 */
@Component
public class PathologyReportLock {

	public static final String LOCKED_MESSAGE = "This pathology report is signed out. Only a pathologist can change it.";

	private final PathologyCaseRepository caseRepository;

	private final PathologyConfig pathologyConfig;

	public PathologyReportLock(@Autowired PathologyCaseRepository caseRepository, @Autowired PathologyConfig pathologyConfig) {
		this.caseRepository = caseRepository;
		this.pathologyConfig = pathologyConfig;
	}

	/**
	 * @throws APIException if the object is, or is part of, a signed out pathology report and the user is not a
	 * pathologist
	 */
	public void checkNotLocked(Object object) {
		Encounter encounter = object instanceof Encounter ? (Encounter) object
				: object instanceof Obs ? ((Obs) object).getEncounter() : null;
		// Only the encounters of the report forms are pathology or cytology reports, so other saves are not looked up
		if (encounter == null || encounter.getEncounterId() == null || !isReportForm(encounter.getForm())
				|| canChangeSignedOutReports()) {
			return;
		}
		PathologyCase pathologyCase = caseRepository.getCaseByReport(encounter.getEncounterId());
		if (pathologyCase != null && pathologyCase.getStatus() == PathologyStatus.SIGNED_OUT) {
			throw new APIException(LOCKED_MESSAGE);
		}
	}

	private boolean isReportForm(Form form) {
		if (form == null) {
			return false;
		}
		for (PathologyCaseKind kind : PathologyCaseKind.values()) {
			if (form.getUuid().equals(pathologyConfig.getReportFormUuid(kind))) {
				return true;
			}
		}
		return false;
	}

	protected boolean canChangeSignedOutReports() {
		return Context.hasPrivilege(PathologyConfig.PRIVILEGE_SIGN_OUT);
	}
}
