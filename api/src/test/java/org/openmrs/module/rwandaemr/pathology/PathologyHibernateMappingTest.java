package org.openmrs.module.rwandaemr.pathology;

import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

public class PathologyHibernateMappingTest {

	@Test
	public void shouldLoadPathologyHibernateMappings() {
		Configuration configuration = new Configuration();
		configuration.addResource("Pathology.hbm.xml");
		assertDoesNotThrow(configuration::buildMappings);
	}
}
