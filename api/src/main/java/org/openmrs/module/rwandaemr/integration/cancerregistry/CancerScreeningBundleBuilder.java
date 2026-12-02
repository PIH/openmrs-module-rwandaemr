package org.openmrs.module.rwandaemr.integration.cancerregistry;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.ContactPoint;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.DateType;
import org.hl7.fhir.r4.model.DecimalType;
import org.hl7.fhir.r4.model.Enumerations;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Period;
import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.hl7.fhir.r4.model.QuestionnaireResponse.QuestionnaireResponseItemAnswerComponent;
import org.hl7.fhir.r4.model.QuestionnaireResponse.QuestionnaireResponseItemComponent;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.Type;
import org.openmrs.Concept;
import org.openmrs.Encounter;
import org.openmrs.Obs;
import org.openmrs.Patient;
import org.openmrs.PatientIdentifier;
import org.openmrs.PatientIdentifierType;
import org.openmrs.PersonAttribute;
import org.openmrs.PersonAttributeType;
import org.openmrs.PersonName;
import org.openmrs.module.rwandaemr.RwandaEmrConfig;
import org.openmrs.module.rwandaemr.integration.IntegrationConfig;
import org.openmrs.module.rwandaemr.integration.cancerregistry.CancerScreeningMapping.Answer;
import org.openmrs.module.rwandaemr.integration.cancerregistry.CancerScreeningMapping.Item;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Builds the Cancer Registry screening visit Bundle (Patient + Encounter + QuestionnaireResponse)
 * from a saved encounter, following a {@link CancerScreeningMapping}.
 */
@Component
public class CancerScreeningBundleBuilder {

    protected final Log log = LogFactory.getLog(getClass());

    public static final String SID_NID = "https://moh.gov.rw/fhir/sid/nid";
    public static final String SID_UPID = "https://moh.gov.rw/fhir/sid/upid";
    public static final String SID_APPLICATION_NUMBER = "https://moh.gov.rw/fhir/sid/application-number";
    public static final String SID_FOSA_ID = "https://moh.gov.rw/fhir/sid/fosaid";
    static final String V2_0203 = "http://terminology.hl7.org/CodeSystem/v2-0203";
    static final String V3_ACT_CODE = "http://terminology.hl7.org/CodeSystem/v3-ActCode";

    private final RwandaEmrConfig rwandaEmrConfig;
    private final IntegrationConfig integrationConfig;

    public CancerScreeningBundleBuilder(@Autowired RwandaEmrConfig rwandaEmrConfig,
                                        @Autowired IntegrationConfig integrationConfig) {
        this.rwandaEmrConfig = rwandaEmrConfig;
        this.integrationConfig = integrationConfig;
    }

    public Bundle build(Encounter encounter, CancerScreeningMapping mapping) {
        Patient patient = encounter.getPatient();
        // Ids are derived from OpenMRS uuids so that re-sending an edited encounter gives the same ids.
        String patientUrl = "urn:uuid:" + patient.getUuid();
        String encounterUrl = "urn:uuid:" + encounter.getUuid();
        String qrId = UUID.nameUUIDFromBytes(("qr-" + encounter.getUuid()).getBytes(StandardCharsets.UTF_8)).toString();

        Map<String, QuestionnaireResponseItemComponent> items = buildItems(encounter, mapping);

        Bundle bundle = new Bundle();
        bundle.setId(encounter.getUuid());
        if (StringUtils.isNotBlank(mapping.getBundleProfile())) {
            bundle.getMeta().addProfile(mapping.getBundleProfile());
        }
        bundle.setType(Bundle.BundleType.TRANSACTION);
        bundle.setTimestamp(new Date());

        addEntry(bundle, patientUrl, buildPatient(patient), "Patient");
        addEntry(bundle, encounterUrl, buildEncounter(encounter, patientUrl, items, mapping), "Encounter");
        addEntry(bundle, "urn:uuid:" + qrId, buildQuestionnaireResponse(encounter, qrId, patientUrl, encounterUrl, items, mapping),
                "QuestionnaireResponse");
        return bundle;
    }

    private void addEntry(Bundle bundle, String fullUrl, Resource resource, String type) {
        Bundle.BundleEntryComponent entry = bundle.addEntry();
        entry.setFullUrl(fullUrl);
        entry.setResource(resource);
        entry.getRequest().setMethod(Bundle.HTTPVerb.POST).setUrl(type);
    }

    // ---------------------------------------------------------------- Patient

    protected org.hl7.fhir.r4.model.Patient buildPatient(Patient patient) {
        org.hl7.fhir.r4.model.Patient fhir = new org.hl7.fhir.r4.model.Patient();
        fhir.setId(patient.getUuid());

        addIdentifier(fhir, patient, rwandaEmrConfig.getNationalId(), Identifier.IdentifierUse.OFFICIAL,
                new CodeableConcept().addCoding(new Coding(V2_0203, "NI", "National unique individual identifier")).setText("NID"),
                SID_NID);
        addIdentifier(fhir, patient, rwandaEmrConfig.getUPID(), Identifier.IdentifierUse.USUAL,
                new CodeableConcept().setText("UPID"), SID_UPID);
        addIdentifier(fhir, patient, rwandaEmrConfig.getNidApplicationNumber(), Identifier.IdentifierUse.SECONDARY,
                new CodeableConcept().setText("Application Number"), SID_APPLICATION_NUMBER);

        PersonName name = patient.getPersonName();
        if (name != null) {
            HumanName humanName = fhir.addName().setUse(HumanName.NameUse.OFFICIAL).setFamily(name.getFamilyName());
            if (StringUtils.isNotBlank(name.getGivenName())) {
                humanName.addGiven(name.getGivenName());
            }
            if (StringUtils.isNotBlank(name.getMiddleName())) {
                humanName.addGiven(name.getMiddleName());
            }
        }

        PersonAttributeType phoneType = rwandaEmrConfig.getTelephoneNumber();
        PersonAttribute phone = phoneType == null ? null : patient.getAttribute(phoneType);
        if (phone != null && StringUtils.isNotBlank(phone.getValue())) {
            fhir.addTelecom().setSystem(ContactPoint.ContactPointSystem.PHONE).setValue(phone.getValue().trim())
                    .setUse(ContactPoint.ContactPointUse.MOBILE);
        }

        if ("F".equalsIgnoreCase(patient.getGender())) {
            fhir.setGender(Enumerations.AdministrativeGender.FEMALE);
        }
        else if ("M".equalsIgnoreCase(patient.getGender())) {
            fhir.setGender(Enumerations.AdministrativeGender.MALE);
        }
        else {
            fhir.setGender(Enumerations.AdministrativeGender.UNKNOWN);
        }
        if (patient.getBirthdate() != null) {
            fhir.setBirthDateElement(new DateType(patient.getBirthdate()));
        }
        return fhir;
    }

    private void addIdentifier(org.hl7.fhir.r4.model.Patient fhir, Patient patient, PatientIdentifierType type,
                               Identifier.IdentifierUse use, CodeableConcept identifierType, String system) {
        if (type == null) {
            return;
        }
        PatientIdentifier identifier = patient.getPatientIdentifier(type);
        if (identifier != null && StringUtils.isNotBlank(identifier.getIdentifier())) {
            fhir.addIdentifier().setUse(use).setType(identifierType).setSystem(system)
                    .setValue(identifier.getIdentifier().trim());
        }
    }

    // ---------------------------------------------------------------- Encounter

    protected org.hl7.fhir.r4.model.Encounter buildEncounter(Encounter encounter, String patientUrl,
                                                             Map<String, QuestionnaireResponseItemComponent> items,
                                                             CancerScreeningMapping mapping) {
        org.hl7.fhir.r4.model.Encounter fhir = new org.hl7.fhir.r4.model.Encounter();
        fhir.setId(encounter.getUuid());
        fhir.setStatus(org.hl7.fhir.r4.model.Encounter.EncounterStatus.FINISHED);
        fhir.setClass_(new Coding(V3_ACT_CODE, "AMB", "ambulatory"));

        for (Coding coding : codings(items.get(mapping.getEncounterTypeItem()))) {
            fhir.addType().addCoding(coding.copy());
        }
        String service = firstString(items.get(mapping.getEncounterServiceItem()));
        if (service != null) {
            fhir.setServiceType(new CodeableConcept().setText(service));
        }
        fhir.setSubject(new Reference(patientUrl));
        fhir.setPeriod(new Period().setStartElement(new DateTimeType(encounter.getEncounterDatetime())));

        String reasonText = firstString(items.get(mapping.getEncounterReasonTextItem()));
        boolean reasonTextUsed = false;
        for (Coding coding : codings(items.get(mapping.getEncounterReasonItem()))) {
            CodeableConcept reason = fhir.addReasonCode().addCoding(coding.copy());
            if (reasonText != null && coding.getCode() != null && coding.getCode().startsWith("OTHER")) {
                reason.setText(reasonText);
                reasonTextUsed = true;
            }
        }
        if (reasonText != null && !reasonTextUsed) {
            fhir.addReasonCode().setText(reasonText);
        }

        String fosaId = encounter.getLocation() == null ? null : integrationConfig.getFosaId(encounter.getLocation());
        if (StringUtils.isNotBlank(fosaId)) {
            fhir.setServiceProvider(new Reference().setIdentifier(new Identifier().setSystem(SID_FOSA_ID).setValue(fosaId))
                    .setDisplay(encounter.getLocation().getName()));
        }
        return fhir;
    }

    private List<Coding> codings(QuestionnaireResponseItemComponent item) {
        List<Coding> ret = new ArrayList<>();
        if (item != null) {
            for (QuestionnaireResponseItemAnswerComponent answer : item.getAnswer()) {
                if (answer.hasValueCoding()) {
                    ret.add(answer.getValueCoding());
                }
            }
        }
        return ret;
    }

    private String firstString(QuestionnaireResponseItemComponent item) {
        if (item != null) {
            for (QuestionnaireResponseItemAnswerComponent answer : item.getAnswer()) {
                if (answer.hasValueStringType()) {
                    return answer.getValueStringType().getValue();
                }
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- QuestionnaireResponse

    protected QuestionnaireResponse buildQuestionnaireResponse(Encounter encounter, String qrId, String patientUrl,
                                                               String encounterUrl,
                                                               Map<String, QuestionnaireResponseItemComponent> items,
                                                               CancerScreeningMapping mapping) {
        QuestionnaireResponse qr = new QuestionnaireResponse();
        qr.setId(qrId);
        qr.setQuestionnaire(mapping.getQuestionnaire());
        qr.setStatus(QuestionnaireResponse.QuestionnaireResponseStatus.COMPLETED);
        qr.setSubject(new Reference(patientUrl));
        qr.setEncounter(new Reference(encounterUrl));
        Date authored = encounter.getDateChanged() != null ? encounter.getDateChanged() : encounter.getDateCreated();
        qr.setAuthoredElement(new DateTimeType(authored != null ? authored : encounter.getEncounterDatetime()));
        for (QuestionnaireResponseItemComponent item : items.values()) {
            qr.addItem(item);
        }
        return qr;
    }

    /**
     * @return the answered items in mapping order, keyed by linkId. Questions without an answer are left out.
     */
    protected Map<String, QuestionnaireResponseItemComponent> buildItems(Encounter encounter, CancerScreeningMapping mapping) {
        Map<String, QuestionnaireResponseItemComponent> ret = new LinkedHashMap<>();
        List<Obs> allObs = new ArrayList<>(encounter.getObs());
        allObs.sort((a, b) -> compareObs(a, b));
        for (Item item : mapping.getItems()) {
            QuestionnaireResponseItemComponent component = new QuestionnaireResponseItemComponent();
            component.setLinkId(item.getLinkId());
            component.setText(item.getText());
            for (Obs obs : allObs) {
                if (matches(obs, item)) {
                    Type value = toValue(obs, item, mapping);
                    if (value != null && !containsValue(component, value)) {
                        component.addAnswer().setValue(value);
                    }
                }
            }
            if (component.hasAnswer()) {
                ret.put(item.getLinkId(), component);
            }
        }
        return ret;
    }

    private int compareObs(Obs a, Obs b) {
        Integer left = a.getObsId() == null ? Integer.MAX_VALUE : a.getObsId();
        Integer right = b.getObsId() == null ? Integer.MAX_VALUE : b.getObsId();
        return left.compareTo(right);
    }

    protected boolean matches(Obs obs, Item item) {
        if (obs.getVoided() || obs.getConcept() == null || !obs.getConcept().getUuid().equals(item.getConcept())) {
            return false;
        }
        if (item.getFieldIds() == null || item.getFieldIds().isEmpty()) {
            return true;
        }
        // HTML Form Entry saves "<form name>.<version>/<obs id>-<n>" as the form field path of obs
        // that have an id. Obs without a path (older data) are kept.
        String path = obs.getFormFieldPath();
        if (StringUtils.isBlank(path)) {
            return true;
        }
        for (String fieldId : item.getFieldIds()) {
            if (path.contains("/" + fieldId + "-")) {
                return true;
            }
        }
        return false;
    }

    protected Type toValue(Obs obs, Item item, CancerScreeningMapping mapping) {
        String type = StringUtils.defaultIfBlank(item.getType(), CancerScreeningMapping.TYPE_STRING);
        if (CancerScreeningMapping.TYPE_CODING.equals(type) || CancerScreeningMapping.TYPE_DISPLAY.equals(type)) {
            Concept answerConcept = obs.getValueCoded();
            if (answerConcept == null) {
                return null;
            }
            Answer answer = mapping.getAnswer(item, answerConcept.getUuid());
            if (CancerScreeningMapping.TYPE_DISPLAY.equals(type)) {
                String display = answer != null && answer.getDisplay() != null ? answer.getDisplay() : conceptName(answerConcept);
                return display == null ? null : new StringType(display);
            }
            if (answer == null || StringUtils.isBlank(answer.getCode())) {
                log.warn("No cancer registry code for answer " + answerConcept.getUuid() + " of item " + item.getLinkId()
                        + "; the answer is not sent. Add it to the cancer registry mapping.");
                return null;
            }
            return new Coding(mapping.getSystem(item), answer.getCode(), answer.getDisplay());
        }
        if (CancerScreeningMapping.TYPE_DATE.equals(type)) {
            return obs.getValueDatetime() == null ? null : new DateType(obs.getValueDatetime());
        }
        if (CancerScreeningMapping.TYPE_NUMBER.equals(type)) {
            return obs.getValueNumeric() == null ? null : new DecimalType(obs.getValueNumeric());
        }
        String text = obs.getValueText();
        if (StringUtils.isBlank(text)) {
            text = obs.getValueCoded() != null ? conceptName(obs.getValueCoded()) : null;
        }
        return StringUtils.isBlank(text) ? null : new StringType(text.trim());
    }

    private boolean containsValue(QuestionnaireResponseItemComponent component, Type value) {
        for (QuestionnaireResponseItemAnswerComponent answer : component.getAnswer()) {
            if (answer.getValue() != null && answer.getValue().equalsDeep(value)) {
                return true;
            }
        }
        return false;
    }

    private String conceptName(Concept concept) {
        try {
            return concept.getName() == null ? null : concept.getName().getName();
        }
        catch (Exception e) {
            return null;
        }
    }
}
