package org.openmrs.module.rwandaemr.radiology;

import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Test;
import org.openmrs.Concept;
import org.openmrs.Encounter;
import org.openmrs.EncounterProvider;
import org.openmrs.Obs;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

public class ORUToObsTranslatorTest extends BaseHL7TranslatorTest {

    @Test
    public void shouldTranslateFromORUToObs() throws Exception {
        String completedMessage = IOUtils.resourceToString("/orur01-example-1-completed.txt", StandardCharsets.UTF_8);
        oruToObsTranslator.fromORU_R01(completedMessage);
        List<Encounter> encounters = rwandaEmrService.getEncounters();
        assertThat(encounters.size(), equalTo(1));
        testStudyEncounter(encounters.get(0), false);
        rwandaEmrService.getEncounters().clear();

        String finalMessage = IOUtils.resourceToString("/orur01-example-1-final.txt", StandardCharsets.UTF_8);
        oruToObsTranslator.fromORU_R01(finalMessage);
        encounters = rwandaEmrService.getEncounters();
        assertThat(encounters.size(), equalTo(2));
        testStudyEncounter(encounters.get(0), true);

        Encounter resultsEncounter = encounters.get(1);
        assertThat(resultsEncounter.getPatient(), equalTo(patient));
        assertThat(resultsEncounter.getEncounterType(), equalTo(radiologyConfig.getRadiologyReportEncounterType()));
        assertThat(resultsEncounter.getEncounterDatetime(), equalTo(ymdhms.parse("20250520220127")));
        assertThat(resultsEncounter.getLocation(), equalTo(rwandaEmrConfig.getUnknownLocation()));
        EncounterProvider resultsProvider = resultsEncounter.getEncounterProviders().iterator().next();
        assertThat(resultsProvider.getProvider(), equalTo(rwandaEmrConfig.getUnknownProvider()));
        assertThat(resultsProvider.getEncounterRole(), equalTo(radiologyConfig.getPrincipalResultsInterpreterEncounterRole()));
        assertThat(resultsEncounter.getObsAtTopLevel(false).size(), equalTo(1));
        Obs resultObs = resultsEncounter.getObsAtTopLevel(false).iterator().next();
        assertThat(resultObs.getConcept(), equalTo(radiologyConfig.getRadiologyReportConstruct()));
        assertThat(resultObs.getOrder(), equalTo(testOrder));
        assertThat(resultObs.getGroupMembers().size(), equalTo(4));
        assertThat(getObs(resultObs, radiologyAccessionNumber).getValueText(), equalTo(testOrder.getOrderNumber()));
        assertThat(getObs(resultObs, radiologyAccessionNumber).getOrder(), equalTo(testOrder));
        assertThat(getObs(resultObs, radiologyProcedurePerformed).getValueCoded(), equalTo(xrayConcept));
        assertThat(getObs(resultObs, radiologyProcedurePerformed).getOrder(), equalTo(testOrder));
        assertThat(getObs(resultObs, radiologyReportComments).getValueText(), containsString("TEST TEST REPORT FOR HIS TESTING"));
        assertThat(getObs(resultObs, radiologyReportComments).getOrder(), equalTo(testOrder));
        assertThat(getObs(resultObs, radiologyReportType).getValueCoded(), equalTo(finalConcept));
        assertThat(getObs(resultObs, radiologyReportType).getOrder(), equalTo(testOrder));
    }

    @Test
    public void shouldRecordCombinedStudyResultsOnEveryTestInTheStudy() throws Exception {
        Concept handXrayConcept = createConcept("X-RAY, HAND", loinc, "37001-0");
        crConceptSet.addSetMember(handXrayConcept);
        org.openmrs.TestOrder handXray = new org.openmrs.TestOrder();
        handXray.setPatient(patient);
        encounter.addOrder(handXray);
        handXray.setDateActivated(encounter.getEncounterDatetime());
        handXray.setConcept(handXrayConcept);
        org.apache.commons.lang3.reflect.FieldUtils.writeField(handXray, "orderNumber", "ORD-764592", true);
        testOrder.setOrderId(1);
        handXray.setOrderId(2);
        testOrder.setAccessionNumber("ORD-764591");
        handXray.setAccessionNumber("ORD-764591");

        // The RIS returns the combined code for a combined study
        String finalMessage = IOUtils.resourceToString("/orur01-example-1-final.txt", StandardCharsets.UTF_8)
                .replace("OBX|1|TX|36657-5^", "OBX|1|TX|36657-5-Combine^");
        oruToObsTranslator.fromORU_R01(finalMessage);

        List<Encounter> encounters = rwandaEmrService.getEncounters();
        assertThat(encounters.size(), equalTo(4));
        int reportsForFoot = 0;
        int reportsForHand = 0;
        for (Encounter e : encounters) {
            Obs group = e.getObsAtTopLevel(false).iterator().next();
            Concept procedure = getObs(group, radiologyProcedurePerformed).getValueCoded();
            if (group.getConcept().equals(radiologyConfig.getRadiologyReportConstruct())) {
                assertThat(getObs(group, radiologyReportComments).getValueText(), containsString("TEST TEST REPORT FOR HIS TESTING"));
                if (group.getOrder().equals(testOrder)) {
                    assertThat(procedure, equalTo(xrayConcept));
                    reportsForFoot++;
                }
                else if (group.getOrder().equals(handXray)) {
                    assertThat(procedure, equalTo(handXrayConcept));
                    reportsForHand++;
                }
            }
        }
        assertThat(reportsForFoot, equalTo(1));
        assertThat(reportsForHand, equalTo(1));
    }

    @Test
    public void shouldNotLetPacsChangeAReportThatIsEnteredInOpenmrs() throws Exception {
        // X-rays are configured here as a modality whose reports are entered in OpenMRS
        org.mockito.Mockito.when(administrationService.getGlobalProperty(RadiologyConfig.GP_MANUAL_REPORT_MODALITIES, "US")).thenReturn("CR");

        String finalMessage = IOUtils.resourceToString("/orur01-example-1-final.txt", StandardCharsets.UTF_8);
        oruToObsTranslator.fromORU_R01(finalMessage);

        // The images are recorded, but the report sent by PACS is ignored
        List<Encounter> encounters = rwandaEmrService.getEncounters();
        assertThat(encounters.size(), equalTo(1));
        assertThat(encounters.get(0).getEncounterType(), equalTo(radiologyConfig.getRadiologyStudyEncounterType()));
    }

    @Test
    public void shouldRecordAManualReportAsAFinalReportOnlyOnTheTestItIsFor() throws Exception {
        Concept handXrayConcept = createConcept("X-RAY, HAND", loinc, "37001-0");
        crConceptSet.addSetMember(handXrayConcept);
        org.openmrs.TestOrder handXray = new org.openmrs.TestOrder();
        handXray.setPatient(patient);
        encounter.addOrder(handXray);
        handXray.setDateActivated(encounter.getEncounterDatetime());
        handXray.setConcept(handXrayConcept);
        org.apache.commons.lang3.reflect.FieldUtils.writeField(handXray, "orderNumber", "ORD-764592", true);
        testOrder.setOrderId(1);
        handXray.setOrderId(2);
        testOrder.setAccessionNumber("ORD-764591");
        handXray.setAccessionNumber("ORD-764591");
        org.openmrs.Provider radiologist = new org.openmrs.Provider();
        radiologist.setIdentifier("RAD-1");
        java.util.Date reportDate = ymdhms.parse("20261008103000");

        oruToObsTranslator.saveManualReport(handXray, reportDate, radiologist, "Normal liver and kidneys.");

        // Each test of the study has its own report, so only the hand x-ray is reported
        List<Encounter> encounters = rwandaEmrService.getEncounters();
        assertThat(encounters.size(), equalTo(1));
        Encounter e = encounters.get(0);
        assertThat(e.getEncounterType(), equalTo(radiologyConfig.getRadiologyReportEncounterType()));
        assertThat(e.getEncounterDatetime(), equalTo(reportDate));
        EncounterProvider ep = e.getEncounterProviders().iterator().next();
        assertThat(ep.getProvider(), equalTo(radiologist));
        assertThat(ep.getEncounterRole(), equalTo(radiologyConfig.getPrincipalResultsInterpreterEncounterRole()));
        Obs report = e.getObsAtTopLevel(false).iterator().next();
        assertThat(report.getOrder(), equalTo(handXray));
        assertThat(getObs(report, radiologyReportComments).getValueText(), equalTo("Normal liver and kidneys."));
        assertThat(getObs(report, radiologyReportType).getValueCoded(), equalTo(finalConcept));
        assertThat(getObs(report, radiologyProcedurePerformed).getValueCoded(), equalTo(handXrayConcept));
    }

    @Test
    public void shouldRecordAChangedManualReportAsACorrection() throws Exception {
        org.openmrs.Provider radiologist = new org.openmrs.Provider();
        java.util.Date reportDate = ymdhms.parse("20261008103000");
        oruToObsTranslator.saveManualReport(testOrder, reportDate, radiologist, "First reading.");
        Obs firstReport = rwandaEmrService.getEncounters().get(0).getObsAtTopLevel(false).iterator().next();
        rwandaEmrService.addObsForOrder(testOrder, firstReport);

        oruToObsTranslator.saveManualReport(testOrder, reportDate, radiologist, "Corrected reading.");

        Obs report = rwandaEmrService.getEncounters().get(0).getObsAtTopLevel(false).iterator().next();
        assertThat(getObs(report, radiologyReportComments).getValueText(), equalTo("Corrected reading."));
        assertThat(getObs(report, radiologyReportType).getValueCoded(), equalTo(correctionConcept));
    }

    @Test
    public void shouldKeepTheImageLinkWhenALaterMessageHasNone() throws Exception {
        String finalMessage = IOUtils.resourceToString("/orur01-example-1-final.txt", StandardCharsets.UTF_8);
        oruToObsTranslator.fromORU_R01(finalMessage);
        Obs studyGroup = rwandaEmrService.getEncounters().get(0).getObsAtTopLevel(false).iterator().next();
        rwandaEmrService.addObsForOrder(testOrder, studyGroup);

        // A later message for the same order without the viewer link
        String completedMessage = IOUtils.resourceToString("/orur01-example-1-completed.txt", StandardCharsets.UTF_8);
        oruToObsTranslator.fromORU_R01(completedMessage);

        Obs images = getObs(studyGroup, radiologyImagesAvailable);
        assertThat(images.getValueCoded(), equalTo(conceptService.getTrueConcept()));
        assertThat(images.getComment(), equalTo("https://192.168.3.100/PACSAPI/Launch_Viewer?Username=hisuser&Password=hisuser&AccessionNumber=ORD-764591"));
    }

    @Test
    public void shouldRecordEveryPageOfAReportAndTakeTheImageLinkFromTheReferencePointer() throws Exception {
        // A report of more than one page is sent as one TX segment per page, before the image link
        String finalMessage = IOUtils.resourceToString("/orur01-example-1-final.txt", StandardCharsets.UTF_8)
                .replace("\rOBX|2|RP|", "\rOBX|2|TX|36657-5^X-RAY, FOOT||SECOND PAGE IMPRESSION\rOBX|3|RP|");
        oruToObsTranslator.fromORU_R01(finalMessage);

        List<Encounter> encounters = rwandaEmrService.getEncounters();
        assertThat(encounters.size(), equalTo(2));
        Obs studyGroup = encounters.get(0).getObsAtTopLevel(false).iterator().next();
        Obs images = getObs(studyGroup, radiologyImagesAvailable);
        assertThat(images.getValueCoded(), equalTo(conceptService.getTrueConcept()));
        assertThat(images.getComment(), equalTo("https://192.168.3.100/PACSAPI/Launch_Viewer?Username=hisuser&Password=hisuser&AccessionNumber=ORD-764591"));
        Obs reportGroup = encounters.get(1).getObsAtTopLevel(false).iterator().next();
        String reportText = getObs(reportGroup, radiologyReportComments).getValueText();
        assertThat(reportText, containsString("TEST TEST REPORT FOR HIS TESTING"));
        assertThat(reportText, containsString("SECOND PAGE IMPRESSION"));
    }

    @Test
    public void shouldReplaceASavedObsWhoseValueChangesInsteadOfEditingIt() throws Exception {
        Concept yes = createConcept(emrapi, "Yes");
        Concept no = createConcept(emrapi, "No");
        org.mockito.Mockito.when(conceptService.getTrueConcept()).thenReturn(yes);
        org.mockito.Mockito.when(conceptService.getFalseConcept()).thenReturn(no);
        String completedMessage = IOUtils.resourceToString("/orur01-example-1-completed.txt", StandardCharsets.UTF_8);
        oruToObsTranslator.fromORU_R01(completedMessage);
        Obs studyGroup = rwandaEmrService.getEncounters().get(0).getObsAtTopLevel(false).iterator().next();
        int obsId = 1;
        studyGroup.setObsId(obsId++);
        for (Obs member : studyGroup.getGroupMembers()) {
            member.setObsId(obsId++);
        }
        rwandaEmrService.addObsForOrder(testOrder, studyGroup);
        Obs imagesBefore = getObs(studyGroup, radiologyImagesAvailable);
        Obs accessionBefore = getObs(studyGroup, radiologyAccessionNumber);

        // The images arrive later, with the viewer link
        String finalMessage = IOUtils.resourceToString("/orur01-example-1-final.txt", StandardCharsets.UTF_8);
        oruToObsTranslator.fromORU_R01(finalMessage);

        assertThat(imagesBefore.getVoided(), equalTo(true));
        assertThat(imagesBefore.getValueCoded(), equalTo(conceptService.getFalseConcept()));
        assertThat(imagesBefore.getComment(), nullValue());
        Obs imagesAfter = getObs(studyGroup, radiologyImagesAvailable);
        assertThat(imagesAfter.getValueCoded(), equalTo(conceptService.getTrueConcept()));
        assertThat(imagesAfter.getPreviousVersion(), equalTo(imagesBefore));
        // An unchanged value keeps its obs
        assertThat(getObs(studyGroup, radiologyAccessionNumber), equalTo(accessionBefore));
        assertThat(accessionBefore.getVoided(), equalTo(false));
    }

    private static final String FINAL_STATUS_AND_DATE = "|F|20250520215924||20250520220127|";

    /**
     * Records the final report of the sample message, as saved, so that later messages update it
     */
    private Obs recordFinalReport() throws Exception {
        oruToObsTranslator.fromORU_R01(IOUtils.resourceToString("/orur01-example-1-final.txt", StandardCharsets.UTF_8));
        Obs reportGroup = rwandaEmrService.getEncounters().get(1).getObsAtTopLevel(false).iterator().next();
        int obsId = 100;
        reportGroup.setObsId(obsId++);
        for (Obs member : reportGroup.getGroupMembers()) {
            member.setObsId(obsId++);
        }
        rwandaEmrService.addObsForOrder(testOrder, reportGroup);
        rwandaEmrService.getEncounters().clear();
        return reportGroup;
    }

    private String finalMessage(String statusAndDate, String reportText) throws Exception {
        String message = IOUtils.resourceToString("/orur01-example-1-final.txt", StandardCharsets.UTF_8);
        assertThat(message, containsString(FINAL_STATUS_AND_DATE));
        message = message.replace(FINAL_STATUS_AND_DATE, statusAndDate);
        return reportText == null ? message : message.replaceFirst("(OBX\\|1\\|TX\\|[^|]*\\|\\|)[^|]*", "$1" + reportText);
    }

    @Test
    public void shouldIgnoreAReportMessageOlderThanTheRecordedReport() throws Exception {
        Obs reportGroup = recordFinalReport();
        String recordedText = getObs(reportGroup, radiologyReportComments).getValueText();

        oruToObsTranslator.fromORU_R01(finalMessage("|F|20250520215924||20250520210000|", "AN OLDER READING"));

        assertThat(getObs(reportGroup, radiologyReportComments).getValueText(), equalTo(recordedText));
        assertThat(getObs(reportGroup, radiologyReportType).getValueCoded(), equalTo(finalConcept));
    }

    @Test
    public void shouldNotReplaceAFinalReportWithAPreliminaryOne() throws Exception {
        Obs reportGroup = recordFinalReport();
        String recordedText = getObs(reportGroup, radiologyReportComments).getValueText();

        oruToObsTranslator.fromORU_R01(finalMessage("|R|20250520215924||20250520220127|", "A PRELIMINARY READING"));

        assertThat(getObs(reportGroup, radiologyReportComments).getValueText(), equalTo(recordedText));
        assertThat(getObs(reportGroup, radiologyReportType).getValueCoded(), equalTo(finalConcept));
    }

    @Test
    public void shouldKeepACorrectionWhenTheCorrectedReportIsSentAgain() throws Exception {
        Obs reportGroup = recordFinalReport();
        String correction = finalMessage("|F|20250520215924||20250521080000|", "CORRECTED READING");
        oruToObsTranslator.fromORU_R01(correction);
        assertThat(getObs(reportGroup, radiologyReportType).getValueCoded(), equalTo(correctionConcept));

        oruToObsTranslator.fromORU_R01(correction);

        assertThat(getObs(reportGroup, radiologyReportComments).getValueText(), equalTo("CORRECTED READING"));
        assertThat(getObs(reportGroup, radiologyReportType).getValueCoded(), equalTo(correctionConcept));
    }

    @Test
    public void shouldKeepParagraphBreaksAndJoinPagesWithANewLine() throws Exception {
        oruToObsTranslator.fromORU_R01(finalMessage(FINAL_STATUS_AND_DATE, "FINDINGS~~IMPRESSION")
                .replace("\rOBX|2|RP|", "\rOBX|2|TX|36657-5^X-RAY, FOOT||SECOND PAGE\rOBX|3|RP|"));

        Obs reportGroup = rwandaEmrService.getEncounters().get(1).getObsAtTopLevel(false).iterator().next();
        assertThat(getObs(reportGroup, radiologyReportComments).getValueText(), equalTo("FINDINGS\n\nIMPRESSION\nSECOND PAGE"));
    }

    @Test
    public void shouldExtractTheViewerAddressFromTheReferencePointer() {
        assertThat(HL7Utils.getViewerUrl("^https://pacs/viewer?a=1&b=2"), equalTo("https://pacs/viewer?a=1&b=2"));
        assertThat(HL7Utils.getViewerUrl("https://pacs/viewer"), equalTo("https://pacs/viewer"));
        assertThat(HL7Utils.getViewerUrl("PTR^http://pacs/view^IMAGE"), equalTo("http://pacs/view"));
        assertThat(HL7Utils.getViewerUrl("^"), nullValue());
        assertThat(HL7Utils.getViewerUrl(null), nullValue());
    }

    private void testStudyEncounter(Encounter studyEncounter, boolean hasImageUrl) throws Exception {
        assertThat(studyEncounter.getPatient(), equalTo(patient));
        assertThat(studyEncounter.getEncounterType(), equalTo(radiologyConfig.getRadiologyStudyEncounterType()));
        assertThat(studyEncounter.getEncounterDatetime(), equalTo(ymdhms.parse("20250520000000")));
        assertThat(studyEncounter.getLocation(), equalTo(rwandaEmrConfig.getUnknownLocation()));
        assertThat(studyEncounter.getEncounterProviders().size(), equalTo(1));
        EncounterProvider studyProvider = studyEncounter.getEncounterProviders().iterator().next();
        assertThat(studyProvider.getProvider(), equalTo(rwandaEmrConfig.getUnknownProvider()));
        assertThat(studyProvider.getEncounterRole(), equalTo(radiologyConfig.getRadiologyTechnicianEncounterRole()));
        assertThat(studyEncounter.getObsAtTopLevel(false).size(), equalTo(1));
        Obs studyObs = studyEncounter.getObsAtTopLevel(false).iterator().next();
        assertThat(studyObs.getConcept(), equalTo(radiologyConfig.getRadiologyStudyConstruct()));
        assertThat(studyObs.getOrder(), equalTo(testOrder));
        assertThat(studyObs.getGroupMembers().size(), equalTo(3));
        assertThat(getObs(studyObs, radiologyAccessionNumber).getValueText(), equalTo(testOrder.getOrderNumber()));
        assertThat(getObs(studyObs, radiologyAccessionNumber).getOrder(), equalTo(testOrder));
        assertThat(getObs(studyObs, radiologyProcedurePerformed).getValueCoded(), equalTo(xrayConcept));
        assertThat(getObs(studyObs, radiologyProcedurePerformed).getOrder(), equalTo(testOrder));
        assertThat(getObs(studyObs, radiologyImagesAvailable).getOrder(), equalTo(testOrder));
        if (hasImageUrl) {
            assertThat(getObs(studyObs, radiologyImagesAvailable).getValueCoded(), equalTo(conceptService.getTrueConcept()));
            assertThat(getObs(studyObs, radiologyImagesAvailable).getComment(), equalTo("https://192.168.3.100/PACSAPI/Launch_Viewer?Username=hisuser&Password=hisuser&AccessionNumber=ORD-764591"));
        }
        else {
            assertThat(getObs(studyObs, radiologyImagesAvailable).getValueCoded(), equalTo(conceptService.getFalseConcept()));
            assertThat(getObs(studyObs, radiologyImagesAvailable).getComment(), nullValue());
        }
    }

    Obs getObs(Obs obsGroup, Concept memberObs) {
        for (Obs o : obsGroup.getGroupMembers()) {
            if (o.getConcept().equals(memberObs)) {
                return o;
            }
        }
        return null;
    }
}