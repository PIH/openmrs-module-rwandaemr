package org.openmrs.module.rwandaemr.htmlformentry;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Encounter;
import org.openmrs.api.context.Context;
import org.openmrs.module.htmlformentry.BadFormDesignException;
import org.openmrs.module.htmlformentry.FormEntryContext;
import org.openmrs.module.htmlformentry.FormEntrySession;
import org.openmrs.module.htmlformentry.FormSubmissionController;
import org.openmrs.module.htmlformentry.handler.SubstitutionTagHandler;
import org.openmrs.module.rwandaemr.pathology.CytologyLabResults;
import org.openmrs.module.rwandaemr.pathology.LabTestResult;
import org.openmrs.module.rwandaemr.pathology.PathologyCase;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseKind;

import java.util.List;
import java.util.Map;

/**
 * Shows on a cytology report the results of the lab tests ordered with the request of its case, read only:
 * <pre>
 * &lt;cytologyLabResults results="microbiologyAndBiochemistry"/&gt;  (every lab test but the cell count)
 * &lt;cytologyLabResults results="cellCount"/&gt;                    (the fluid cell count and differential)
 * </pre>
 * The results are those the lab has reported, read each time the form is shown.  A report being viewed or edited shows
 * those of its case; a new report shows those of the case chosen in its &lt;pathologyCase&gt; tag.
 */
public class CytologyLabResultsTagHandler extends SubstitutionTagHandler {

	public static final String CELL_COUNT = "cellCount";

	public static final String MICROBIOLOGY_AND_BIOCHEMISTRY = "microbiologyAndBiochemistry";

	@Override
	protected String getSubstitution(FormEntrySession session, FormSubmissionController controller,
									 Map<String, String> attributes) throws BadFormDesignException {
		String results = StringUtils.trimToEmpty(attributes.get("results"));
		if (!CELL_COUNT.equals(results) && !MICROBIOLOGY_AND_BIOCHEMISTRY.equals(results)) {
			throw new BadFormDesignException("cytologyLabResults needs results=\"" + MICROBIOLOGY_AND_BIOCHEMISTRY
					+ "\" or results=\"" + CELL_COUNT + "\"");
		}
		FormEntryContext context = session.getContext();
		PathologyCase linkedCase = PathologyCaseElement.getLinkedCase(context);
		List<PathologyCase> cases = PathologyCaseElement.getCasesToChoose(linkedCase, context.getExistingPatient(),
				PathologyCaseKind.CYTOLOGY);
		CytologyLabResults labResults = Context.getRegisteredComponents(CytologyLabResults.class).get(0);
		String noTests = CELL_COUNT.equals(results) ? "rwandaemr.cytology.labResults.cellCountNotOrdered" :
				"rwandaemr.cytology.labResults.noTestsOrdered";

		String id = "cytology-lab-results-" + results;
		StringBuilder html = new StringBuilder(CytologyLabResultsHtml.STYLE);
		html.append("<div id=\"").append(id).append("\" class=\"cytology-lab-results\">");
		html.append("<div class=\"cyto-lab-source cyto-lab-none\">")
				.append(message("rwandaemr.cytology.labResults.source")).append("</div>");
		if (cases.isEmpty()) {
			html.append("<div class=\"cyto-lab-none\">").append(message("rwandaemr.cytology.labResults.noCase")).append("</div>");
		}
		for (PathologyCase pathologyCase : cases) {
			Encounter request = Context.getEncounterService().getEncounter(pathologyCase.getEncounterId());
			List<LabTestResult> tests = CELL_COUNT.equals(results) ? labResults.getCellCount(request) :
					labResults.getMicrobiologyAndBiochemistry(request);
			html.append("<div class=\"cyto-lab-request\" data-request=\"").append(pathologyCase.getEncounterId()).append("\"")
					.append(linkedCase == null ? " style=\"display: none\"" : "").append(">")
					.append(CytologyLabResultsHtml.render(tests, noTests)).append("</div>");
		}
		if (linkedCase == null && !cases.isEmpty()) {
			// A new report shows the results of the case chosen in its pathologyCase tag (see pathologyCase.js)
			html.append("<div class=\"cyto-lab-choose cyto-lab-none\">")
					.append(message("rwandaemr.cytology.labResults.chooseCase")).append("</div>");
			html.append("<script type=\"text/javascript\">jQuery(function() {")
					.append("var config = jQuery('#pathology-case-config');")
					.append("var select = config.length ? jQuery('select[name=\"' + JSON.parse(config.text()).fieldName + '\"]') : jQuery();")
					.append("var box = jQuery('#").append(id).append("');")
					.append("var show = function() {")
					.append("  box.find('.cyto-lab-request').hide();")
					.append("  var shown = select.val() ? box.find('.cyto-lab-request[data-request=\"' + select.val() + '\"]').show() : jQuery();")
					.append("  box.find('.cyto-lab-choose').toggle(shown.length === 0);")
					.append("};")
					.append("select.change(show); show(); setTimeout(show, 0);")
					.append("});</script>");
		}
		return html.append("</div>").toString();
	}

	private String message(String code) {
		return org.apache.commons.lang3.StringEscapeUtils.escapeHtml4(Context.getMessageSourceService().getMessage(code));
	}
}
