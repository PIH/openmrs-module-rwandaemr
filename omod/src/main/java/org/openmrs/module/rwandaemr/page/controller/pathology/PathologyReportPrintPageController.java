package org.openmrs.module.rwandaemr.page.controller.pathology;

import org.apache.commons.lang.StringUtils;
import org.openmrs.Encounter;
import org.openmrs.EncounterProvider;
import org.openmrs.Obs;
import org.openmrs.Patient;
import org.openmrs.PatientIdentifier;
import org.openmrs.User;
import org.openmrs.api.context.Context;
import org.openmrs.module.rwandaemr.RwandaEmrConfig;
import org.openmrs.module.rwandaemr.pathology.PathologyCase;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseKind;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseRepository;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseStatusChange;
import org.openmrs.module.rwandaemr.pathology.PathologyConfig;
import org.openmrs.module.rwandaemr.pathology.PathologyStatus;
import org.openmrs.ui.framework.UiUtils;
import org.openmrs.ui.framework.annotation.SpringBean;
import org.openmrs.ui.framework.page.PageModel;
import org.springframework.web.bind.annotation.RequestParam;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/**
 * Printable pathology report of a signed out case, laid out as the report the lab gave before, for the patient to take
 * to their doctor.  The print dialog also saves it as a PDF.
 */
public class PathologyReportPrintPageController {

	/**
	 * What is printed from the report, as named in the pathology.report.printConcepts configuration
	 */
	static final String[] PRINTED = { "surgeryDate", "receptionDate", "sendingPhysician", "sendingFacility",
			"organSystem", "organ", "specimenDetail", "procedure", "grossDescription", "additionalStains",
			"microscopicExamination", "conclusion", "comment" };

	public String get(PageModel model,
					@RequestParam(value = "request") String requestRef,
					@SpringBean PathologyCaseRepository caseRepository,
					@SpringBean PathologyConfig pathologyConfig,
					@SpringBean RwandaEmrConfig rwandaEmrConfig,
					UiUtils ui) {

		boolean authorized = Context.hasPrivilege(PathologyConfig.PRIVILEGE_VIEW_QUEUE)
				|| Context.hasPrivilege(PathologyConfig.PRIVILEGE_PATIENT_ORDERS)
				|| Context.hasPrivilege(PathologyConfig.PRIVILEGE_PROCESS_SPECIMENS)
				|| Context.hasPrivilege(PathologyConfig.PRIVILEGE_SIGN_OUT);
		model.addAttribute("authorized", authorized);
		model.addAttribute("error", null);
		if (!authorized) {
			return null;
		}

		Encounter request = getEncounter(requestRef);
		PathologyCase pathologyCase = request == null ? null : caseRepository.getCase(request.getEncounterId());
		// A cytology report has a layout of its own
		if (pathologyCase != null && pathologyCase.getKind() == PathologyCaseKind.CYTOLOGY) {
			return "redirect:" + ui.pageLink("rwandaemr", "pathology/cytologyReportPrint",
					Collections.<String, Object>singletonMap("request", request.getUuid()));
		}
		Encounter report = pathologyCase == null || pathologyCase.getReportEncounterId() == null ? null :
				Context.getEncounterService().getEncounter(pathologyCase.getReportEncounterId());
		if (report == null || report.getVoided()) {
			model.addAttribute("error", "There is no report for this pathology request yet.");
			return null;
		}
		// Only the final report leaves the lab
		if (pathologyCase.getStatus() != PathologyStatus.SIGNED_OUT) {
			model.addAttribute("error", "This report is not signed out yet. Only a signed out report can be printed.");
			return null;
		}

		Patient patient = report.getPatient();
		model.addAttribute("patient", patient);
		model.addAttribute("patientName", patient.getPersonName() == null ? "" : patient.getPersonName().getFullName());
		model.addAttribute("patientIdentifier", getPrimaryCareId(patient, rwandaEmrConfig));
		model.addAttribute("birthdate", format(patient.getBirthdate()));
		model.addAttribute("gender", patient.getGender());

		Map<String, String> printConcepts = pathologyConfig.getReportPrintConcepts();
		String accessionNumber = StringUtils.isNotBlank(pathologyCase.getAccessionNumber()) ?
				pathologyCase.getAccessionNumber() : getValue(report, printConcepts.get("accessionNumber"));
		model.addAttribute("accessionNumber", accessionNumber);
		model.addAttribute("labPhoneNumber", pathologyConfig.getLabPhoneNumber());
		model.addAttribute("logo", pathologyConfig.getReportLogo());
		model.addAttribute("facility", report.getLocation() == null ? null : report.getLocation().getName());

		for (String printed : PRINTED) {
			model.addAttribute(printed, getValue(report, printConcepts.get(printed)));
		}

		// The pathologist who last signed the case out, and when
		PathologyCaseStatusChange signOut = null;
		List<PathologyCaseStatusChange> history = caseRepository.getHistories(
				Collections.singleton(pathologyCase.getPathologyCaseId())).get(pathologyCase.getPathologyCaseId());
		if (history != null) {
			for (PathologyCaseStatusChange change : history) {
				if (change.getStatus() == PathologyStatus.SIGNED_OUT) {
					signOut = change;
				}
			}
		}
		String pathologist = null;
		if (signOut != null && signOut.getUserId() != null) {
			User user = Context.getUserService().getUser(signOut.getUserId());
			if (user != null && user.getPersonName() != null) {
				pathologist = user.getPersonName().getFullName();
			}
		}
		if (pathologist == null) {
			for (EncounterProvider provider : report.getActiveEncounterProviders()) {
				pathologist = provider.getProvider().getName();
				break;
			}
		}
		model.addAttribute("pathologist", pathologist);
		// Signed out when the pathologist signed the case out, which can be after the report was started
		String signedOutOn = format(signOut != null ? signOut.getDate() : report.getEncounterDatetime());
		model.addAttribute("signoutDate", signedOutOn);
		model.addAttribute("validatedOn", signedOutOn);
		model.addAttribute("printedOn", new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ENGLISH).format(new Date()));
		return null;
	}

	/**
	 * @return the request encounter, given by id or uuid
	 */
	static Encounter getEncounter(String ref) {
		ref = StringUtils.trimToNull(ref);
		if (ref == null) {
			return null;
		}
		return StringUtils.isNumeric(ref) ? Context.getEncounterService().getEncounter(Integer.valueOf(ref)) :
				Context.getEncounterService().getEncounterByUuid(ref);
	}

	static String getPrimaryCareId(Patient patient, RwandaEmrConfig rwandaEmrConfig) {
		PatientIdentifier identifier = rwandaEmrConfig.getPrimaryCareIdentifierType() == null ? null :
				patient.getPatientIdentifier(rwandaEmrConfig.getPrimaryCareIdentifierType());
		if (identifier == null) {
			identifier = patient.getPatientIdentifier();
		}
		return identifier == null ? null : identifier.getIdentifier();
	}

	/**
	 * @return the answer of the report to the question, or null if it has none.  The organ is asked once for each body
	 * system, and only the system chosen has an answer.
	 */
	static String getValue(Encounter report, String conceptUuid) {
		if (conceptUuid == null) {
			return null;
		}
		for (Obs obs : report.getAllObs(false)) {
			if (obs.getConcept() == null || !conceptUuid.equals(obs.getConcept().getUuid())) {
				continue;
			}
			String value;
			if (obs.getValueCoded() != null) {
				String shortName = PathologyConfig.getShortNameOfPrefixedConcept(obs.getValueCoded());
				value = shortName != null ? shortName : obs.getValueCoded().getDisplayString();
			}
			else if (obs.getValueDatetime() != null) {
				value = format(obs.getValueDatetime());
			}
			else if (obs.getValueText() != null) {
				value = obs.getValueText();
			}
			else {
				value = obs.getValueAsString(Context.getLocale());
			}
			if (StringUtils.isNotBlank(value)) {
				return value.trim();
			}
		}
		return null;
	}

	static String format(Date date) {
		return date == null ? null : new SimpleDateFormat("dd/MM/yyyy", Locale.ENGLISH).format(date);
	}
}
