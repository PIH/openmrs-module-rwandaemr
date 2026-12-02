/*
 * The <pathologyCase> tag of a pathology report form (PathologyCaseElement).  Reads its settings from the JSON in the
 * element with id pathology-case-config:
 *   fieldName         the name of the case dropdown
 *   requestParameter  the page parameter with the request a report was opened for from the queue
 *   details           what the request of each case fills on the report, by the case's request encounter id
 *   fields            the id of each question of the report filled from the request, by what fills it
 *
 * Chooses the case the report was opened for from the queue, or the only case the patient has in the lab, then fills
 * the empty questions the request answers.  A question keeps what was typed or saved, but takes the details of another
 * case chosen in place of the one that filled it.
 */
jQuery(function() {
    var configElement = jQuery('#pathology-case-config');
    if (!configElement.length) {
        return;
    }
    var config = JSON.parse(configElement.text());
    var select = jQuery('select[name="' + config.fieldName + '"]');
    if (!select.val()) {
        var match = new RegExp('[?&]' + config.requestParameter + '=(\\d+)').exec(window.location.search);
        if (match && select.find('option[value="' + match[1] + '"]').length) {
            select.val(match[1]);
        }
        else if (!match && select.find('option').length === 2) {
            select.val(select.find('option').eq(1).val());
        }
    }
    var filled = {};
    var fill = function() {
        var request = config.details[select.val()] || {};
        jQuery.each(config.fields, function(detail, fieldId) {
            var property = fieldId + '.value';
            if (typeof propertyAccessorInfo === 'undefined' || !propertyAccessorInfo[property]) {
                return;
            }
            var current = getValue(property) || '';
            if (current !== '' && current !== filled[property]) {
                return;
            }
            var value = request[detail] || '';
            if (value !== current) {
                setValue(property, value);
            }
            filled[property] = value;
        });
    };
    select.change(fill);
    fill();
});
