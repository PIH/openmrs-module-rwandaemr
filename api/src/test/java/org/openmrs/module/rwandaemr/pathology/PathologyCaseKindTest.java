package org.openmrs.module.rwandaemr.pathology;

import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;

public class PathologyCaseKindTest {

	@Test
	public void shouldTakeACytologyCaseFromReceivedToUnderReviewToSignedOut() {
		PathologyCaseKind cytology = PathologyCaseKind.CYTOLOGY;
		assertThat(cytology.getNextStatuses(PathologyStatus.ORDERED), contains(PathologyStatus.RECEIVED, PathologyStatus.REJECTED));
		assertThat(cytology.getNextStatuses(PathologyStatus.RECEIVED),
				contains(PathologyStatus.SENT_FOR_REVIEW, PathologyStatus.REJECTED));
		assertThat(cytology.getNextStatuses(PathologyStatus.SENT_FOR_REVIEW), contains(PathologyStatus.SIGNED_OUT));
		assertThat(cytology.getNextStatuses(PathologyStatus.SIGNED_OUT), empty());
		assertThat(cytology.getNextStatuses(PathologyStatus.REJECTED), empty());
		assertThat(cytology.canMove(PathologyStatus.RECEIVED, PathologyStatus.GROSSED), equalTo(false));
		assertThat(cytology.canMove(PathologyStatus.RECEIVED, PathologyStatus.SIGNED_OUT), equalTo(false));
	}

	@Test
	public void shouldKeepThePathologyStepsForPathologyCases() {
		for (PathologyStatus status : PathologyStatus.values()) {
			assertThat(PathologyCaseKind.PATHOLOGY.getNextStatuses(status), equalTo(status.getNextStatuses()));
			assertThat(PathologyCaseKind.PATHOLOGY.getStatusLabel(status), equalTo(status.getLabel()));
		}
	}

	@Test
	public void shouldListTheCytologyStatusesWithTheNamesOfTheLab() {
		assertThat(PathologyCaseKind.CYTOLOGY.getStatuses(), contains(PathologyStatus.ORDERED, PathologyStatus.RECEIVED,
				PathologyStatus.SENT_FOR_REVIEW, PathologyStatus.SIGNED_OUT, PathologyStatus.REJECTED));
		assertThat(PathologyCaseKind.CYTOLOGY.getStatusLabel(PathologyStatus.SENT_FOR_REVIEW), equalTo("Under review"));
		assertThat(PathologyCaseKind.CYTOLOGY.getStatusLabel(PathologyStatus.RECEIVED), equalTo("Received"));
	}

	@Test
	public void shouldFindTheKindByNameAndElseBePathology() {
		assertThat(PathologyCaseKind.fromName("cytology"), equalTo(PathologyCaseKind.CYTOLOGY));
		assertThat(PathologyCaseKind.fromName(" CYTOLOGY "), equalTo(PathologyCaseKind.CYTOLOGY));
		assertThat(PathologyCaseKind.fromName(null), equalTo(PathologyCaseKind.PATHOLOGY));
		assertThat(PathologyCaseKind.fromName("other"), equalTo(PathologyCaseKind.PATHOLOGY));
	}

	@Test
	public void shouldReadTheCytologySettingsUnderKeysStartingWithCytology() {
		assertThat(PathologyConfig.getKey(PathologyCaseKind.CYTOLOGY, PathologyConfig.KEY_REPORT_FORM),
				equalTo("cytology.reportForm.uuid"));
		assertThat(PathologyConfig.getKey(PathologyCaseKind.CYTOLOGY, PathologyConfig.KEY_SPECIMEN),
				equalTo("cytology.request.specimen.concept"));
		assertThat(PathologyConfig.getKey(PathologyCaseKind.PATHOLOGY, PathologyConfig.KEY_REPORT_FORM),
				equalTo("pathology.reportForm.uuid"));
	}
}
