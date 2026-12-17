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

import org.openmrs.annotation.Authorized;
import org.openmrs.api.OpenmrsService;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;

/**
 * Approval requests sent to RHIP (RHIP Unified Insurance Integration Guide: MMI, section 7.2), one line per procedure.
 * <p>
 * Sending a request calls RHIP outside any transaction, then records RHIP's answer on all the lines it concerns in
 * one transaction, so the lines are recorded together or not at all.
 */
public interface RhipApprovalRequestService extends OpenmrsService {

	/**
	 * Requests approval for one procedure from the approvals page: a quantity entered for a procedure already on the
	 * reception's approval replaces the one there.
	 *
	 * @param line the procedure, with the patient, insurance, practitioner, note and, for MMI, the reception filled in
	 */
	@Authorized(RhipApprovalPrivileges.REQUEST)
	Result submit(RhipApprovalRequestLogEntry line);

	/**
	 * Requests approval for several procedures of one patient in one request, e.g. those ticked on a clinical form.
	 * All the lines share the insurance, reception, practitioner and note of the first one.
	 *
	 * For MMI, a procedure already waiting for MMI's decision on the reception is not sent again: the result says so.
	 *
	 * @param additional true when the request comes from a form or an order; kept for callers, it no longer changes
	 * what is sent since each MMI request is its own approval
	 */
	@Authorized(RhipApprovalPrivileges.REQUEST)
	Result submitAll(List<RhipApprovalRequestLogEntry> requested, boolean additional);

	/**
	 * Sends a request again: a failed line, or for MMI the whole approval of the line's reception
	 */
	@Authorized(RhipApprovalPrivileges.REQUEST)
	Result resend(Integer approvalRequestId);

	@Transactional(readOnly = true)
	RhipApprovalRequestLogEntry getApprovalRequest(Integer approvalRequestId);

	/**
	 * @return the most recent lines, of one patient when patientId is given, the latest first
	 */
	@Transactional(readOnly = true)
	@Authorized(RhipApprovalPrivileges.VIEW)
	List<RhipApprovalRequestLogEntry> getRecentApprovalRequests(Integer patientId, int limit);

	/**
	 * @return the lines of an MMI reception's approval that MMI holds (every line except failed and rejected ones),
	 * oldest first
	 */
	@Transactional(readOnly = true)
	List<RhipApprovalRequestLogEntry> getActiveByVisitReference(String visitReferenceNumber);

	/**
	 * @return the lines of an approval, oldest first
	 */
	@Transactional(readOnly = true)
	List<RhipApprovalRequestLogEntry> getByApprovalCode(String approvalCode);

	/**
	 * @return one line per approval code still waiting for a decision and requested on or after the given date, the
	 * least recently checked first
	 */
	@Transactional(readOnly = true)
	List<RhipApprovalRequestLogEntry> getPendingApprovalsRequestedSince(Date since, int limit);

	/**
	 * Saves lines together, in one transaction
	 */
	@Transactional
	List<RhipApprovalRequestLogEntry> saveApprovalRequests(List<RhipApprovalRequestLogEntry> lines);

	/**
	 * Removes a line from the approvals page; it stays in the database, voided
	 */
	@Transactional
	@Authorized(RhipApprovalPrivileges.REQUEST)
	RhipApprovalRequestLogEntry voidApprovalRequest(RhipApprovalRequestLogEntry line, String reason);

	class Result {

		private final boolean success;

		private final String approvalCode;

		private final String message;

		private final boolean edited;

		private Result(boolean success, String approvalCode, String message, boolean edited) {
			this.success = success;
			this.approvalCode = approvalCode;
			this.message = message;
			this.edited = edited;
		}

		public static Result success(String approvalCode, String message, boolean edited) {
			return new Result(true, approvalCode, message, edited);
		}

		public static Result failure(String message) {
			return new Result(false, null, message, false);
		}

		public boolean isSuccess() {
			return success;
		}

		public String getApprovalCode() {
			return approvalCode;
		}

		public String getMessage() {
			return message;
		}

		/**
		 * @return true when the request changed the quantity of a procedure already on the approval
		 */
		public boolean isEdited() {
			return edited;
		}
	}
}
