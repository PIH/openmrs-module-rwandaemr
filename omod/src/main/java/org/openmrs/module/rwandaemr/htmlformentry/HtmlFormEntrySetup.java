package org.openmrs.module.rwandaemr.htmlformentry;

import org.apache.commons.io.FileUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.FormResource;
import org.openmrs.api.FormService;
import org.openmrs.api.context.Context;
import org.openmrs.customdatatype.datatype.FreeTextDatatype;
import org.openmrs.module.htmlformentry.HtmlForm;
import org.openmrs.module.htmlformentry.HtmlFormEntryConstants;
import org.openmrs.module.htmlformentry.HtmlFormEntryService;
import org.openmrs.module.htmlformentry.HtmlFormEntryUtil;
import org.openmrs.module.rwandaemr.config.Setup;
import org.openmrs.ui.framework.BasicUiUtils;
import org.openmrs.ui.framework.UiUtils;
import org.openmrs.util.OpenmrsUtil;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Node;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static org.openmrs.module.htmlformentry.HtmlFormEntryConstants.HTML_FORM_TAG;

@Component
public class HtmlFormEntrySetup implements Setup {

    protected static Log log = LogFactory.getLog(HtmlFormEntrySetup.class);

    public static final String INSURANCE_POLICY_OBS_TAG = "insurancePolicyObs";

    public static final String ICD11_DIAGNOSES_TAG = "icd11Diagnoses";

    public static final String ANESTHESIA_CASE_ID_OBS_TAG = "anesthesiaCaseIdObs";

    public static final String LABOUR_EPISODE_ID_OBS_TAG = "labourEpisodeIdObs";

    public static final String APPOINTMENT_BOOKING_TAG = "appointmentBooking";

    public static final String RADIOLOGY_REPORT_ORDER_TAG = "radiologyReportOrder";

    public static final String INSURANCE_APPROVAL_CHECK_TAG = "insuranceApprovalCheck";

    /**
     * Former name of {@link #INSURANCE_APPROVAL_CHECK_TAG}, still accepted
     */
    public static final String MMI_APPROVAL_CHECK_TAG = "mmiApprovalCheck";

    public static final String QUEUEING_PATIENT_TAG = "queueingPatient";

    public static final String PATHOLOGY_CASE_TAG = "pathologyCase";
    public static final String CYTOLOGY_LAB_RESULTS_TAG = "cytologyLabResults";

    public static final String FORM_ENGINE_RESOURCE_NAME = "formEngine";

    public static final String FORM_ENGINE_RESOURCE_VALUE = "htmlformentry";

    public static final Map<String, String> CONFIG_FORMS = new HashMap<>();

    public void initialize() {
        UiUtils uiUtils = Context.getRegisteredComponent("uiUtils", BasicUiUtils.class);
        HtmlFormEntryService htmlFormEntryService = Context.getService(HtmlFormEntryService.class);
        FormService formService = Context.getService(FormService.class);

        // Register tag handlers
        InsurancePolicyObsTagHandler tagHandler = new InsurancePolicyObsTagHandler();
        tagHandler.setUiUtils(uiUtils);
        htmlFormEntryService.addHandler(INSURANCE_POLICY_OBS_TAG, tagHandler);
        log.warn("Registered " + INSURANCE_POLICY_OBS_TAG + " tag with htmlformentry");

        Icd11DiagnosesTagHandler icd11DiagnosesTagHandler = new Icd11DiagnosesTagHandler();
        icd11DiagnosesTagHandler.setUiUtils(uiUtils);
        htmlFormEntryService.addHandler(ICD11_DIAGNOSES_TAG, icd11DiagnosesTagHandler);
        log.warn("Registered " + ICD11_DIAGNOSES_TAG + " tag with htmlformentry");

        htmlFormEntryService.addHandler(ANESTHESIA_CASE_ID_OBS_TAG, new AnesthesiaCaseIdObsTagHandler());
        log.warn("Registered " + ANESTHESIA_CASE_ID_OBS_TAG + " tag with htmlformentry");

        htmlFormEntryService.addHandler(LABOUR_EPISODE_ID_OBS_TAG, new LabourEpisodeIdObsTagHandler());
        log.warn("Registered " + LABOUR_EPISODE_ID_OBS_TAG + " tag with htmlformentry");

        AppointmentBookingTagHandler appointmentBookingTagHandler = new AppointmentBookingTagHandler();
        htmlFormEntryService.addHandler(APPOINTMENT_BOOKING_TAG, appointmentBookingTagHandler);
        log.warn("Registered " + APPOINTMENT_BOOKING_TAG + " tag with htmlformentry");

        htmlFormEntryService.addHandler(RADIOLOGY_REPORT_ORDER_TAG, new RadiologyReportOrderTagHandler());
        log.warn("Registered " + RADIOLOGY_REPORT_ORDER_TAG + " tag with htmlformentry");

        htmlFormEntryService.addHandler(INSURANCE_APPROVAL_CHECK_TAG, new InsuranceApprovalCheckTagHandler());
        htmlFormEntryService.addHandler(MMI_APPROVAL_CHECK_TAG, new InsuranceApprovalCheckTagHandler());
        log.warn("Registered " + INSURANCE_APPROVAL_CHECK_TAG + " (and " + MMI_APPROVAL_CHECK_TAG + ") tag with htmlformentry");

        QueueingPatientTagHandler queueingPatientTagHandler = new QueueingPatientTagHandler();
        htmlFormEntryService.addHandler(QUEUEING_PATIENT_TAG, queueingPatientTagHandler);
        log.warn("Registered " + QUEUEING_PATIENT_TAG + " tag with htmlformentry");

        htmlFormEntryService.addHandler(PATHOLOGY_CASE_TAG, new PathologyCaseTagHandler());
        htmlFormEntryService.addHandler(CYTOLOGY_LAB_RESULTS_TAG, new CytologyLabResultsTagHandler());
        log.warn("Registered " + PATHOLOGY_CASE_TAG + " tag with htmlformentry");

        // Add form engine resources
        int numResourcesSaved = 0;
        for (HtmlForm htmlForm : htmlFormEntryService.getAllHtmlForms()) {
            FormResource formResource = formService.getFormResource(htmlForm.getForm(), FORM_ENGINE_RESOURCE_NAME);
            if (formResource == null) {
                FormResource resource = new FormResource();
                resource.setForm(htmlForm.getForm());
                resource.setName(FORM_ENGINE_RESOURCE_NAME);
                resource.setValueReferenceInternal(FORM_ENGINE_RESOURCE_VALUE);
                resource.setDatatypeClassname(FreeTextDatatype.class.getName());
                formService.saveFormResource(resource);
                numResourcesSaved++;
            }
        }
        log.warn("Registered " + numResourcesSaved + " resource(s) for htmlformentry");

        // Cache reference to configuration file that loaded each form
        File formDir = Paths.get(OpenmrsUtil.getApplicationDataDirectory(), "configuration", "htmlforms").toFile();
        for (File file : Objects.requireNonNull(formDir.listFiles())) {
            try {
                String xmlData = FileUtils.readFileToString(file, StandardCharsets.UTF_8);
                Document doc = HtmlFormEntryUtil.stringToDocument(xmlData);
                Node htmlFormNode = HtmlFormEntryUtil.findChild(doc, HTML_FORM_TAG);
                Map<String, String> nodeAttributes = HtmlFormEntryUtil.getNodeAttributes(htmlFormNode);
                String htmlFormUuid = nodeAttributes.get(HtmlFormEntryConstants.HTML_FORM_UUID_ATTRIBUTE);
                CONFIG_FORMS.put(htmlFormUuid, file.getName());
            }
            catch (Exception e) {
                throw new RuntimeException("Error loading htmlform attributes for " + file.getName(), e);
            }
        }
        log.warn("Registered " + CONFIG_FORMS.size() + " form(s) loaded from configuration for htmlformentry");
        log.warn("HTMLFormEntry Configured");
    }
}
