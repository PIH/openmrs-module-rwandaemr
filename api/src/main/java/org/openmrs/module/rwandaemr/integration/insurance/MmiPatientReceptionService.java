/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.rwandaemr.integration.insurance;

import org.openmrs.api.OpenmrsService;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

/**
 * The MMI receptions made through RHIP (mmi_patient_reception_log). Read by registration, insurance approval checks
 * and the approvals page, so no privilege is required beyond being logged in.
 */
public interface MmiPatientReceptionService extends OpenmrsService {

	@Transactional(readOnly = true)
	boolean hasSuccessfulReceptionForVisit(Integer visitId);

	@Transactional(readOnly = true)
	String getLatestSuccessfulReceptionNumberForInsuranceCard(String insuranceCardNo);

	@Transactional(readOnly = true)
	String getSuccessfulReceptionNumberForInsuranceCardOnDate(String insuranceCardNo, Date date);

	/**
	 * @return the latest successful reception with this MMI reception number, or null if this EMR never opened it
	 */
	@Transactional(readOnly = true)
	MmiPatientReceptionLogEntry getSuccessfulReception(String receptionNumber);

	/**
	 * Records the patient type MMI now uses for this reception, after /patient-reception/change-type succeeded
	 *
	 * @return how many reception log entries were changed
	 */
	@Transactional
	int updatePatientType(String receptionNumber, String patientType);

	@Transactional
	MmiPatientReceptionLogEntry saveReceptionLog(MmiPatientReceptionLogEntry entry);
}
