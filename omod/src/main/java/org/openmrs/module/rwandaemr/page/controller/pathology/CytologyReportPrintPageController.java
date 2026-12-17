package org.openmrs.module.rwandaemr.page.controller.pathology;

import org.apache.commons.lang.StringUtils;
import org.openmrs.Encounter;
import org.openmrs.EncounterProvider;
import org.openmrs.Obs;
import org.openmrs.Order;
import org.openmrs.Patient;
import org.openmrs.Provider;
import org.openmrs.User;
import org.openmrs.api.context.Context;
import org.openmrs.module.rwandaemr.RwandaEmrConfig;
import org.openmrs.module.rwandaemr.htmlformentry.CytologyLabResultsHtml;
import org.openmrs.module.rwandaemr.pathology.CytologyLabResults;
import org.openmrs.module.rwandaemr.pathology.LabTestResult;
import org.openmrs.module.rwandaemr.pathology.PathologyCase;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseKind;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseRepository;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseStatusChange;
import org.openmrs.module.rwandaemr.pathology.PathologyConfig;
import org.openmrs.module.rwandaemr.pathology.PathologyStatus;
import org.openmrs.ui.framework.annotation.SpringBean;
import org.openmrs.ui.framework.page.PageModel;
import org.springframework.web.bind.annotation.RequestParam;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Printable cytopathology and peripheral blood film report of a signed out cytology case, laid out as the paper
 * Cytopathology/PBF report.  The microbiology, biochemistry and fluid cell count are the results the routine lab
 * reported for the tests ordered with the request, so that all the results of the sample are in one report.
 */
public class CytologyReportPrintPageController {

	/**
	 * What is printed from the report or the request, as named in the cytology.report.printConcepts configuration
	 */
	static final String[] PRINTED = { "specimenSource", "collectionDate", "clinicalHistory", "specimenAdequacy",
			"macroscopicDescription", "microscopicFindings", "conclusion", "labTestsComments", "cellCountComments",
			"redBloodCells", "whiteBloodCells", "platelets", "pbfConclusion" };

	public void get(PageModel model,
					@RequestParam(value = "request") String requestRef,
					@SpringBean PathologyCaseRepository caseRepository,
					@SpringBean PathologyConfig pathologyConfig,
					@SpringBean CytologyLabResults cytologyLabResults,
					@SpringBean RwandaEmrConfig rwandaEmrConfig) {

		boolean authorized = Context.hasPrivilege(PathologyConfig.PRIVILEGE_VIEW_QUEUE)
				|| Context.hasPrivilege(PathologyConfig.PRIVILEGE_PATIENT_ORDERS)
				|| Context.hasPrivilege(PathologyConfig.PRIVILEGE_PROCESS_SPECIMENS)
				|| Context.hasPrivilege(PathologyConfig.PRIVILEGE_SIGN_OUT);
		model.addAttribute("authorized", authorized);
		model.addAttribute("error", null);
		if (!authorized) {
			return;
		}

		Encounter request = PathologyReportPrintPageController.getEncounter(requestRef);
		PathologyCase cytologyCase = request == null ? null : caseRepository.getCase(request.getEncounterId());
		Encounter report = cytologyCase == null || cytologyCase.getReportEncounterId() == null ? null :
				Context.getEncounterService().getEncounter(cytologyCase.getReportEncounterId());
		if (report == null || report.getVoided() || cytologyCase.getKind() != PathologyCaseKind.CYTOLOGY) {
			model.addAttribute("error", "There is no cytology report for this request yet.");
			return;
		}
		if (cytologyCase.getStatus() != PathologyStatus.SIGNED_OUT) {
			model.addAttribute("error", "This report is not signed out yet. Only a signed out report can be printed.");
			return;
		}

		Patient patient = report.getPatient();
		model.addAttribute("patientName", patient.getPersonName() == null ? "" : patient.getPersonName().getFullName());
		model.addAttribute("patientIdentifier", PathologyReportPrintPageController.getPrimaryCareId(patient, rwandaEmrConfig));
		model.addAttribute("birthdate", PathologyReportPrintPageController.format(patient.getBirthdate()));
		model.addAttribute("gender", patient.getGender());
		model.addAttribute("accessionNumber", cytologyCase.getAccessionNumber());
		model.addAttribute("labPhoneNumber", pathologyConfig.getLabPhoneNumber());
		model.addAttribute("logo", pathologyConfig.getReportLogo());
		model.addAttribute("facility", report.getLocation() == null ? null : report.getLocation().getName());
		model.addAttribute("orderingClinician", getOrderingClinician(request));

		// What the request recorded (such as the specimen source) is printed from the request, unless the report has it
		Map<String, String> printConcepts = pathologyConfig.getReportPrintConcepts(PathologyCaseKind.CYTOLOGY);
		for (String printed : PRINTED) {
			String value = PathologyReportPrintPageController.getValue(report, printConcepts.get(printed));
			if (value == null) {
				value = PathologyReportPrintPageController.getValue(request, printConcepts.get(printed));
			}
			model.addAttribute(printed, value);
		}
		// The source is printed with its details, such as the side of a pleural fluid, and the collection with its time
		String specimenDetails = pathologyConfig.getSpecimenNonCoded(PathologyCaseKind.CYTOLOGY) == null ? null :
				PathologyReportPrintPageController.getValue(request,
						pathologyConfig.getSpecimenNonCoded(PathologyCaseKind.CYTOLOGY).getUuid());
		model.addAttribute("specimenSource", joinSpecimen((String) model.get("specimenSource"), specimenDetails));
		Date collected = getDatetime(request, printConcepts.get("collectionDate"));
		if (collected != null) {
			model.addAttribute("collectionDate", new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ENGLISH).format(collected));
		}

		// The results the routine lab reported for the other tests of the request
		List<LabTestResult> labTests = cytologyLabResults.getMicrobiologyAndBiochemistry(request);
		List<LabTestResult> cellCount = cytologyLabResults.getCellCount(request);
		model.addAttribute("labResultsStyle", CytologyLabResultsHtml.STYLE);
		model.addAttribute("labTests", labTests.isEmpty() ? null :
				CytologyLabResultsHtml.render(labTests, "rwandaemr.cytology.labResults.noTestsOrdered"));
		model.addAttribute("cellCount", cellCount.isEmpty() ? null :
				CytologyLabResultsHtml.render(cellCount, "rwandaemr.cytology.labResults.cellCountNotOrdered"));

		PathologyCaseStatusChange signOut = null;
		List<PathologyCaseStatusChange> history = caseRepository.getHistories(
				Collections.singleton(cytologyCase.getPathologyCaseId())).get(cytologyCase.getPathologyCaseId());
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
		model.addAttribute("signoutDate", PathologyReportPrintPageController.format(
				signOut != null ? signOut.getDate() : report.getEncounterDatetime()));
		model.addAttribute("printedOn", new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ENGLISH).format(new Date()));
	}

	/**
	 * @return who ordered the cytology tests, or else who entered the request
	 */
	static String getOrderingClinician(Encounter request) {
		for (Order order : request.getOrders()) {
			if (!Boolean.TRUE.equals(order.getVoided()) && order.getOrderer() != null) {
				return getName(order.getOrderer());
			}
		}
		for (EncounterProvider provider : request.getActiveEncounterProviders()) {
			return getName(provider.getProvider());
		}
		return null;
	}

	static String joinSpecimen(String source, String details) {
		if (StringUtils.isBlank(details)) {
			return source;
		}
		return StringUtils.isBlank(source) ? details : source + ": " + details;
	}

	private static Date getDatetime(Encounter encounter, String conceptUuid) {
		if (encounter == null || conceptUuid == null) {
			return null;
		}
		for (Obs obs : encounter.getAllObs(false)) {
			if (obs.getConcept() != null && conceptUuid.equals(obs.getConcept().getUuid()) && obs.getValueDatetime() != null) {
				return obs.getValueDatetime();
			}
		}
		return null;
	}

	private static String getName(Provider provider) {
		if (provider.getPerson() != null && provider.getPerson().getPersonName() != null) {
			return provider.getPerson().getPersonName().getFullName();
		}
		return StringUtils.defaultString(provider.getName());
	}
}
