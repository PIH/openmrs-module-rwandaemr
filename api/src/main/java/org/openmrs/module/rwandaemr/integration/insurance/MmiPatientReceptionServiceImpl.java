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

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.time.DateUtils;
import org.openmrs.api.impl.BaseOpenmrsService;

import java.util.Calendar;
import java.util.Date;
import java.util.List;

public class MmiPatientReceptionServiceImpl extends BaseOpenmrsService implements MmiPatientReceptionService {

	private RhipInsuranceDao dao;

	public void setDao(RhipInsuranceDao dao) {
		this.dao = dao;
	}

	@Override
	public boolean hasSuccessfulReceptionForVisit(Integer visitId) {
		return visitId != null && !dao.getSuccessfulReceptions(visitId, null, null, null, null, 1).isEmpty();
	}

	@Override
	public String getLatestSuccessfulReceptionNumberForInsuranceCard(String insuranceCardNo) {
		if (StringUtils.isBlank(insuranceCardNo)) {
			return null;
		}
		return receptionNumber(dao.getSuccessfulReceptions(null, null, insuranceCardNo, null, null, 1));
	}

	@Override
	public String getSuccessfulReceptionNumberForInsuranceCardOnDate(String insuranceCardNo, Date date) {
		if (StringUtils.isBlank(insuranceCardNo) || date == null) {
			return null;
		}
		Date startOfDay = DateUtils.truncate(date, Calendar.DATE);
		return receptionNumber(dao.getSuccessfulReceptions(null, null, insuranceCardNo, startOfDay,
				DateUtils.addDays(startOfDay, 1), 1));
	}

	@Override
	public MmiPatientReceptionLogEntry getSuccessfulReception(String receptionNumber) {
		if (StringUtils.isBlank(receptionNumber)) {
			return null;
		}
		List<MmiPatientReceptionLogEntry> found = dao.getSuccessfulReceptions(null, receptionNumber, null, null, null, 1);
		return found.isEmpty() ? null : found.get(0);
	}

	@Override
	public int updatePatientType(String receptionNumber, String patientType) {
		if (StringUtils.isBlank(receptionNumber)) {
			return 0;
		}
		List<MmiPatientReceptionLogEntry> receptions = dao.getSuccessfulReceptions(null, receptionNumber, null, null, null, 0);
		for (MmiPatientReceptionLogEntry reception : receptions) {
			reception.setPatientType(patientType);
			dao.saveReception(reception);
		}
		return receptions.size();
	}

	@Override
	public MmiPatientReceptionLogEntry saveReceptionLog(MmiPatientReceptionLogEntry entry) {
		if (entry.getPrescriptionRequired() == null) {
			entry.setPrescriptionRequired(false);
		}
		return dao.saveReception(entry);
	}

	private String receptionNumber(List<MmiPatientReceptionLogEntry> receptions) {
		return receptions.isEmpty() ? null : receptions.get(0).getReceptionNumber();
	}
}
