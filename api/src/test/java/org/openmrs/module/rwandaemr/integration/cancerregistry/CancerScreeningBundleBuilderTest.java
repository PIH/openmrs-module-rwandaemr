package org.openmrs.module.rwandaemr.integration.cancerregistry;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.codehaus.jackson.map.ObjectMapper;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.hl7.fhir.r4.model.QuestionnaireResponse.QuestionnaireResponseItemComponent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Concept;
import org.openmrs.Encounter;
import org.openmrs.Form;
import org.openmrs.Location;
import org.openmrs.Obs;
import org.openmrs.Patient;
import org.openmrs.PatientIdentifier;
import org.openmrs.PersonAttribute;
import org.openmrs.PersonName;
import org.openmrs.module.rwandaemr.MockRwandaEmrConfig;
import org.openmrs.module.rwandaemr.RwandaEmrConfig;
import org.openmrs.module.rwandaemr.integration.IntegrationConfig;

import ca.uhn.fhir.context.FhirContext;

/**
 * All patient data in this test is made up.
 */
public class CancerScreeningBundleBuilderTest {

    private static final String YES = "3cd6f600-26fe-102b-80cb-0017a47871b2";
    private static final String NO = "3cd6f86c-26fe-102b-80cb-0017a47871b2";
    private static final String EXAM_FORM = "1442ae63-f8e6-459f-8d45-2f976de1a738";
    private static final String FORM_PATH = "Cervical Screening Examination.1.0/";

    private RwandaEmrConfig rwandaEmrConfig;
    private CancerScreeningBundleBuilder builder;
    private CancerScreeningMapping mapping;
    private int obsId = 1;

    @BeforeEach
    public void setUp() {
        rwandaEmrConfig = new MockRwandaEmrConfig();
        IntegrationConfig integrationConfig = mock(IntegrationConfig.class);
        when(integrationConfig.getFosaId(any(Location.class))).thenReturn("0417");
        builder = new CancerScreeningBundleBuilder(rwandaEmrConfig, integrationConfig);
        CancerRegistryConfig config = new CancerRegistryConfig() {
            @Override
            protected File getMappingFile() {
                return null; // use the mapping shipped in the module
            }
        };
        mapping = config.getMapping();
    }

    @Test
    public void shouldLoadShippedMapping() {
        assertThat(mapping.isMappedForm(EXAM_FORM), equalTo(true));
        assertThat(mapping.isMappedForm("8ee40f32-4af0-5b72-a792-9d704ea2167f"), equalTo(true));
        assertThat(mapping.isMappedForm("cfca9ba7-a815-55df-b904-c7673ef15237"), equalTo(false));
        List<String> linkIds = new ArrayList<>();
        for (CancerScreeningMapping.Item item : mapping.getItems()) {
            linkIds.add(item.getLinkId());
        }
        assertThat(linkIds, hasItem("hiv_status"));
        assertThat(linkIds, hasItem("current_screening_method"));
    }

    @Test
    public void shouldBuildScreeningVisitBundle() throws Exception {
        Encounter encounter = newEncounter();
        addCoded(encounter, "5c1c525c-07f0-4a76-bcff-f64cf1f7108d", "6c31b035-4a63-48e0-bfed-e8dd32c00475", null);
        addCoded(encounter, "cc227602-a240-43fb-926d-b6ad3f42edab", "476123d7-54f1-4278-92f1-2de4f19ae951", null);
        addCoded(encounter, "cc227602-a240-43fb-926d-b6ad3f42edab", "3cee7fb4-26fe-102b-80cb-0017a47871b2", null);
        addText(encounter, "be706af6-f25d-4bfa-aec7-0f6b3ede600e", "Abnormal discharge noted at health post");
        addCoded(encounter, "3cdc85ac-26fe-102b-80cb-0017a47871b2", "398996ac-93bd-4a95-884f-3b58132d2367", null);
        addCoded(encounter, "aec6ad18-f4dd-4cfa-b68d-3d7bb6ea908e", "3cd3a7a2-26fe-102b-80cb-0017a47871b2", null);
        addCoded(encounter, "3ceb4880-26fe-102b-80cb-0017a47871b2", NO, null);
        addText(encounter, "16cd65e3-45af-4291-88fd-fe4d91847e4f", "HPV-SPEC-TEST-1");
        Obs next = newObs("3ce94df0-26fe-102b-80cb-0017a47871b2", null);
        next.setValueDatetime(new SimpleDateFormat("yyyy-MM-dd").parse("2026-12-17"));
        encounter.addObs(next);

        Bundle bundle = builder.build(encounter, mapping);
        String json = FhirContext.forR4Cached().newJsonParser().encodeResourceToString(bundle);

        assertThat(bundle.getType(), equalTo(Bundle.BundleType.TRANSACTION));
        assertThat(bundle.getEntry(), hasSize(3));

        org.hl7.fhir.r4.model.Patient patient = (org.hl7.fhir.r4.model.Patient) bundle.getEntry().get(0).getResource();
        assertThat(patient.getIdentifierFirstRep().getSystem(), equalTo(CancerScreeningBundleBuilder.SID_NID));
        assertThat(patient.getIdentifierFirstRep().getValue(), equalTo("1199880000000001"));
        assertThat(patient.getNameFirstRep().getFamily(), equalTo("Testfamily"));
        assertThat(patient.getTelecomFirstRep().getValue(), equalTo("+250780000000"));
        assertThat(bundle.getEntry().get(0).getRequest().getUrl(), equalTo("Patient"));

        org.hl7.fhir.r4.model.Encounter fhirEncounter = (org.hl7.fhir.r4.model.Encounter) bundle.getEntry().get(1).getResource();
        assertThat(fhirEncounter.getTypeFirstRep().getCodingFirstRep().getCode(), equalTo("VOLUNTARY_CHECKUP_SCREENING"));
        assertThat(fhirEncounter.getServiceType().getText(), equalTo("HIV clinic"));
        assertThat(fhirEncounter.getReasonCode(), hasSize(2));
        assertThat(fhirEncounter.getReasonCode().get(1).getCodingFirstRep().getCode(), equalTo("OTHER_REASONS"));
        assertThat(fhirEncounter.getReasonCode().get(1).getText(), equalTo("Abnormal discharge noted at health post"));
        assertThat(fhirEncounter.getServiceProvider().getIdentifier().getValue(), equalTo("0417"));
        assertThat(fhirEncounter.getSubject().getReference(), equalTo(bundle.getEntry().get(0).getFullUrl()));

        QuestionnaireResponse qr = (QuestionnaireResponse) bundle.getEntry().get(2).getResource();
        assertThat(qr.getQuestionnaire(), equalTo("https://moh.gov.rw/fhir/Questionnaire/cervical-cancer-screening"));
        assertThat(linkIds(qr), contains("mode", "referralReasons", "referralReasonsOther", "service", "hiv_status",
                "pregnant", "specimenCode", "nextAppointmentDate"));
        assertThat(item(qr, "hiv_status").getAnswerFirstRep().getValueCoding().getSystem(),
                equalTo("https://moh.gov.rw/fhir/CodeSystem/hiv-status"));
        assertThat(item(qr, "pregnant").getAnswerFirstRep().getValueCoding().getCode(), equalTo("NO"));
        assertThat(item(qr, "nextAppointmentDate").getAnswerFirstRep().getValueDateType().getValueAsString(),
                equalTo("2026-12-17"));
        assertThat(item(qr, "referralReasons").getAnswer(), hasSize(2));

        // The payload must be valid JSON the registry can read
        assertThat(new ObjectMapper().readTree(json).get("resourceType").getTextValue(), equalTo("Bundle"));
    }

    @Test
    public void shouldOnlyUseTodaysTreatmentWhenConceptIsUsedTwiceOnTheForm() {
        Encounter encounter = newEncounter();
        String treatmentPerformed = "ae47a54a-9111-475c-9cc2-76951d78b0c8";
        addCoded(encounter, treatmentPerformed, YES, "pastTreatmentPerformed");
        addCoded(encounter, treatmentPerformed, NO, "ManagementTreatmentPerformed");
        String treatmentType = "f7719cd4-e591-4a39-8bfe-9dd93d3cab89";
        addCoded(encounter, treatmentType, "e48bc8db-8f6e-4556-9083-0a000a136e95", "pastTreatmentType0");
        addCoded(encounter, treatmentType, "ef4d5bd3-2c4e-4ac2-9b91-9d4ba12b44f8", "treatmentType");

        QuestionnaireResponse qr = questionnaireResponse(builder.build(encounter, mapping));

        assertThat(item(qr, "viaTreatmentPerformed").getAnswer(), hasSize(1));
        assertThat(item(qr, "viaTreatmentPerformed").getAnswerFirstRep().getValueCoding().getCode(), equalTo("NO"));
        assertThat(item(qr, "viaTreatmentType").getAnswer(), hasSize(1));
        assertThat(item(qr, "viaTreatmentType").getAnswerFirstRep().getValueCoding().getCode(), equalTo("THERMAL_ABLATION"));
    }

    @Test
    public void shouldLeaveOutAnswersThatAreNotInTheMapping() {
        Encounter encounter = newEncounter();
        addCoded(encounter, "aec6ad18-f4dd-4cfa-b68d-3d7bb6ea908e", "00000000-0000-0000-0000-000000000000", null);

        QuestionnaireResponse qr = questionnaireResponse(builder.build(encounter, mapping));

        assertThat(item(qr, "hiv_status"), nullValue());
        assertThat(linkIds(qr), not(hasItem("hiv_status")));
    }

    @Test
    public void shouldFindLoginToken() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        assertThat(CancerRegistryClient.findToken(mapper.readTree("{\"accessToken\":\"abc\"}")), equalTo("abc"));
        assertThat(CancerRegistryClient.findToken(mapper.readTree("{\"data\":{\"token\":\"xyz\"}}")), equalTo("xyz"));
        assertThat(CancerRegistryClient.findToken(mapper.readTree("{\"message\":\"ok\"}")), nullValue());
    }

    // ---------------------------------------------------------------- helpers

    private Encounter newEncounter() {
        Patient patient = new Patient();
        patient.setGender("F");
        patient.setBirthdate(new Date(0));
        patient.addName(new PersonName("Testgiven", null, "Testfamily"));
        Location location = new Location();
        location.setName("Test Health Center");
        patient.addIdentifier(new PatientIdentifier("1199880000000001", rwandaEmrConfig.getNationalId(), location));
        patient.addIdentifier(new PatientIdentifier("UPID-TEST-1", rwandaEmrConfig.getUPID(), location));
        patient.addAttribute(new PersonAttribute(rwandaEmrConfig.getTelephoneNumber(), "+250780000000"));

        Form form = new Form();
        form.setUuid(EXAM_FORM);
        Encounter encounter = new Encounter();
        encounter.setPatient(patient);
        encounter.setForm(form);
        encounter.setLocation(location);
        encounter.setEncounterDatetime(new Date());
        return encounter;
    }

    private Obs newObs(String conceptUuid, String fieldId) {
        Concept concept = new Concept();
        concept.setUuid(conceptUuid);
        Obs obs = new Obs();
        obs.setObsId(obsId++);
        obs.setConcept(concept);
        if (fieldId != null) {
            obs.setFormField("HtmlFormEntry", FORM_PATH + fieldId + "-0");
        }
        return obs;
    }

    private void addCoded(Encounter encounter, String conceptUuid, String answerUuid, String fieldId) {
        Obs obs = newObs(conceptUuid, fieldId);
        Concept answer = new Concept();
        answer.setUuid(answerUuid);
        obs.setValueCoded(answer);
        encounter.addObs(obs);
    }

    private void addText(Encounter encounter, String conceptUuid, String text) {
        Obs obs = newObs(conceptUuid, null);
        obs.setValueText(text);
        encounter.addObs(obs);
    }

    private QuestionnaireResponse questionnaireResponse(Bundle bundle) {
        return (QuestionnaireResponse) bundle.getEntry().get(2).getResource();
    }

    private List<String> linkIds(QuestionnaireResponse qr) {
        List<String> ret = new ArrayList<>();
        for (QuestionnaireResponseItemComponent item : qr.getItem()) {
            ret.add(item.getLinkId());
        }
        return ret;
    }

    private QuestionnaireResponseItemComponent item(QuestionnaireResponse qr, String linkId) {
        for (QuestionnaireResponseItemComponent item : qr.getItem()) {
            if (item.getLinkId().equals(linkId)) {
                return item;
            }
        }
        return null;
    }
}
