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

/**
 * Privileges for RHIP insurer approvals, defined in config.xml
 */
public final class RhipApprovalPrivileges {

	/** See the approvals page, and which procedures need approval on clinical forms and order pages */
	public static final String VIEW = "Billing RHIP Approval - View";

	/** Request approval, from the approvals page or by saving a form or order that needs it */
	public static final String REQUEST = "Billing RHIP Approval - Request";

	public static final String CHECK_STATUS = "Billing RHIP Approval - Check Status";

	private RhipApprovalPrivileges() {
	}
}
