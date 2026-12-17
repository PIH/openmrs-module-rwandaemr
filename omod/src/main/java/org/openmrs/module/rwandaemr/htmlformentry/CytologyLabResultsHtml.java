package org.openmrs.module.rwandaemr.htmlformentry;

import org.apache.commons.lang3.StringEscapeUtils;
import org.apache.commons.lang3.StringUtils;
import org.openmrs.Concept;
import org.openmrs.api.context.Context;
import org.openmrs.module.rwandaemr.labs.BacteriologyConfig;
import org.openmrs.module.rwandaemr.labs.BacteriologyService;
import org.openmrs.module.rwandaemr.pathology.CytologyLabResults;
import org.openmrs.module.rwandaemr.pathology.LabTestResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shows the results of the lab tests ordered with a cytology request (see {@link CytologyLabResults}) on the cytology
 * report form and on the printed report: a block per test with a line per result, and for a bacteriology exam the
 * table of the antimicrobial susceptibility, an antibiotic per row and an organism per column, as on the bacteriology
 * results page.
 */
public class CytologyLabResultsHtml {

	public static final String STYLE = "<style>"
			+ ".cyto-lab-test { margin: 4px 0 10px; }"
			+ ".cyto-lab-name { font-weight: bold; }"
			+ ".cyto-lab-status { font-weight: normal; font-style: italic; color: #607d8b; margin-left: 8px; }"
			+ "table.cyto-lab-lines { border-collapse: collapse; width: 100%; margin-top: 2px; }"
			+ "table.cyto-lab-lines td { border-bottom: 1px solid #ddd; padding: 3px 6px; vertical-align: top; }"
			+ "table.cyto-lab-lines td.cyto-lab-label { width: 45%; }"
			+ "table.cyto-lab-lines td.cyto-lab-indented { padding-left: 22px; }"
			+ "table.cyto-lab-lines td.cyto-lab-heading { font-weight: bold; border-bottom: none; padding-top: 6px; }"
			+ ".cyto-lab-comment { color: #607d8b; font-size: 0.9em; }"
			+ ".cyto-lab-subtitle { font-weight: bold; margin: 8px 0 2px; }"
			+ "table.cyto-lab-susceptibility { border-collapse: collapse; margin: 2px 0; }"
			+ "table.cyto-lab-susceptibility th, table.cyto-lab-susceptibility td { border: 1px solid #ccc; padding: 2px 10px; }"
			+ "table.cyto-lab-susceptibility th { text-align: left; }"
			+ "table.cyto-lab-susceptibility th.cyto-lab-organism { font-style: italic; text-align: center; }"
			+ "table.cyto-lab-susceptibility td.cyto-lab-code { text-align: center; font-weight: bold; }"
			+ ".cyto-lab-code-S { color: #2e7d32; } .cyto-lab-code-I { color: #e65100; } .cyto-lab-code-R { color: #c62828; }"
			+ ".cyto-lab-legend { font-size: 0.85em; color: #555; }"
			+ ".cyto-lab-none { color: #607d8b; font-style: italic; }"
			+ "</style>";

	/**
	 * @return the tests with their results, or the message given if no test was ordered
	 */
	public static String render(List<LabTestResult> tests, String noTestsMessageCode) {
		StringBuilder html = new StringBuilder("<div class=\"cyto-lab\">");
		if (tests.isEmpty()) {
			html.append("<div class=\"cyto-lab-none\">").append(message(noTestsMessageCode)).append("</div>");
		}
		for (LabTestResult test : tests) {
			html.append("<div class=\"cyto-lab-test\"><div class=\"cyto-lab-name\">").append(escape(test.getTest()));
			String status = getStatus(test);
			if (status != null) {
				html.append("<span class=\"cyto-lab-status\">").append(status).append("</span>");
			}
			html.append("</div>");
			if (test.getStatus() == LabTestResult.Status.REPORTED) {
				appendLines(html, test);
				appendSusceptibility(html, test.getIsolates());
			}
			html.append("</div>");
		}
		return html.append("</div>").toString();
	}

	/**
	 * @return the status of the test as HTML, or null for a test with results
	 */
	private static String getStatus(LabTestResult test) {
		switch (test.getStatus()) {
			case PENDING:
				return message("rwandaemr.cytology.labResults.pending");
			case IN_PROGRESS:
				return message("rwandaemr.cytology.labResults.inProgress");
			case NOT_DONE:
				return message("rwandaemr.cytology.labResults.notDone")
						+ (test.getReason() == null ? "" : ": " + escape(test.getReason()));
			default:
				return test.getLines().isEmpty() && test.getIsolates().isEmpty() ?
						message("rwandaemr.cytology.labResults.noResults") : null;
		}
	}

	private static void appendLines(StringBuilder html, LabTestResult test) {
		if (test.getLines().isEmpty()) {
			return;
		}
		html.append("<table class=\"cyto-lab-lines\">");
		for (LabTestResult.Line line : test.getLines()) {
			if (line.isHeading()) {
				html.append("<tr><td class=\"cyto-lab-heading\" colspan=\"2\">").append(escape(line.getLabel())).append("</td></tr>");
				continue;
			}
			html.append("<tr><td class=\"cyto-lab-label").append(line.isIndented() ? " cyto-lab-indented" : "").append("\">")
					.append(escape(line.getLabel())).append("</td><td><strong>").append(escape(line.getValue()));
			if (line.getUnits() != null) {
				html.append(" ").append(escape(line.getUnits()));
			}
			html.append("</strong>");
			if (line.getComment() != null) {
				html.append(" <span class=\"cyto-lab-comment\">(").append(escape(line.getComment())).append(")</span>");
			}
			html.append("</td></tr>");
		}
		html.append("</table>");
	}

	private static void appendSusceptibility(StringBuilder html, List<BacteriologyService.Isolate> isolates) {
		if (isolates.isEmpty()) {
			return;
		}
		// The antibiotics tested on any organism, by name
		Map<String, Concept> antibiotics = new LinkedHashMap<String, Concept>();
		for (BacteriologyService.Isolate isolate : isolates) {
			for (BacteriologyService.Susceptibility susceptibility : isolate.getSusceptibilities()) {
				if (susceptibility.getAntibiotic() != null) {
					antibiotics.put(susceptibility.getAntibiotic().getUuid(), susceptibility.getAntibiotic());
				}
			}
		}
		List<Concept> sorted = new ArrayList<Concept>(antibiotics.values());
		sorted.sort((a, b) -> name(a).compareToIgnoreCase(name(b)));

		html.append("<div class=\"cyto-lab-subtitle\">").append(message("rwandaemr.cytology.labResults.susceptibility"))
				.append("</div><table class=\"cyto-lab-susceptibility\"><thead><tr><th>")
				.append(message("rwandaemr.bacteriology.antibiotic")).append("</th>");
		for (BacteriologyService.Isolate isolate : isolates) {
			html.append("<th class=\"cyto-lab-organism\">").append(escape(name(isolate.getOrganism()))).append("</th>");
		}
		html.append("</tr></thead><tbody>");
		for (Concept antibiotic : sorted) {
			html.append("<tr><td>").append(escape(name(antibiotic))).append("</td>");
			for (BacteriologyService.Isolate isolate : isolates) {
				String code = null;
				for (BacteriologyService.Susceptibility susceptibility : isolate.getSusceptibilities()) {
					if (antibiotic.equals(susceptibility.getAntibiotic())) {
						code = BacteriologyConfig.getInterpretationCode(susceptibility.getInterpretation());
					}
				}
				html.append("<td class=\"cyto-lab-code").append(code == null ? "" : " cyto-lab-code-" + code).append("\">")
						.append(code == null ? "" : code).append("</td>");
			}
			html.append("</tr>");
		}
		html.append("</tbody></table><div class=\"cyto-lab-legend\">")
				.append("<span class=\"cyto-lab-code-S\">S</span> ").append(message("rwandaemr.bacteriology.sensitive"))
				.append(" · <span class=\"cyto-lab-code-I\">I</span> ").append(message("rwandaemr.bacteriology.intermediate"))
				.append(" · <span class=\"cyto-lab-code-R\">R</span> ").append(message("rwandaemr.bacteriology.resistant"))
				.append("</div>");
	}

	private static String name(Concept concept) {
		return CytologyLabResults.getDisplayName(concept);
	}

	private static String message(String code) {
		return escape(Context.getMessageSourceService().getMessage(code));
	}

	private static String escape(String text) {
		return StringEscapeUtils.escapeHtml4(StringUtils.defaultString(text));
	}
}
