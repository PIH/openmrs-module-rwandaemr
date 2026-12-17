package org.openmrs.module.rwandaemr.pathology;

import org.openmrs.module.initializer.api.InitializerService;
import org.apache.commons.logging.LogFactory;
import org.apache.commons.logging.Log;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import org.apache.commons.lang.StringUtils;
import org.openmrs.Concept;
import org.openmrs.ConceptName;
import org.openmrs.Order;
import org.openmrs.OrderType;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.ConceptService;
import org.openmrs.api.OrderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Configuration of the pathology lab.  What is specific to a site (the order type, the request and report forms, and
 * the questions read from them) is set in the distribution with Initializer's jsonkeyvalues, under the keys of this
 * class; the rest with global properties.  Nothing site-specific is in the code.
 * <p>
 * Cytology requests are set up like pathology requests, under the same keys starting with cytology instead of pathology,
 * such as cytology.reportForm.uuid.  They use the pathology order type.
 */
@Component
public class PathologyConfig {

	/** jsonkeyvalues: the uuid of the order type pathology tests are ordered with */
	public static final String KEY_ORDER_TYPE = "pathology.orderType.uuid";

	/** jsonkeyvalues: the pathology request form, opened from the patient's pathology orders page, as an HTML Form Entry resource */
	public static final String KEY_REQUEST_FORM = "pathology.requestForm.resource";

	/** jsonkeyvalues: the uuid of the pathology report form, opened from the queue; saving its results moves the case */
	public static final String KEY_REPORT_FORM = "pathology.reportForm.uuid";

	/** jsonkeyvalues: the questions of the request form shown on the queue, by concept reference (uuid or mapping) */
	public static final String KEY_FACILITY = "pathology.request.facility.concept";
	public static final String KEY_HOSPITAL_OF_ORIGIN = "pathology.request.hospitalOfOrigin.concept";
	public static final String KEY_HOSPITAL_OF_ORIGIN_NON_CODED = "pathology.request.hospitalOfOriginNonCoded.concept";
	public static final String KEY_SPECIMEN = "pathology.request.specimen.concept";
	public static final String KEY_SPECIMEN_NON_CODED = "pathology.request.specimenNonCoded.concept";
	public static final String KEY_OTHER_TESTS_REQUESTED = "pathology.request.otherTestsRequested.concept";
	public static final String KEY_SURGERY_DATE = "pathology.request.surgeryDate.concept";

	/**
	 * jsonkeyvalues: the clinical history the request form records, which the report starts from, as a JSON object of
	 * concept uuid to the label on the form, in the order of the form
	 */
	public static final String KEY_CLINICAL_INFORMATION_QUESTIONS = "pathology.request.clinicalInformationQuestions";

	/**
	 * jsonkeyvalues: the obs groups of the specimens of the request form, as a JSON object of the group's concept uuid to
	 * the specimen's letter
	 */
	public static final String KEY_SPECIMEN_GROUP_LETTERS = "pathology.request.specimenGroupLetters";

	/**
	 * jsonkeyvalues: the questions of the report form printed on the report, as a JSON object of what is printed
	 * (accessionNumber, surgeryDate, receptionDate, sendingPhysician, sendingFacility, organSystem, organ,
	 * specimenDetail, procedure, grossDescription, additionalStains, microscopicExamination, conclusion, comment) to
	 * the concept uuid
	 */
	public static final String KEY_REPORT_PRINT_CONCEPTS = "pathology.report.printConcepts";

	public static final String GP_ORDERABLES = "rwandaemr.pathology.orderables";

	/**
	 * The concept set of the cytology tests (cytopathology and peripheral blood films), given by uuid, mapping or id.  They
	 * are ordered with the pathology order type, and a request with one of them is a cytology request.
	 */
	public static final String GP_CYTOLOGY_ORDERABLES = "rwandaemr.cytology.orderables";

	/**
	 * The phone number of the lab, printed on the pathology report
	 */
	public static final String GP_LAB_PHONE_NUMBER = "rwandaemr.pathology.labPhoneNumber";

	/**
	 * The logo printed on the pathology report: an image of this module (such as images/butaro-logo.png) or a URL
	 */
	public static final String GP_REPORT_LOGO = "rwandaemr.pathology.reportLogo";

	/**
	 * The SMS telling the patient their pathology result is available, sent when the case is signed out; the hospital's
	 * name is added on a second line.  {patientName} is replaced.  No SMS is sent when it is empty.
	 */
	public static final String GP_RESULT_SMS_TEMPLATE = "rwandaemr.pathology.resultSmsTemplate";

	/**
	 * jsonkeyvalues: the lab test of the fluid cell count and differential, ordered with the cytology request and done by
	 * the routine lab, whose results are shown in their own section of the cytology report
	 */
	public static final String KEY_CYTOLOGY_CELL_COUNT_TEST = "cytology.report.cellCountTest.concept";

	public static final String PRIVILEGE_PATIENT_ORDERS = "Task: rwandaemr.pathologyorders";
	public static final String PRIVILEGE_VIEW_QUEUE = "Task: rwandaemr.pathologyQueue";
	public static final String PRIVILEGE_PROCESS_SPECIMENS = "Task: rwandaemr.pathology.processSpecimens";
	public static final String PRIVILEGE_SIGN_OUT = "Task: rwandaemr.pathology.signOut";

	private static final Log log = LogFactory.getLog(PathologyConfig.class);

	private final AdministrationService administrationService;
	private final ConceptService conceptService;
	private final OrderService orderService;
	private final InitializerService initializerService;

	public PathologyConfig(@Autowired @Qualifier("adminService") AdministrationService administrationService,
						   @Autowired ConceptService conceptService,
						   @Autowired OrderService orderService,
						   @Autowired InitializerService initializerService) {
		this.administrationService = administrationService;
		this.conceptService = conceptService;
		this.orderService = orderService;
		this.initializerService = initializerService;
	}

	private String getValue(String key) {
		return StringUtils.trimToNull(initializerService.getValueFromKey(key));
	}

	/**
	 * @return the value of the key for the given kind of case: a pathology key, or the same key starting with cytology
	 */
	private String getValue(PathologyCaseKind kind, String key) {
		return getValue(getKey(kind, key));
	}

	static String getKey(PathologyCaseKind kind, String key) {
		if (kind == null || kind == PathologyCaseKind.PATHOLOGY || !key.startsWith("pathology.")) {
			return key;
		}
		return kind.getConfigPrefix() + key.substring("pathology".length());
	}

	/**
	 * A concept named by the convention of a prefix, such as Cyto_Adequate, is shown by its short name
	 *
	 * @return the English short name of the concept if its fully specified name has a prefix, or else null
	 */
	public static String getShortNameOfPrefixedConcept(Concept concept) {
		ConceptName fullySpecifiedName = concept == null ? null : concept.getFullySpecifiedName(Locale.ENGLISH);
		ConceptName shortName = concept == null ? null : concept.getShortNameInLocale(Locale.ENGLISH);
		if (fullySpecifiedName == null || shortName == null || StringUtils.isBlank(shortName.getName())) {
			return null;
		}
		return fullySpecifiedName.getName().matches("[A-Za-z]+_.+") ? shortName.getName() : null;
	}

	private Concept getConcept(PathologyCaseKind kind, String key) {
		String ref = getValue(kind, key);
		return ref == null ? null : conceptService.getConceptByReference(ref);
	}

	/**
	 * @return the JSON object of the key as an ordered map, or an empty map if it is not set or not valid
	 */
	private Map<String, String> getMap(PathologyCaseKind kind, String key) {
		key = getKey(kind, key);
		String json = getValue(key);
		if (json == null) {
			return Collections.emptyMap();
		}
		try {
			return Collections.unmodifiableMap(new ObjectMapper().readValue(json, new TypeReference<LinkedHashMap<String, String>>() {}));
		}
		catch (Exception e) {
			log.warn("The value of " + key + " is not a JSON object of text values: " + json, e);
			return Collections.emptyMap();
		}
	}

	public String getRequestFormResource() {
		return getRequestFormResource(PathologyCaseKind.PATHOLOGY);
	}

	public String getRequestFormResource(PathologyCaseKind kind) {
		return getValue(kind, KEY_REQUEST_FORM);
	}

	/**
	 * @return the uuid of the pathology report form, opened from the queue, or null if none is configured
	 */
	public String getReportFormUuid() {
		return getReportFormUuid(PathologyCaseKind.PATHOLOGY);
	}

	public String getReportFormUuid(PathologyCaseKind kind) {
		return getValue(kind, KEY_REPORT_FORM);
	}

	public Concept getSurgeryDate() {
		return getSurgeryDate(PathologyCaseKind.PATHOLOGY);
	}

	public Concept getSurgeryDate(PathologyCaseKind kind) {
		return getConcept(kind, KEY_SURGERY_DATE);
	}

	/**
	 * @return the clinical history questions of the request form, by concept uuid, with their labels, in the order of
	 * the form
	 */
	public Map<String, String> getClinicalInformationQuestions() {
		return getClinicalInformationQuestions(PathologyCaseKind.PATHOLOGY);
	}

	public Map<String, String> getClinicalInformationQuestions(PathologyCaseKind kind) {
		return getMap(kind, KEY_CLINICAL_INFORMATION_QUESTIONS);
	}

	/**
	 * @return the letter of each specimen of the request form, by the concept uuid of its obs group
	 */
	public Map<String, String> getSpecimenGroupLetters() {
		return getSpecimenGroupLetters(PathologyCaseKind.PATHOLOGY);
	}

	public Map<String, String> getSpecimenGroupLetters(PathologyCaseKind kind) {
		return getMap(kind, KEY_SPECIMEN_GROUP_LETTERS);
	}

	/**
	 * @return the questions of the report form printed on the report, by what is printed, as concept uuids
	 */
	public Map<String, String> getReportPrintConcepts() {
		return getReportPrintConcepts(PathologyCaseKind.PATHOLOGY);
	}

	public Map<String, String> getReportPrintConcepts(PathologyCaseKind kind) {
		return getMap(kind, KEY_REPORT_PRINT_CONCEPTS);
	}

	/**
	 * @return the order type of pathology orders, or null if it is not installed
	 */
	public OrderType getPathologyOrderType() {
		String uuid = getValue(KEY_ORDER_TYPE);
		return uuid == null ? null : orderService.getOrderTypeByUuid(uuid);
	}

	/**
	 * @return the concept set of the pathology tests that can be ordered, given by uuid, mapping or id, or null if none is
	 * configured
	 */
	public Concept getOrderablesConceptSet() {
		return getConceptSet(GP_ORDERABLES);
	}

	/**
	 * @return the concept set of the cytology tests, or null if none is configured
	 */
	public Concept getCytologyOrderablesConceptSet() {
		return getConceptSet(GP_CYTOLOGY_ORDERABLES);
	}

	private Concept getConceptSet(String globalProperty) {
		String ref = StringUtils.trimToNull(administrationService.getGlobalProperty(globalProperty));
		if (ref == null) {
			return null;
		}
		Concept concept = conceptService.getConceptByReference(ref);
		if (concept == null && StringUtils.isNumeric(ref)) {
			concept = conceptService.getConcept(Integer.valueOf(ref));
		}
		return concept;
	}

	/**
	 * @return the SMS telling the patient their result is available, or null to send none
	 */
	public String getResultSmsTemplate() {
		return StringUtils.trimToNull(administrationService.getGlobalProperty(GP_RESULT_SMS_TEMPLATE));
	}

	/**
	 * @return the SMS telling the patient their result of the given kind is available, or null to send none.  No SMS is
	 * sent for a cytology result: only a pathology result has one.
	 */
	public String getResultSmsTemplate(PathologyCaseKind kind) {
		return kind == PathologyCaseKind.CYTOLOGY ? null : getResultSmsTemplate();
	}

	/**
	 * @return the lab test of the fluid cell count printed on the cytology report, or null if none is configured
	 */
	public Concept getCytologyCellCountTest() {
		String ref = getValue(KEY_CYTOLOGY_CELL_COUNT_TEST);
		return ref == null ? null : conceptService.getConceptByReference(ref);
	}

	/**
	 * @return the phone number of the lab printed on the report, or null if none is configured
	 */
	public String getLabPhoneNumber() {
		return StringUtils.trimToNull(administrationService.getGlobalProperty(GP_LAB_PHONE_NUMBER));
	}

	/**
	 * @return the logo printed on the report, as an image of this module or a URL, or null to print none
	 */
	public String getReportLogo() {
		return StringUtils.trimToNull(administrationService.getGlobalProperty(GP_REPORT_LOGO));
	}

	/**
	 * @return the facility entered on the request form, which the queue shows as the hospital of origin
	 */
	public Concept getFacility() {
		return getFacility(PathologyCaseKind.PATHOLOGY);
	}

	public Concept getFacility(PathologyCaseKind kind) {
		return getConcept(kind, KEY_FACILITY);
	}

	public Concept getHospitalOfOrigin() {
		return getHospitalOfOrigin(PathologyCaseKind.PATHOLOGY);
	}

	public Concept getHospitalOfOrigin(PathologyCaseKind kind) {
		return getConcept(kind, KEY_HOSPITAL_OF_ORIGIN);
	}

	public Concept getHospitalOfOriginNonCoded() {
		return getHospitalOfOriginNonCoded(PathologyCaseKind.PATHOLOGY);
	}

	public Concept getHospitalOfOriginNonCoded(PathologyCaseKind kind) {
		return getConcept(kind, KEY_HOSPITAL_OF_ORIGIN_NON_CODED);
	}

	public Concept getSpecimen() {
		return getSpecimen(PathologyCaseKind.PATHOLOGY);
	}

	public Concept getSpecimen(PathologyCaseKind kind) {
		return getConcept(kind, KEY_SPECIMEN);
	}

	public Concept getSpecimenNonCoded() {
		return getSpecimenNonCoded(PathologyCaseKind.PATHOLOGY);
	}

	public Concept getSpecimenNonCoded(PathologyCaseKind kind) {
		return getConcept(kind, KEY_SPECIMEN_NON_CODED);
	}

	public Concept getOtherTestsRequested() {
		return getOtherTestsRequested(PathologyCaseKind.PATHOLOGY);
	}

	public Concept getOtherTestsRequested(PathologyCaseKind kind) {
		return getConcept(kind, KEY_OTHER_TESTS_REQUESTED);
	}

	/**
	 * @return the pathology tests that can be ordered, in the order of the concept set
	 */
	public Set<Concept> getOrderables() {
		return getOrderables(PathologyCaseKind.PATHOLOGY);
	}

	/**
	 * @return the tests of the given kind that can be ordered, in the order of their concept set
	 */
	public Set<Concept> getOrderables(PathologyCaseKind kind) {
		Concept conceptSet = kind == PathologyCaseKind.CYTOLOGY ? getCytologyOrderablesConceptSet() : getOrderablesConceptSet();
		if (conceptSet == null) {
			return Collections.emptySet();
		}
		return new LinkedHashSet<Concept>(conceptSet.getSetMembers());
	}

	/**
	 * @return CYTOLOGY if one of the tests is a cytology test, else PATHOLOGY
	 */
	public PathologyCaseKind getKind(Collection<? extends Order> orders) {
		Set<Concept> cytologyTests = getOrderables(PathologyCaseKind.CYTOLOGY);
		if (orders != null && !cytologyTests.isEmpty()) {
			for (Order order : orders) {
				if (cytologyTests.contains(order.getConcept())) {
					return PathologyCaseKind.CYTOLOGY;
				}
			}
		}
		return PathologyCaseKind.PATHOLOGY;
	}
}
