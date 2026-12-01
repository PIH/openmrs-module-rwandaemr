package org.openmrs.module.rwandaemr.htmlformentry;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.Encounter;
import org.openmrs.Order;
import org.openmrs.api.APIException;
import org.openmrs.api.context.Context;
import org.openmrs.module.htmlformentry.CustomFormSubmissionAction;
import org.openmrs.module.htmlformentry.FormEntryContext;
import org.openmrs.module.htmlformentry.FormEntrySession;
import org.openmrs.module.rwandaemr.radiology.RadiologyReportService;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Once HTML Form Entry has saved a radiology report form, records it as the report of the radiology test it was filled
 * in for.
 * <p>
 * HTML Form Entry may have committed the form's encounter already when this runs.  So if the report can't be recorded
 * for a new form (no answer, too long, the test changed since the form was opened), the form just saved is voided before
 * the error is shown, and saving it again does not leave a second form.  An edited form stays saved, and the error says
 * that its report was not changed.
 */
public class RadiologyReportFormSubmissionAction implements CustomFormSubmissionAction {

	private static final Log log = LogFactory.getLog(RadiologyReportFormSubmissionAction.class);

	private final Integer orderId;

	public RadiologyReportFormSubmissionAction(Integer orderId) {
		this.orderId = orderId;
	}

	@Override
	public void applyAction(FormEntrySession session) {
		FormEntryContext.Mode mode = session.getContext().getMode();
		if (mode != FormEntryContext.Mode.ENTER && mode != FormEntryContext.Mode.EDIT) {
			return;
		}
		Encounter encounter = session.getEncounter();
		if (encounter == null) {
			throw new IllegalStateException("Unable to record the radiology report without an encounter");
		}
		Order order = Context.getOrderService().getOrder(orderId);
		if (order == null) {
			throw new IllegalStateException("Radiology order " + orderId + " not found");
		}
		try {
			getRadiologyReportService().saveFormReport(order, encounter, session.getXmlDefinition());
		}
		catch (RuntimeException e) {
			String reason = StringUtils.defaultIfBlank(e.getMessage(), "the report could not be recorded");
			if (mode == FormEntryContext.Mode.EDIT) {
				throw new APIException("The form was saved, but the report of " + order.getOrderNumber()
						+ " was not changed: " + reason, e);
			}
			voidUnlinkedForm(encounter, reason);
			throw new APIException("The report of " + order.getOrderNumber() + " was not saved: " + reason, e);
		}
	}

	/**
	 * Voids the form just saved when its report could not be recorded.  Inside a transaction (when HTML Form Entry saves
	 * the form in one), the error rolls the form back already.
	 */
	protected void voidUnlinkedForm(Encounter encounter, String reason) {
		if (encounter.getEncounterId() == null || TransactionSynchronizationManager.isActualTransactionActive()) {
			return;
		}
		try {
			Context.getEncounterService().voidEncounter(encounter, StringUtils.abbreviate("Radiology report not saved: " + reason, 255));
		}
		catch (RuntimeException e) {
			log.error("Unable to void radiology report form encounter " + encounter.getEncounterId()
					+ " whose report could not be saved", e);
		}
	}

	public Integer getOrderId() {
		return orderId;
	}

	protected RadiologyReportService getRadiologyReportService() {
		return Context.getRegisteredComponent("radiologyReportService", RadiologyReportService.class);
	}
}
