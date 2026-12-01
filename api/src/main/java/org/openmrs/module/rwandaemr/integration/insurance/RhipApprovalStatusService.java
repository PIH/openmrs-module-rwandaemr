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
import org.openmrs.annotation.Authorized;
import org.openmrs.api.OpenmrsService;

/**
 * Follows MMI's decisions on approval requests (RHIP Unified Insurance Integration Guide: MMI, section 7.3). One
 * /approval/status call covers an approval, and MMI's decision is recorded on each of its lines.
 * <p>
 * RHIP is called outside any transaction, and its answer is recorded on all the approval's lines in one transaction.
 */
public interface RhipApprovalStatusService extends OpenmrsService {

	/** How long after an approval was last requested its status is checked automatically */
	int STATUS_CHECK_HOURS = 72;

	@Authorized(RhipApprovalPrivileges.CHECK_STATUS)
	ApprovalStatusUpdate updateApprovalStatus(RhipApprovalRequestLogEntry entry);

	/**
	 * Asks RHIP for MMI's decision on the entry's approval and records it on every line of that approval. A failed
	 * check never changes a line's status.
	 *
	 * @param automaticCheck true for the scheduled checks, which are counted
	 */
	@Authorized(RhipApprovalPrivileges.CHECK_STATUS)
	ApprovalStatusUpdate updateApprovalStatus(RhipApprovalRequestLogEntry entry, boolean automaticCheck);

	/**
	 * Checks the approvals still waiting for a decision that are due for a check
	 *
	 * @return how many approvals were checked
	 */
	@Authorized(RhipApprovalPrivileges.CHECK_STATUS)
	int updatePendingApprovalStatuses(int limit);

	class ApprovalStatusUpdate {

		private final String oldStatus;

		private final String newStatus;

		private final String message;

		public ApprovalStatusUpdate(String oldStatus, String newStatus, String message) {
			this.oldStatus = StringUtils.defaultIfBlank(oldStatus, RhipApprovalRequestLogEntry.STATUS_PENDING);
			this.newStatus = StringUtils.defaultIfBlank(newStatus, RhipApprovalRequestLogEntry.STATUS_PENDING);
			this.message = message;
		}

		public String getOldStatus() {
			return oldStatus;
		}

		public String getNewStatus() {
			return newStatus;
		}

		public String getMessage() {
			return message;
		}

		public boolean isChanged() {
			return !StringUtils.equalsIgnoreCase(oldStatus, newStatus);
		}
	}
}
