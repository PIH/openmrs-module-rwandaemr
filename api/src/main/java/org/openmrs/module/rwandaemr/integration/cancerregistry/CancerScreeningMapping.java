package org.openmrs.module.rwandaemr.integration.cancerregistry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import lombok.Data;

/**
 * Describes how the obs of an HTML form are turned into the items of the Cancer Registry
 * QuestionnaireResponse. Loaded from cancerregistry/cervical-screening-mapping.json.
 */
@Data
public class CancerScreeningMapping {

    public static final String TYPE_CODING = "coding";
    public static final String TYPE_DISPLAY = "display";
    public static final String TYPE_STRING = "string";
    public static final String TYPE_DATE = "date";
    public static final String TYPE_NUMBER = "number";

    private String description;

    /** Forms (uuid) whose encounters are sent to the registry */
    private List<String> formUuids = new ArrayList<>();

    private String bundleProfile;

    private String questionnaire;

    /** linkId of the item whose coding becomes Encounter.type */
    private String encounterTypeItem;

    /** linkId of the item whose codings become Encounter.reasonCode */
    private String encounterReasonItem;

    /** linkId of the free-text item added as text to the "other" Encounter.reasonCode */
    private String encounterReasonTextItem;

    /** linkId of the item whose text becomes Encounter.serviceType */
    private String encounterServiceItem;

    /** Shared answer lists that items reference by name */
    private Map<String, ValueSet> valueSets = new HashMap<>();

    private List<Item> items = new ArrayList<>();

    public boolean isMappedForm(String formUuid) {
        return formUuid != null && formUuids != null && formUuids.contains(formUuid);
    }

    /**
     * @return the code system of the item, taken from the item itself or else from its value set
     */
    public String getSystem(Item item) {
        if (item.getSystem() != null) {
            return item.getSystem();
        }
        ValueSet valueSet = item.getValueSet() == null ? null : valueSets.get(item.getValueSet());
        return valueSet == null ? null : valueSet.getSystem();
    }

    /**
     * @return the answer for the given answer concept uuid: the item's own answers win over its value set
     */
    public Answer getAnswer(Item item, String answerConceptUuid) {
        if (item.getAnswers() != null && item.getAnswers().containsKey(answerConceptUuid)) {
            return item.getAnswers().get(answerConceptUuid);
        }
        ValueSet valueSet = item.getValueSet() == null ? null : valueSets.get(item.getValueSet());
        if (valueSet != null && valueSet.getAnswers() != null) {
            return valueSet.getAnswers().get(answerConceptUuid);
        }
        return null;
    }

    @Data
    public static class Item {

        private String linkId;

        private String text;

        /** Uuid of the question concept of the obs */
        private String concept;

        /** coding, display, string, date or number */
        private String type;

        private String system;

        /** Name of an entry in {@link CancerScreeningMapping#getValueSets()} */
        private String valueSet;

        /**
         * Optional HTML form obs ids. When a form uses the same concept twice (for example past and
         * current treatment), only obs saved by these fields are used. Obs saved without a form
         * field path are always used.
         */
        private List<String> fieldIds = Collections.emptyList();

        /** Answer concept uuid to registry code */
        private Map<String, Answer> answers = new HashMap<>();
    }

    @Data
    public static class ValueSet {

        private String system;

        private Map<String, Answer> answers = new HashMap<>();
    }

    @Data
    public static class Answer {

        private String code;

        private String display;
    }
}
