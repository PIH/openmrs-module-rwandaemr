/**
 * The contents of this file are subject to the OpenMRS Public License
 * Version 1.0 (the "License"); you may not use this file except in
 * compliance with the License. You may obtain a copy of the License at
 * http://license.openmrs.org
 *
 * Software distributed under the License is distributed on an "AS IS"
 * basis, WITHOUT WARRANTY OF ANY KIND, either express or implied. See the
 * License for the specific language governing rights and limitations
 * under the License.
 *
 * Copyright (C) OpenMRS, LLC.  All Rights Reserved.
 */
package org.openmrs.module.rwandaemr.radiology;

import ca.uhn.hl7v2.HL7Exception;
import ca.uhn.hl7v2.model.Message;
import ca.uhn.hl7v2.model.v23.group.ORU_R01_ORDER_OBSERVATION;
import ca.uhn.hl7v2.model.v23.message.ORU_R01;
import ca.uhn.hl7v2.model.v23.segment.OBR;
import ca.uhn.hl7v2.model.v23.segment.OBX;
import org.apache.commons.lang.BooleanUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.Concept;
import org.openmrs.Encounter;
import org.openmrs.EncounterProvider;
import org.openmrs.EncounterRole;
import org.openmrs.Obs;
import org.openmrs.Order;
import org.openmrs.Provider;
import org.openmrs.api.ConceptService;
import org.openmrs.api.OrderService;
import org.openmrs.module.emrapi.adt.AdtService;
import org.openmrs.module.rwandaemr.RwandaEmrConfig;
import org.openmrs.module.rwandaemr.RwandaEmrService;
import org.openmrs.util.OpenmrsUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

import static org.openmrs.module.rwandaemr.radiology.HL7Utils.getField;
import static org.openmrs.module.rwandaemr.radiology.HL7Utils.parseDatetime;

/**
 * This class is responsible for parsing an ORU_R01 HL7 message containing observations for a particular order
 * and creating the necessary encounters and observations in OpenMRS that correspond to this
 */
@Component
public class ORUR01ToObsTranslator extends BaseHL7Translator {

    private final Log log = LogFactory.getLog(getClass());

    final OrderService orderService;
    final RwandaEmrService rwandaEmrService;

    public ORUR01ToObsTranslator(
            @Autowired AdtService adtService,
            @Autowired ConceptService conceptService,
            @Autowired RwandaEmrConfig rwandaEmrConfig,
            @Autowired OrderService orderService,
            @Autowired RwandaEmrService rwandaEmrService) {
        super(adtService, conceptService, rwandaEmrConfig);
        this.orderService = orderService;
        this.rwandaEmrService = rwandaEmrService;
    }

    public void fromORU_R01(String hl7MessageString) throws HL7Exception {
        Message message = HL7Utils.getNonValidatingPipeParser().parse(hl7MessageString);
        ORU_R01 oruR01 = (ORU_R01) message;
        OBR obr = oruR01.getRESPONSE().getORDER_OBSERVATION().getOBR();

        // RIS will not be creating orders.  Fail if the order with the given order number is not found.
        String orderNumber = obr.getObr2_PlacerOrderNumber(0).getEntityIdentifier().getValue();
        Order order = orderService.getOrderByOrderNumber(orderNumber);
        if (order == null) {
            throw new IllegalArgumentException("Order with order number " + orderNumber + " not found");
        }

        // The report is sent as one TX segment per page, followed by an RP segment with the image viewer link
        List<OBX> reportPages = new ArrayList<>();
        OBX imageLinkObx = null;
        ORU_R01_ORDER_OBSERVATION orderObservation = oruR01.getRESPONSE().getORDER_OBSERVATION();
        for (int i = 0; i < orderObservation.getOBSERVATIONReps(); i++) {
            OBX obx = orderObservation.getOBSERVATION(i).getOBX();
            if ("RP".equals(obx.getObx2_ValueType().getValue())) {
                imageLinkObx = imageLinkObx == null ? obx : imageLinkObx;
            }
            else if (i == 0 || "TX".equals(obx.getObx2_ValueType().getValue())) {
                reportPages.add(obx);
            }
        }
        OBX obx1 = reportPages.isEmpty() ? orderObservation.getOBSERVATION(0).getOBX() : reportPages.get(0);

        // RIS is capable of both text and PDF reports.  Code here is set up to accept text, so fail if format is not TX
        String reportFormat = obx1.getObx2_ValueType().getValue();
        if (StringUtils.isNotBlank(reportFormat) && !"TX".equals(reportFormat)) {
            throw new IllegalArgumentException("Report format of TX expected, but '" + reportFormat + "' was received");
        }

        // The status should always be present.
        // I=COMPLETED (study performed, not yet read)
        // R=READ (read but report is preliminary)
        // F=FINAL (read and report is final)
        // P=PRINT (final report has been printed)
        String status = obx1.getObx11_ObservResultStatus().getValue();

        // The test performed should always be present. Fail if this is not found.
        String testIdentifier = obx1.getObx3_ObservationIdentifier().getIdentifier().getValue();
        if (StringUtils.isBlank(testIdentifier)) {
            throw new IllegalArgumentException("No procedure found in OBX message");
        }
        // Several tests sent as one study come back with the first test's code followed by the combined marker
        List<Order> studyOrders = getStudyOrders(order, orderNumber);
        String procedureCode = StringUtils.removeEndIgnoreCase(testIdentifier, OrderToORMO01Translator.COMBINED_PROCEDURE_MARKER);
        boolean combined = studyOrders.size() > 1 || !procedureCode.equals(testIdentifier);
        Concept testPerformedValue = conceptService.getConceptByReference("LOINC:" + procedureCode);
        if (testPerformedValue == null && !combined) {
            throw new IllegalArgumentException("No procedure found with LOINC code = " + testIdentifier);
        }

        // Study
        String dateTimeStudyPerformed = getField(hl7MessageString, "OBX", 19); // TODO: This is available in HL7 v2.5 only
        String dateTimeStudyReceivedOnPacs = obx1.getObx12_DateLastObsNormalValues().getTimeOfAnEvent().getValue();
        String imageViewerLink = imageLinkObx == null ? null
                : HL7Utils.getViewerUrl(imageLinkObx.getObx5_ObservationValue(0).getData().encode());

        // Report, with its pages in the order they were sent.  Blank lines within a page are kept, as paragraph breaks;
        // the text is joined with "\n" whatever the server's system, so the stored text is the same everywhere.
        List<String> pageTexts = new ArrayList<>();
        for (OBX page : reportPages) {
            List<String> lines = new ArrayList<>();
            for (int i = 0; i < page.getObx5_ObservationValueReps(); i++) {
                lines.add(StringUtils.defaultString(HL7Utils.decodeReportText(page.getObx5_ObservationValue(i).getData().encode())));
            }
            String pageText = StringUtils.join(lines, "\n");
            if (StringUtils.isNotBlank(pageText)) {
                pageTexts.add(StringUtils.strip(pageText, "\n"));
            }
        }
        String reportText = pageTexts.isEmpty() ? null : StringUtils.join(pageTexts, "\n");
        String reportDateStr = obx1.getObx14_DateTimeOfTheObservation().getTimeOfAnEvent().getValue();
        // Look up radiologist by id only, ignore any name passed in.
        String radiologistId = obx1.getObx16_ResponsibleObserver().getIDNumber().getValue();
        Provider radiologist = (StringUtils.isBlank(radiologistId) ? null : rwandaEmrConfig.getProviderByIdentifier(radiologistId));

        // Study date and report date must both be non-null.  Determine the best dates for each
        Date studyDate = null;
        Date dateStudyReceivedOnPacs = null;
        Date reportDate = null;
        if (StringUtils.isNotBlank(dateTimeStudyPerformed)) {
            studyDate = parseDatetime(dateTimeStudyPerformed);
        }
        if (StringUtils.isNotBlank(dateTimeStudyReceivedOnPacs)) {
            dateStudyReceivedOnPacs = parseDatetime(dateTimeStudyReceivedOnPacs);
        }
        if (StringUtils.isNotBlank(reportDateStr)) {
            reportDate = parseDatetime(reportDateStr);
        }
        if (studyDate == null && dateStudyReceivedOnPacs != null) {
            studyDate = dateStudyReceivedOnPacs;
        }
        if (studyDate == null && reportDate != null) {
            studyDate = reportDate;
        }
        if (studyDate == null && StringUtils.isNotBlank(imageViewerLink)) {
            studyDate = order.getEncounter().getEncounterDatetime();
        }
        boolean reportDateFromMessage = reportDate != null;
        if (reportDate == null && StringUtils.isNotBlank(reportText)) {
            reportDate = studyDate != null ? studyDate : order.getEncounter().getEncounterDatetime();
        }

        // Reports for some modalities are entered in OpenMRS by a radiologist; PACS must never change or clear them
        RadiologyConfig radiologyConfig = rwandaEmrConfig.getRadiologyConfig();
        if (reportDate != null && radiologyConfig.isManualReportModality(radiologyConfig.getModality(order.getConcept()))) {
            log.info("Ignoring report data from PACS for order " + orderNumber + ": its report is entered in OpenMRS");
            reportDate = null;
        }

        // The study and report apply to every test in the study, each recorded against its own order and procedure
        List<Encounter> encounters = new ArrayList<>();
        for (Order studyOrder : studyOrders) {
            Concept procedurePerformed = combined ? studyOrder.getConcept() : testPerformedValue;
            if (studyDate != null) {
                encounters.add(createOrUpdateRadiologyStudy(studyOrder, studyDate, procedurePerformed, imageViewerLink));
            }
            if (reportDate != null) {
                String outdated = getReasonReportIsOutdated(studyOrder, reportDateFromMessage ? reportDate : null, status);
                if (outdated != null) {
                    log.warn("Ignoring the report in the PACS message for order " + studyOrder.getOrderNumber() + ": " + outdated);
                }
                else {
                    encounters.add(createOrUpdateRadiologyReport(studyOrder, reportDate, procedurePerformed, status, radiologist, reportText));
                }
            }
        }

        if (encounters.isEmpty()) {
            log.warn("No radiology study or report data to create or update for order number: " + orderNumber);
        }
        else {
            rwandaEmrService.saveEncounters(encounters);
        }
    }

    /**
     * PACS may send a report again, or messages may be processed out of order (a failed message resent later), so a
     * report message must not replace a newer report: one with a later report date (OBX-14), or a final or corrected
     * report replaced by a preliminary one.
     * @param reportDate the report date of the message, or null if the message has none
     * @return why the message's report is older than the one recorded, or null if it can be recorded
     */
    protected String getReasonReportIsOutdated(Order order, Date reportDate, String status) {
        RadiologyConfig radiologyConfig = rwandaEmrConfig.getRadiologyConfig();
        Obs reportGroup = getReportGroup(order);
        if (reportGroup == null || reportGroup.getEncounter() == null) {
            return null;
        }
        Date recorded = reportGroup.getEncounter().getEncounterDatetime();
        if (reportDate != null && recorded != null && reportDate.before(recorded)) {
            return "its report date " + reportDate + " is before that of the recorded report, " + recorded;
        }
        Obs statusObs = getObsFromGroup(reportGroup, radiologyConfig.getRadiologyReportType());
        Concept recordedStatus = statusObs == null || BooleanUtils.isTrue(statusObs.getVoided()) ? null : statusObs.getValueCoded();
        boolean recordedFinal = recordedStatus != null && (recordedStatus.equals(radiologyConfig.getFinalStatusConcept())
                || recordedStatus.equals(radiologyConfig.getCorrectionStatusConcept()));
        if ("R".equalsIgnoreCase(status) && recordedFinal) {
            return "it is a preliminary report, and the recorded report is final";
        }
        return null;
    }

    /**
     * @return the obs group of the report of this order, or null if it has none
     */
    private Obs getReportGroup(Order order) {
        RadiologyConfig radiologyConfig = rwandaEmrConfig.getRadiologyConfig();
        Obs ret = null;
        for (Obs obs : rwandaEmrService.getObsByOrder(order)) {
            if (obs.getConcept().equals(radiologyConfig.getRadiologyReportConstruct())) {
                ret = obs;
            }
        }
        return ret;
    }

    /**
     * Records a report entered in OpenMRS by a radiologist, for modalities that do not send reports through PACS.  It is
     * saved the same way as a report received from PACS, as a final report, but only on the given test: each test of a
     * study is reported separately.  Changing the text of a final report records it as a correction.
     */
    public void saveManualReport(Order order, Date reportDate, Provider radiologist, String reportText) {
        List<Encounter> encounters = new ArrayList<>();
        encounters.add(createOrUpdateRadiologyReport(order, reportDate, order.getConcept(), "F", radiologist, reportText));
        rwandaEmrService.saveEncounters(encounters);
    }

    /**
     * @return the Radiology Study Encounter, updated with the given values
     */
    protected Encounter createOrUpdateRadiologyStudy(Order order, Date studyDate, Concept testPerformedValue, String imageViewerLink) {
        RadiologyConfig radiologyConfig = rwandaEmrConfig.getRadiologyConfig();;

        // Record an encounter representing the study, if not already present, or update existing one
        Encounter encounter = null;
        Obs radiologyStudyGroup = null;
        List<Obs> obsForOrder = rwandaEmrService.getObsByOrder(order);
        for (Obs obs : obsForOrder) {
            if (obs.getConcept().equals(radiologyConfig.getRadiologyStudyConstruct())) {
                radiologyStudyGroup = obs;
                encounter = radiologyStudyGroup.getEncounter();
            }
        }
        if (encounter == null) {
            encounter = new Encounter();
            encounter.setPatient(order.getPatient());
            encounter.setEncounterType(radiologyConfig.getRadiologyStudyEncounterType());
            Date now = new Date();
            if (studyDate.after(now)) {
                log.warn("Study date is in the future: " + studyDate + " > " + now + ", adjusting to current date.");
                studyDate = now;
            }
            encounter.setEncounterDatetime(studyDate);
            encounter.setLocation(rwandaEmrConfig.getUnknownLocation()); // TODO: What location to use here?
            addEncounterProvider(encounter, radiologyConfig.getRadiologyTechnicianEncounterRole(), null); // TODO: What provider to use here?
        }
        else {
            if (studyDate != null && !studyDate.equals(encounter.getEncounterDatetime())) {
                encounter.setEncounterDatetime(studyDate);
            }
        }

        // Create Radiology Study Obs Group if not present
        if (radiologyStudyGroup == null) {
            radiologyStudyGroup = createObs(encounter, order, null, radiologyConfig.getRadiologyStudyConstruct());
        }

        // Add or modify existing accession number obs in radiology study obs group
        Obs accessionNumberObs = getObsFromGroup(radiologyStudyGroup, radiologyConfig.getRadiologyAccessionNumber());
        if (accessionNumberObs == null || !order.getOrderNumber().equals(accessionNumberObs.getValueText())) {
            accessionNumberObs = replaceObs(encounter, order, radiologyStudyGroup, accessionNumberObs, radiologyConfig.getRadiologyAccessionNumber());
            accessionNumberObs.setValueText(order.getOrderNumber());
        }

        // Add or modify existing procedure obs in radiology study obs group
        Obs procedureObs = getObsFromGroup(radiologyStudyGroup, radiologyConfig.getRadiologyProcedurePerformed());
        if (testPerformedValue == null) {
            voidObs(procedureObs);
        }
        else {
            if (procedureObs == null || !OpenmrsUtil.nullSafeEquals(testPerformedValue, procedureObs.getValueCoded())) {
                procedureObs = replaceObs(encounter, order, radiologyStudyGroup, procedureObs, radiologyConfig.getRadiologyProcedurePerformed());
                procedureObs.setValueCoded(testPerformedValue);
            }
        }

        // Add or modify existing images available obs in radiology study obs group.  A message without a viewer link,
        // such as a report sent separately from the images, keeps the link received earlier.
        Obs hasImagesAvailableObs = getObsFromGroup(radiologyStudyGroup, radiologyConfig.getRadiologyImagesAvailable());
        boolean keepExistingLink = StringUtils.isBlank(imageViewerLink) && hasImagesAvailableObs != null
                && StringUtils.isNotBlank(hasImagesAvailableObs.getComment());
        if (!keepExistingLink) {
            boolean hasImages = StringUtils.isNotBlank(imageViewerLink);
            Concept hasImagesValueCoded = hasImages ? conceptService.getTrueConcept() : conceptService.getFalseConcept();
            String link = hasImages ? imageViewerLink : null;
            if (hasImagesAvailableObs == null || !OpenmrsUtil.nullSafeEquals(hasImagesValueCoded, hasImagesAvailableObs.getValueCoded())
                    || !OpenmrsUtil.nullSafeEquals(link, StringUtils.trimToNull(hasImagesAvailableObs.getComment()))) {
                hasImagesAvailableObs = replaceObs(encounter, order, radiologyStudyGroup, hasImagesAvailableObs, radiologyConfig.getRadiologyImagesAvailable());
                hasImagesAvailableObs.setValueCoded(hasImagesValueCoded);
                hasImagesAvailableObs.setComment(link);
            }
        }

        return encounter;
    }

    /**
     * @return the Radiology Report Encounter, updated with the given values
     */
    protected Encounter createOrUpdateRadiologyReport(Order order, Date reportDate, Concept testPerformedValue, String status, Provider radiologist, String reportText) {
        RadiologyConfig radiologyConfig = rwandaEmrConfig.getRadiologyConfig();;

        // Record an encounter representing the report, if not already present, or update existing one
        Encounter encounter = null;
        Obs radiologyReportGroup = null;
        List<Obs> obsForOrder = rwandaEmrService.getObsByOrder(order);
        for (Obs obs : obsForOrder) {
            if (obs.getConcept().equals(radiologyConfig.getRadiologyReportConstruct())) {
                radiologyReportGroup = obs;
                encounter = radiologyReportGroup.getEncounter();
            }
        }
        radiologist = (radiologist == null ? rwandaEmrConfig.getUnknownProvider() : radiologist);
        if (encounter == null) {
            encounter = new Encounter();
            encounter.setPatient(order.getPatient());
            encounter.setEncounterType(radiologyConfig.getRadiologyReportEncounterType());
            Date now = new Date();
            if (reportDate.after(now)) {
                log.warn("Report date is in the future: " + reportDate + " > " + now + ", adjusting to current date.");
                reportDate = now;
            }
            encounter.setEncounterDatetime(reportDate);
            encounter.setLocation(rwandaEmrConfig.getUnknownLocation()); // TODO: What location to use here?
            addEncounterProvider(encounter, radiologyConfig.getPrincipalResultsInterpreterEncounterRole(), radiologist);
        }
        else {
            if (reportDate != null && !reportDate.equals(encounter.getEncounterDatetime())) {
                encounter.setEncounterDatetime(reportDate);
            }
            if (!radiologist.equals(rwandaEmrConfig.getUnknownProvider())) {
                addEncounterProvider(encounter, radiologyConfig.getPrincipalResultsInterpreterEncounterRole(), radiologist);
            }
        }

        // Create Radiology Report Obs Group if not present
        if (radiologyReportGroup == null) {
            radiologyReportGroup = createObs(encounter, order, null, radiologyConfig.getRadiologyReportConstruct());
        }

        // Add or modify existing accession number obs in radiology study obs group
        Obs accessionNumberObs = getObsFromGroup(radiologyReportGroup, radiologyConfig.getRadiologyAccessionNumber());
        if (accessionNumberObs == null || !order.getOrderNumber().equals(accessionNumberObs.getValueText())) {
            accessionNumberObs = replaceObs(encounter, order, radiologyReportGroup, accessionNumberObs, radiologyConfig.getRadiologyAccessionNumber());
            accessionNumberObs.setValueText(order.getOrderNumber());
        }

        // Add or modify existing procedure obs in radiology study obs group
        Obs procedureObs = getObsFromGroup(radiologyReportGroup, radiologyConfig.getRadiologyProcedurePerformed());
        if (testPerformedValue == null) {
            voidObs(procedureObs);
        }
        else {
            if (procedureObs == null || !OpenmrsUtil.nullSafeEquals(testPerformedValue, procedureObs.getValueCoded())) {
                procedureObs = replaceObs(encounter, order, radiologyReportGroup, procedureObs, radiologyConfig.getRadiologyProcedurePerformed());
                procedureObs.setValueCoded(testPerformedValue);
            }
        }

        // Add or modify existing comment obs in radiology report obs group
        Obs commentsObs = getObsFromGroup(radiologyReportGroup, radiologyConfig.getRadiologyReportComments());

        String existingReportText = commentsObs == null ? null : commentsObs.getValueText();
        String newReportText = reportText == null ? "" : reportText;
        boolean commentsChanged = existingReportText != null && !existingReportText.equals(newReportText);

        if (StringUtils.isBlank(reportText)) {
            voidObs(commentsObs);
        }
        else {
            if (commentsObs == null || !reportText.equals(commentsObs.getValueText())) {
                commentsObs = replaceObs(encounter, order, radiologyReportGroup, commentsObs, radiologyConfig.getRadiologyReportComments());
                commentsObs.setValueText(reportText);
            }
        }

        // Get status concept  I=COMPLETED, R=READ, F=FINAL, P=PRINT
        Obs statusObs = getObsFromGroup(radiologyReportGroup, radiologyConfig.getRadiologyReportType());
        boolean recordedCorrection = statusObs != null && radiologyConfig.getCorrectionStatusConcept() != null
                && radiologyConfig.getCorrectionStatusConcept().equals(statusObs.getValueCoded());
        Concept statusConcept = null;
        if ("R".equalsIgnoreCase(status)) {
            statusConcept = radiologyConfig.getPreliminaryStatusConcept();
        }
        else if ("F".equalsIgnoreCase(status) || "P".equalsIgnoreCase(status)) {
            // A corrected report sent again unchanged stays a correction
            statusConcept = commentsChanged || recordedCorrection ? radiologyConfig.getCorrectionStatusConcept()
                    : radiologyConfig.getFinalStatusConcept();
        }

        // Add or modify existing status obs in radiology report obs group
        if (statusConcept == null) {
            voidObs(statusObs);
        }
        else {
            if (statusObs == null || !OpenmrsUtil.nullSafeEquals(statusConcept, statusObs.getValueCoded())) {
                statusObs = replaceObs(encounter, order, radiologyReportGroup, statusObs, radiologyConfig.getRadiologyReportType());
                statusObs.setValueCoded(statusConcept);
            }
        }

        return encounter;
    }

    /**
     * @return the active orders sent to PACS in the study with the given accession number.  These share the accession
     * number and are all in the same encounter.  An order sent on its own is its own study.
     */
    protected List<Order> getStudyOrders(Order order, String accessionNumber) {
        List<Order> ret = new ArrayList<>();
        if (accessionNumber != null && accessionNumber.equals(order.getAccessionNumber()) && order.getEncounter() != null) {
            for (Order o : order.getEncounter().getOrders()) {
                boolean cancelled = BooleanUtils.isTrue(o.getVoided()) || o.getDateStopped() != null;
                if (!cancelled && accessionNumber.equals(o.getAccessionNumber())) {
                    ret.add(o);
                }
            }
            ret.sort(Comparator.comparing(Order::getOrderId, Comparator.nullsLast(Comparator.naturalOrder())));
        }
        if (!ret.contains(order)) {
            ret.add(0, order);
        }
        return ret;
    }

    private Obs getObsFromGroup(Obs obsGroup, Concept concept) {
        if (obsGroup != null && obsGroup.hasGroupMembers()) {
            for (Obs o : obsGroup.getGroupMembers()) {
                if (o.getConcept().equals(concept)) {
                    return o;
                }
            }
        }
        return null;
    }

    private void voidObs(Obs obs) {
        if (obs != null) {
            obs.setVoided(true);
            obs.setVoidReason("Updated value from incoming HL7");
        }
    }

    /**
     * Saved obs cannot be edited: an obs edited in place stays dirty in the session, and the next query (such as the HQL
     * of {@link RwandaEmrService#getObsByOrder}) auto-flushes it, which fails with an UnchangeableObjectException.  So a
     * changed value is recorded on a new obs that replaces the existing one, as ObsService.saveObs does: the existing obs
     * is voided and the new one is its next version, with status AMENDED.  An obs not yet saved is changed directly.
     * @return the obs on which to record the new value
     */
    private Obs replaceObs(Encounter encounter, Order order, Obs obsGroup, Obs existing, Concept question) {
        if (existing != null && existing.getObsId() == null) {
            return existing;
        }
        Obs obs = createObs(encounter, order, obsGroup, question);
        if (existing != null) {
            voidObs(existing);
            obs.setPreviousVersion(existing);
            obs.setStatus(Obs.Status.AMENDED);
        }
        return obs;
    }

    protected Obs createObs(Encounter encounter, Order order, Obs obsGroup, Concept question) {
        Obs obs = new Obs();
        obs.setEncounter(encounter);
        obs.setConcept(question);
        obs.setOrder(order);
        obs.setObsDatetime(encounter.getEncounterDatetime());
        obs.setLocation(encounter.getLocation());
        obs.setPerson(encounter.getPatient());
        if (obsGroup != null) {
            obsGroup.addGroupMember(obs);
        }
        else {
            encounter.addObs(obs);
        }
        return obs;
    }

    private void addEncounterProvider(Encounter encounter, EncounterRole role, Provider provider) {
        if (provider == null) {
            provider = rwandaEmrConfig.getUnknownProvider();
        }
        for (EncounterProvider ep : encounter.getEncounterProviders()) {
            if (OpenmrsUtil.nullSafeEquals(ep.getEncounterRole(), role) && OpenmrsUtil.nullSafeEquals(ep.getProvider(), provider)
                    && !ep.getVoided()) {
                return;
            }
        }
        EncounterProvider ep = new EncounterProvider();
        ep.setEncounter(encounter);
        ep.setEncounterRole(role);
        ep.setProvider(provider);
        encounter.getEncounterProviders().add(ep);
    }
}
