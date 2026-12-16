package org.openmrs.module.rwandaemr.htmlformentry;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.api.APIException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.apache.commons.lang3.StringUtils;
import org.openmrs.Concept;
import org.openmrs.Encounter;
import org.openmrs.Obs;
import org.openmrs.api.context.Context;
import org.openmrs.module.htmlformentry.CustomFormSubmissionAction;
import org.openmrs.module.htmlformentry.FormEntryContext;
import org.openmrs.module.htmlformentry.FormEntrySession;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseService;
import org.openmrs.module.rwandaemr.pathology.PathologyStatus;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Once HTML Form Entry has saved a pathology report, moves its case to the steps the report has results for.
 * <p>
 * HTML Form Entry may have committed the report's encounter already when this runs.  So if the case can't be updated
 * for a new report (the specimen was rejected, or another report was saved for the case meanwhile), the report just
 * saved is voided before the error is shown, and saving it again does not leave a second report.  An edited report
 * stays saved, and the error says that its case was not updated.
 */
public class PathologyReportSubmissionAction implements CustomFormSubmissionAction {

	private static final Log log = LogFactory.getLog(PathologyReportSubmissionAction.class);

	private final Integer requestEncounterId;

	/**
	 * The questions of the report whose answers show that each step was done
	 */
	private final Map<PathologyStatus, Set<Concept>> resultsOfSteps;

	public PathologyReportSubmissionAction(Integer requestEncounterId, Map<PathologyStatus, Set<Concept>> resultsOfSteps) {
		this.requestEncounterId = requestEncounterId;
		this.resultsOfSteps = resultsOfSteps;
	}

	@Override
	public void applyAction(FormEntrySession session) {
		FormEntryContext.Mode mode = session.getContext().getMode();
		if (mode != FormEntryContext.Mode.ENTER && mode != FormEntryContext.Mode.EDIT) {
			return;
		}
		Encounter report = session.getEncounter();
		if (report == null) {
			throw new IllegalStateException("Unable to record the pathology report without an encounter");
		}
		Encounter request = Context.getEncounterService().getEncounter(requestEncounterId);
		if (request == null) {
			throw new IllegalStateException("Pathology request " + requestEncounterId + " not found");
		}
		try {
			getPathologyCaseService().recordReport(request, report, getStepsWithResults(report.getAllObs(false)));
		}
		catch (RuntimeException e) {
			String reason = StringUtils.defaultIfBlank(e.getMessage(), "the case could not be updated");
			if (mode == FormEntryContext.Mode.EDIT) {
				throw new APIException("The report was saved, but its pathology case was not updated: " + reason, e);
			}
			voidUnlinkedReport(report, reason);
			throw new APIException("The pathology report was not saved: " + reason, e);
		}
	}

	/**
	 * Voids the report just saved when its case could not be updated.  Inside a transaction (when HTML Form Entry saves
	 * the form in one), the error rolls the report back already.
	 */
	protected void voidUnlinkedReport(Encounter report, String reason) {
		if (report.getEncounterId() == null || TransactionSynchronizationManager.isActualTransactionActive()) {
			return;
		}
		try {
			Context.getEncounterService().voidEncounter(report, StringUtils.abbreviate("Pathology report not saved: " + reason, 255));
		}
		catch (RuntimeException e) {
			log.error("Unable to void pathology report encounter " + report.getEncounterId() + " whose case was not updated", e);
		}
	}

	/**
	 * @return the steps that the given observations of the report have results for
	 */
	Set<PathologyStatus> getStepsWithResults(Collection<Obs> observations) {
		Set<PathologyStatus> ret = EnumSet.noneOf(PathologyStatus.class);
		for (Obs obs : observations) {
			if (obs.getVoided() || obs.isObsGrouping() || !hasValue(obs)) {
				continue;
			}
			for (Map.Entry<PathologyStatus, Set<Concept>> step : resultsOfSteps.entrySet()) {
				if (step.getValue().contains(obs.getConcept())) {
					ret.add(step.getKey());
				}
			}
		}
		return ret;
	}

	private boolean hasValue(Obs obs) {
		return obs.getValueCoded() != null || obs.getValueNumeric() != null || obs.getValueDatetime() != null
				|| obs.getValueDrug() != null || StringUtils.isNotBlank(obs.getValueText())
				|| StringUtils.isNotBlank(obs.getValueComplex());
	}

	protected PathologyCaseService getPathologyCaseService() {
		return Context.getRegisteredComponents(PathologyCaseService.class).get(0);
	}
}
