package org.openmrs.module.rwandaemr.pathology;

import org.junit.jupiter.api.Test;
import org.openmrs.Concept;
import org.openmrs.ConceptName;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.ConceptNameType;

import java.util.Locale;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PathologyConfigTest {

	@Test
	public void shouldSendNoSmsForACytologyResult() {
		AdministrationService administrationService = mock(AdministrationService.class);
		PathologyConfig config = new PathologyConfig(administrationService, null, null, null);
		when(administrationService.getGlobalProperty(PathologyConfig.GP_RESULT_SMS_TEMPLATE)).thenReturn("Pathology result");

		assertThat(config.getResultSmsTemplate(PathologyCaseKind.CYTOLOGY), nullValue());
		assertThat(config.getResultSmsTemplate(PathologyCaseKind.PATHOLOGY), equalTo("Pathology result"));
	}

	@Test
	public void shouldShowAConceptNamedWithAPrefixByItsShortName() {
		assertThat(PathologyConfig.getShortNameOfPrefixedConcept(concept("Cyto_Adequate", "Adequate")), equalTo("Adequate"));
		assertThat(PathologyConfig.getShortNameOfPrefixedConcept(concept("CEREBROSPINAL FLUID", "CSF")), nullValue());
		assertThat(PathologyConfig.getShortNameOfPrefixedConcept(concept("Cyto_Malignancy", null)), nullValue());
		assertThat(PathologyConfig.getShortNameOfPrefixedConcept(null), nullValue());
	}

	private Concept concept(String fullySpecifiedName, String shortName) {
		Concept concept = new Concept();
		concept.addName(new ConceptName(fullySpecifiedName, Locale.ENGLISH));
		if (shortName != null) {
			ConceptName name = new ConceptName(shortName, Locale.ENGLISH);
			name.setConceptNameType(ConceptNameType.SHORT);
			concept.addName(name);
		}
		return concept;
	}
}
