package org.openmrs.module.rwandaemr.pathology;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The kind of work a case is for the pathology lab.  Histopathology and cytopathology (with peripheral blood films) are
 * ordered with the same order type, and are told apart by their tests: the cytology tests are those of global property
 * rwandaemr.cytology.orderables.  Each kind has its own queue, accession numbers and steps.
 */
public enum PathologyCaseKind {

	/**
	 * Histopathology: the specimen is grossed and processed, may need additional stains or review, and is signed out
	 */
	PATHOLOGY("PT", "pathology"),

	/**
	 * Cytopathology and peripheral blood films: saving the report puts the case under review, and a pathologist signs it out
	 */
	CYTOLOGY("CT", "cytology");

	private final String accessionPrefix;
	private final String configPrefix;

	PathologyCaseKind(String accessionPrefix, String configPrefix) {
		this.accessionPrefix = accessionPrefix;
		this.configPrefix = configPrefix;
	}

	/**
	 * @return the letters accession numbers of this kind start with, such as CT in CT26-0001
	 */
	public String getAccessionPrefix() {
		return accessionPrefix;
	}

	/**
	 * @return the start of the configuration keys and global properties of this kind, such as cytology in
	 * cytology.reportForm.uuid
	 */
	public String getConfigPrefix() {
		return configPrefix;
	}

	/**
	 * @return the statuses a case of this kind can have, in the order of the lab's work
	 */
	public List<PathologyStatus> getStatuses() {
		if (this == CYTOLOGY) {
			return Arrays.asList(PathologyStatus.ORDERED, PathologyStatus.RECEIVED, PathologyStatus.SENT_FOR_REVIEW,
					PathologyStatus.SIGNED_OUT, PathologyStatus.REJECTED);
		}
		return Arrays.asList(PathologyStatus.values());
	}

	/**
	 * @return the statuses a case of this kind can move to from the given one.  A case never moves back.
	 */
	public List<PathologyStatus> getNextStatuses(PathologyStatus status) {
		if (this == PATHOLOGY) {
			return status.getNextStatuses();
		}
		switch (status) {
			case ORDERED:
				return Arrays.asList(PathologyStatus.RECEIVED, PathologyStatus.REJECTED);
			case RECEIVED:
				return Arrays.asList(PathologyStatus.SENT_FOR_REVIEW, PathologyStatus.REJECTED);
			case SENT_FOR_REVIEW:
				return Collections.singletonList(PathologyStatus.SIGNED_OUT);
			default:
				return Collections.emptyList();
		}
	}

	public boolean canMove(PathologyStatus from, PathologyStatus to) {
		return getNextStatuses(from).contains(to);
	}

	/**
	 * @return the name of the status for this kind: the lab calls a cytology case sent for review "Under review"
	 */
	public String getStatusLabel(PathologyStatus status) {
		if (this == CYTOLOGY && status == PathologyStatus.SENT_FOR_REVIEW) {
			return "Under review";
		}
		return status.getLabel();
	}

	/**
	 * @return the kind of the given name, or PATHOLOGY if it is blank or unknown
	 */
	public static PathologyCaseKind fromName(String name) {
		if (name != null) {
			for (PathologyCaseKind kind : values()) {
				if (kind.name().equalsIgnoreCase(name.trim())) {
					return kind;
				}
			}
		}
		return PATHOLOGY;
	}
}
