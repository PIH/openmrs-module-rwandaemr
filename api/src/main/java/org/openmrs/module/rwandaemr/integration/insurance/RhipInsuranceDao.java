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

import java.util.Collection;
import java.util.Date;
import java.util.List;

/**
 * Database access for the RHIP insurance integration logs. Voided rows are never returned.
 */
public interface RhipInsuranceDao {

	RhipApprovalRequestLogEntry getApprovalRequest(Integer id);

	RhipApprovalRequestLogEntry saveApprovalRequest(RhipApprovalRequestLogEntry entry);

	/**
	 * @return the most recent lines, of one patient when patientId is given
	 */
	List<RhipApprovalRequestLogEntry> getRecentApprovalRequests(Integer patientId, int limit);

	/**
	 * @return the lines of an MMI reception's approval whose status is not one of the given ones, oldest first
	 */
	List<RhipApprovalRequestLogEntry> getApprovalRequestsByVisitReference(String visitReferenceNumber,
	                                                                      Collection<String> excludedStatuses);

	/**
	 * @return the lines with this approval code, oldest first
	 */
	List<RhipApprovalRequestLogEntry> getApprovalRequestsByApprovalCode(String approvalCode);

	/**
	 * @return the lines with an approval code and one of the given statuses, last requested on or after the given
	 * date, the least recently checked first
	 */
	List<RhipApprovalRequestLogEntry> getApprovalRequestsToCheck(Collection<String> statuses, Date requestedSince,
	                                                             int limit);

	MmiPatientReceptionLogEntry saveReception(MmiPatientReceptionLogEntry entry);

	/**
	 * @return the successful receptions matching all the given criteria (each may be null), the latest first
	 */
	List<MmiPatientReceptionLogEntry> getSuccessfulReceptions(Integer visitId, String receptionNumber,
	                                                         String insuranceCardNo, Date createdFrom, Date createdBefore,
	                                                         int limit);
}
