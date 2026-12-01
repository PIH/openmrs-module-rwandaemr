package org.openmrs.module.rwandaemr.integration.insurance;

import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

public class RhipInsuranceHibernateMappingTest {

	@Test
	public void shouldLoadRhipInsuranceHibernateMappings() {
		Configuration configuration = new Configuration();
		configuration.addResource("RhipInsurance.hbm.xml");
		assertDoesNotThrow(configuration::buildMappings);
	}
}
