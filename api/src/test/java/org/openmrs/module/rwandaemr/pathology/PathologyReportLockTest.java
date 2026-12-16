package org.openmrs.module.rwandaemr.pathology;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Encounter;
import org.openmrs.Form;
import org.openmrs.Obs;
import org.openmrs.api.APIException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PathologyReportLockTest {

	private PathologyCaseRepository repository;
	private PathologyConfig config;
	private boolean pathologist;
	private PathologyReportLock lock;
	private Encounter report;
	private PathologyCase pathologyCase;

	@BeforeEach
	public void setUp() {
		repository = mock(PathologyCaseRepository.class);
		config = mock(PathologyConfig.class);
		when(config.getReportFormUuid(PathologyCaseKind.PATHOLOGY)).thenReturn("report-form");
		when(config.getReportFormUuid(PathologyCaseKind.CYTOLOGY)).thenReturn("cytology-report-form");
		lock = new PathologyReportLock(repository, config) {
			@Override
			protected boolean canChangeSignedOutReports() {
				return pathologist;
			}
		};
		Form form = new Form();
		form.setUuid("report-form");
		report = new Encounter(20);
		report.setForm(form);
		pathologyCase = new PathologyCase();
		pathologyCase.setStatus(PathologyStatus.PROCESSED);
		when(repository.getCaseByReport(20)).thenReturn(pathologyCase);
	}

	@Test
	public void shouldLetAReportBeChangedUntilItIsSignedOut() {
		assertDoesNotThrow(() -> lock.checkNotLocked(report));
	}

	@Test
	public void shouldOnlyLetAPathologistChangeASignedOutReportOrItsObs() {
		pathologyCase.setStatus(PathologyStatus.SIGNED_OUT);
		Obs obs = new Obs();
		obs.setEncounter(report);

		assertThrows(APIException.class, () -> lock.checkNotLocked(report));
		assertThrows(APIException.class, () -> lock.checkNotLocked(obs));
		pathologist = true;
		assertDoesNotThrow(() -> lock.checkNotLocked(report));
	}

	@Test
	public void shouldLockASignedOutCytologyReportToo() {
		pathologyCase.setKind(PathologyCaseKind.CYTOLOGY);
		pathologyCase.setStatus(PathologyStatus.SIGNED_OUT);
		report.getForm().setUuid("cytology-report-form");

		assertThrows(APIException.class, () -> lock.checkNotLocked(report));
	}

	@Test
	public void shouldNotLookUpEncountersOfOtherForms() {
		pathologyCase.setStatus(PathologyStatus.SIGNED_OUT);
		Encounter other = new Encounter(20);

		assertDoesNotThrow(() -> lock.checkNotLocked(other));
	}
}
