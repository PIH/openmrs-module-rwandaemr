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

import lombok.Getter;
import lombok.Setter;
import org.openmrs.BaseOpenmrsData;


/**
 * An MMI patient reception made through RHIP, or the attempt (mmi_patient_reception_log)
 */
@Getter
@Setter
public class MmiPatientReceptionLogEntry extends BaseOpenmrsData {

	public static final String STATUS_SUCCESS = "SUCCESS";

	private Integer id;

	private Integer patientId;
	private Integer visitId;
	private Integer encounterId;
	private Integer insurancePolicyId;
	private String insuranceName;
	private String insuranceCardNo;
	private String patientIdentifier;
	private String facilityFosaId;
	private String patientType;
	private Boolean prescriptionRequired;
	private String requestPayload;
	private String responsePayload;
	private Integer responseCode;
	private String status;
	private String receptionNumber;
	private String bpCode;
	private String receptionStatus;
	private String errorMessage;
}
