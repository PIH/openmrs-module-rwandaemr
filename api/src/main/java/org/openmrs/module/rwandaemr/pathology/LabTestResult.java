package org.openmrs.module.rwandaemr.pathology;

import org.openmrs.module.rwandaemr.labs.BacteriologyService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A lab test ordered with a cytology request and its results, as shown on the cytology report: see
 * {@link CytologyLabResults}
 */
public class LabTestResult {

	public enum Status {
		/**
		 * The lab has not entered the results yet
		 */
		PENDING,
		/**
		 * The lab has entered results that are not reported yet, such as results waiting to be validated
		 */
		IN_PROGRESS,
		/**
		 * The lab could not do the test
		 */
		NOT_DONE,
		/**
		 * The lab has reported the results
		 */
		REPORTED
	}

	private final String test;
	private final Status status;
	private String reason;
	private final List<Line> lines = new ArrayList<Line>();
	private List<BacteriologyService.Isolate> isolates = Collections.emptyList();

	public LabTestResult(String test, Status status) {
		this.test = test;
		this.status = status;
	}

	public String getTest() {
		return test;
	}

	public Status getStatus() {
		return status;
	}

	/**
	 * @return why the lab could not do the test, if it said
	 */
	public String getReason() {
		return reason;
	}

	public void setReason(String reason) {
		this.reason = reason;
	}

	/**
	 * @return a line per question with results, in the order of the test
	 */
	public List<Line> getLines() {
		return lines;
	}

	/**
	 * @return the organisms isolated with their antimicrobial susceptibility, for a bacteriology exam
	 */
	public List<BacteriologyService.Isolate> getIsolates() {
		return isolates;
	}

	public void setIsolates(List<BacteriologyService.Isolate> isolates) {
		this.isolates = isolates == null ? Collections.<BacteriologyService.Isolate>emptyList() : isolates;
	}

	/**
	 * A question of the test with its results, or the heading of a set of findings
	 */
	public static class Line {

		private final String label;
		private final String value;
		private final String units;
		private final String comment;
		private boolean heading;
		private boolean indented;

		public Line(String label, String value, String units, String comment) {
			this.label = label;
			this.value = value;
			this.units = units;
			this.comment = comment;
		}

		public String getLabel() {
			return label;
		}

		public String getValue() {
			return value;
		}

		public String getUnits() {
			return units;
		}

		public String getComment() {
			return comment;
		}

		public boolean isHeading() {
			return heading;
		}

		public void setHeading(boolean heading) {
			this.heading = heading;
		}

		/**
		 * @return true for a finding of a set of findings, shown under its heading
		 */
		public boolean isIndented() {
			return indented;
		}

		public void setIndented(boolean indented) {
			this.indented = indented;
		}
	}
}
