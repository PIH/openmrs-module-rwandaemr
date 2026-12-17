package org.openmrs.module.rwandaemr.htmlformentry;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.lang3.StringEscapeUtils;
import org.apache.commons.lang3.StringUtils;
import org.openmrs.Concept;
import org.openmrs.Encounter;
import org.openmrs.Patient;
import org.openmrs.TestOrder;
import org.openmrs.api.context.Context;
import org.openmrs.module.htmlformentry.FormEntryContext;
import org.openmrs.web.WebConstants;
import org.openmrs.module.htmlformentry.FormEntrySession;
import org.openmrs.module.htmlformentry.FormSubmissionError;
import org.openmrs.module.htmlformentry.HtmlFormEntryUtil;
import org.openmrs.module.htmlformentry.action.FormSubmissionControllerAction;
import org.openmrs.module.htmlformentry.element.HtmlGeneratorElement;
import org.openmrs.module.htmlformentry.widget.DropdownWidget;
import org.openmrs.module.htmlformentry.widget.ErrorWidget;
import org.openmrs.module.htmlformentry.widget.Option;
import org.openmrs.module.rwandaemr.pathology.PathologyCase;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseKind;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseRepository;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseService;
import org.openmrs.module.rwandaemr.pathology.PathologyConfig;
import org.openmrs.module.rwandaemr.pathology.PathologyStatus;
import org.openmrs.module.rwandaemr.pathology.queue.PathologyQueueRow;
import org.openmrs.module.rwandaemr.pathology.queue.PathologyQueueService;

import javax.servlet.http.HttpServletRequest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Links a pathology report to the case of the pathology lab it reports on.  Saving the report moves the case to the
 * steps the report has results for, given by the questions of each step:
 * <pre>
 * &lt;pathologyCase grossedConcepts="..." processedConcepts="..." additionalStainsConcepts="..."
 *                sentForReviewConcepts="..."/&gt;
 * </pre>
 * Saving the report never signs the case out: a pathologist signs it out from the pathology queue.  A signedOutConcepts
 * attribute is ignored.
 * <p>
 * A cytology report has kind="CYTOLOGY": it reports on cytology cases only, and saving it puts the case under review,
 * so it needs no step attributes.  Without the attribute, the report is a pathology report and reports on pathology
 * cases only.
 * Each attribute lists concepts by uuid, mapping or id, separated by commas.  A report opened from the pathology queue
 * chooses its case from the pathologyRequestId parameter of the page.  A report of a specimen examined elsewhere is not a
 * case of the lab, and is saved without one.
 * <p>
 * Choosing the case fills the questions of the report the request already answers, given by the id of each question's
 * obs tag: accessionNumberField, surgeryDateField, receivedDateField, physicianField, facilityField and
 * clinicalInformationField.  Only empty questions are filled, so nothing typed or saved on the report is replaced.
 * <p>
 * A signed out report is final: only a pathologist can change it.
 */
public class PathologyCaseElement implements HtmlGeneratorElement, FormSubmissionControllerAction {

	public static final String REQUEST_PARAMETER = "pathologyRequestId";

	/**
	 * The questions of the report filled from the request, by the attribute giving the id of each
	 */
	private static final Map<String, String> FILL_ATTRIBUTES = new LinkedHashMap<String, String>();
	static {
		FILL_ATTRIBUTES.put("accessionNumberField", "accessionNumber");
		FILL_ATTRIBUTES.put("surgeryDateField", "surgeryDate");
		FILL_ATTRIBUTES.put("receivedDateField", "receivedDate");
		FILL_ATTRIBUTES.put("physicianField", "physician");
		FILL_ATTRIBUTES.put("facilityField", "facility");
		FILL_ATTRIBUTES.put("clinicalInformationField", "clinicalInformation");
	}

	private static final Map<String, PathologyStatus> STEP_ATTRIBUTES = new LinkedHashMap<String, PathologyStatus>();
	static {
		STEP_ATTRIBUTES.put("grossedConcepts", PathologyStatus.GROSSED);
		STEP_ATTRIBUTES.put("processedConcepts", PathologyStatus.PROCESSED);
		STEP_ATTRIBUTES.put("additionalStainsConcepts", PathologyStatus.ADDITIONAL_STAINS);
		STEP_ATTRIBUTES.put("sentForReviewConcepts", PathologyStatus.SENT_FOR_REVIEW);
	}

	private final DropdownWidget caseWidget = new DropdownWidget();

	private final ErrorWidget errorWidget = new ErrorWidget();

	private final Map<PathologyStatus, Set<Concept>> resultsOfSteps = new EnumMap<PathologyStatus, Set<Concept>>(PathologyStatus.class);

	/**
	 * The case the report was saved for, if it is being viewed or edited
	 */
	private final PathologyCase linkedCase;

	private final Map<String, String> caseLabels = new LinkedHashMap<String, String>();

	/**
	 * The id of each question of the report filled from the request, by what fills it
	 */
	private final Map<String, String> fieldsToFill = new LinkedHashMap<String, String>();

	/**
	 * What the request of each case to choose fills on the report, by the case's request encounter
	 */
	private final Map<String, Map<String, String>> requestDetails = new LinkedHashMap<String, Map<String, String>>();

	/**
	 * True if the report is signed out and the user cannot change it
	 */
	private final boolean locked;

	/**
	 * The kind of cases the report is for
	 */
	private final PathologyCaseKind kind;

	public PathologyCaseElement(FormEntryContext context, Map<String, String> parameters) {
		kind = PathologyCaseKind.fromName(parameters.get("kind"));
		for (Map.Entry<String, PathologyStatus> attribute : STEP_ATTRIBUTES.entrySet()) {
			resultsOfSteps.put(attribute.getValue(), getConcepts(parameters, attribute.getKey()));
		}
		for (Map.Entry<String, String> attribute : FILL_ATTRIBUTES.entrySet()) {
			String fieldId = StringUtils.trimToNull(parameters.get(attribute.getKey()));
			if (fieldId != null) {
				fieldsToFill.put(attribute.getValue(), fieldId);
			}
		}
		linkedCase = getLinkedCase(context);
		locked = linkedCase != null && linkedCase.getStatus() == PathologyStatus.SIGNED_OUT
				&& !Context.hasPrivilege(PathologyConfig.PRIVILEGE_SIGN_OUT);
		for (PathologyCase pathologyCase : getCasesToChoose(linkedCase, context.getExistingPatient(), kind)) {
			caseLabels.put(pathologyCase.getEncounterId().toString(), getLabel(pathologyCase));
		}
		if (!fieldsToFill.isEmpty() && !caseLabels.isEmpty() && FormEntryContext.Mode.VIEW != context.getMode()) {
			for (PathologyQueueRow request : getQueueService().getRequests(context.getExistingPatient())) {
				String key = request.getEncounterId().toString();
				if (caseLabels.containsKey(key)) {
					requestDetails.put(key, getRequestDetails(request));
				}
			}
		}

		context.registerWidget(caseWidget);
		context.registerErrorWidget(caseWidget, errorWidget);
		caseWidget.addOption(new Option(getMessage("rwandaemr.pathology.case.none"), "", false));
		for (Map.Entry<String, String> caseLabel : caseLabels.entrySet()) {
			caseWidget.addOption(new Option(caseLabel.getValue(), caseLabel.getKey(), false));
		}
		if (linkedCase != null) {
			caseWidget.setInitialValue(linkedCase.getEncounterId().toString());
		}
	}

	@Override
	public String generateHtml(FormEntryContext context) {
		if (FormEntryContext.Mode.VIEW == context.getMode()) {
			String label = linkedCase == null ? getMessage("rwandaemr.pathology.case.none") : getLabel(linkedCase);
			return "<span class=\"value\">" + StringEscapeUtils.escapeHtml4(label) + "</span>";
		}
		String fieldName = context.getFieldName(caseWidget);
		// The behaviour of the tag is in scripts/pathology/pathologyCase.js, which reads these settings
		Map<String, Object> config = new LinkedHashMap<String, Object>();
		config.put("fieldName", fieldName);
		config.put("requestParameter", REQUEST_PARAMETER);
		config.put("details", requestDetails);
		config.put("fields", fieldsToFill);
		String script = "<script type=\"application/json\" id=\"pathology-case-config\">" + toJson(config) + "</script>" +
				"<script type=\"text/javascript\" src=\"/" + WebConstants.WEBAPP_NAME +
				"/ms/uiframework/resource/rwandaemr/scripts/pathology/pathologyCase.js\"></script>";
		String help = "<div class=\"pathology-case-help\" style=\"font-size: 0.9em; color: #607d8b;\">" +
				getMessage("rwandaemr.pathology.case.help") + "</div>";
		String lockedWarning = locked ? "<div class=\"pathology-case-locked\" style=\"color: #9f1d1d; font-weight: bold;\">" +
				getMessage("rwandaemr.pathology.case.locked") + "</div>" : "";
		return lockedWarning + caseWidget.generateHtml(context) + errorWidget.generateHtml(context) + help + script;
	}

	@Override
	public Collection<FormSubmissionError> validateSubmission(FormEntryContext context, HttpServletRequest request) {
		List<FormSubmissionError> errors = new ArrayList<FormSubmissionError>();
		if (locked) {
			errors.add(new FormSubmissionError(caseWidget, getMessage("rwandaemr.pathology.case.locked")));
			return errors;
		}
		String value = getSubmittedValue(context, request);
		if (value == null) {
			return errors;
		}
		if (!caseLabels.containsKey(value)) {
			errors.add(new FormSubmissionError(caseWidget, getMessage("rwandaemr.pathology.case.noLongerInLab")));
		}
		else if (!Context.hasPrivilege(PathologyConfig.PRIVILEGE_PROCESS_SPECIMENS)
				&& !Context.hasPrivilege(PathologyConfig.PRIVILEGE_SIGN_OUT)) {
			errors.add(new FormSubmissionError(caseWidget, getMessage("rwandaemr.pathology.case.noPermission")));
		}
		return errors;
	}

	@Override
	public void handleSubmission(FormEntrySession session, HttpServletRequest request) {
		String value = getSubmittedValue(session.getContext(), request);
		if (value != null) {
			session.getSubmissionActions().addCustomFormSubmissionAction(
					new PathologyReportSubmissionAction(Integer.valueOf(value), resultsOfSteps));
		}
	}

	private String getSubmittedValue(FormEntryContext context, HttpServletRequest request) {
		Object value = caseWidget.getValue(context, request);
		return value == null ? null : StringUtils.trimToNull(value.toString());
	}

	/**
	 * @return the case the report is being viewed or edited for, or null for a new report
	 */
	static PathologyCase getLinkedCase(FormEntryContext context) {
		Encounter existing = context.getExistingEncounter();
		return existing == null || existing.getEncounterId() == null ? null :
				getCaseRepository().getCaseByReport(existing.getEncounterId());
	}

	/**
	 * @return the case the report was saved for, or else the patient's cases of the kind in the lab that have no report
	 * yet
	 */
	static List<PathologyCase> getCasesToChoose(PathologyCase linkedCase, Patient patient, PathologyCaseKind kind) {
		List<PathologyCase> ret = new ArrayList<PathologyCase>();
		if (linkedCase != null) {
			ret.add(linkedCase);
			return ret;
		}
		if (patient == null || patient.getPatientId() == null) {
			return ret;
		}
		for (PathologyCase pathologyCase : getCaseRepository().getCasesOfPatient(patient.getPatientId())) {
			if (pathologyCase.getKind() == kind && pathologyCase.getStatus().isInLab()
					&& pathologyCase.getReportEncounterId() == null) {
				ret.add(pathologyCase);
			}
		}
		return ret;
	}

	/**
	 * @return what the request fills on the report.  The date of surgery is the one on the request form, or else the date
	 * of the request.
	 */
	private Map<String, String> getRequestDetails(PathologyQueueRow request) {
		Map<String, String> ret = new LinkedHashMap<String, String>();
		ret.put("accessionNumber", request.getAccessionNumber());
		ret.put("surgeryDate", formatDate(request.getSurgeryDate() != null ? request.getSurgeryDate() : request.getTimeRequested()));
		ret.put("receivedDate", formatDate(request.getTimeReceived()));
		ret.put("physician", request.getRequestingPhysician());
		ret.put("facility", request.getHospitalOfOrigin());
		ret.put("clinicalInformation", request.getClinicalInformation());
		return ret;
	}

	/**
	 * @return the date as the date widgets of a form take it
	 */
	private String formatDate(Date date) {
		return date == null ? null : new SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(date);
	}

	/**
	 * @return the value as JavaScript to put in a script element
	 */
	private String toJson(Object value) {
		try {
			return new ObjectMapper().writeValueAsString(value).replace("</", "<\\/");
		}
		catch (JsonProcessingException e) {
			throw new IllegalStateException("Unable to write the details of the pathology requests", e);
		}
	}

	private String getLabel(PathologyCase pathologyCase) {
		List<String> tests = new ArrayList<String>();
		Encounter request = Context.getEncounterService().getEncounter(pathologyCase.getEncounterId());
		for (TestOrder order : getCaseService().getActiveOrders(request)) {
			tests.add(order.getConcept().getDisplayString());
		}
		return StringUtils.defaultString(pathologyCase.getAccessionNumber()) + " - " + StringUtils.join(tests, ", ")
				+ " (" + pathologyCase.getKind().getStatusLabel(pathologyCase.getStatus()) + ")";
	}

	/**
	 * @return the message of the user's locale.  The help and the warning are HTML, so their messages are HTML too.
	 */
	private String getMessage(String key) {
		return Context.getMessageSourceService().getMessage(key);
	}

	private Set<Concept> getConcepts(Map<String, String> parameters, String attribute) {
		Set<Concept> ret = new HashSet<Concept>();
		for (String reference : StringUtils.split(StringUtils.defaultString(parameters.get(attribute)), ",")) {
			Concept concept = HtmlFormEntryUtil.getConcept(reference.trim());
			if (concept == null) {
				throw new IllegalArgumentException("Cannot find concept " + reference.trim() + " in the " + attribute
						+ " attribute of pathologyCase");
			}
			ret.add(concept);
		}
		return ret;
	}

	private static PathologyCaseRepository getCaseRepository() {
		return Context.getRegisteredComponents(PathologyCaseRepository.class).get(0);
	}

	private PathologyCaseService getCaseService() {
		return Context.getRegisteredComponents(PathologyCaseService.class).get(0);
	}

	private PathologyQueueService getQueueService() {
		return Context.getRegisteredComponents(PathologyQueueService.class).get(0);
	}
}
