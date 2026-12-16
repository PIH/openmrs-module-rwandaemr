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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.lang3.StringUtils;
import org.openmrs.api.context.Context;
import org.openmrs.api.impl.BaseOpenmrsService;
import org.openmrs.module.rwandaemr.integration.IntegrationResponse;
import org.openmrs.module.rwandaemr.integration.insurance.InsuranceEligibilityProvider.ApprovalLine;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MMI keeps one approval per reception, and a later request for the same reception changes it. So every MMI request
 * carries all the procedures the reception's approval holds: asking for a new procedure adds it to them. Asking again
 * for one already there adds to its quantity when the request comes from a form or an order (more of the procedure was
 * done), and replaces its quantity when it is changed on the approvals page. When MMI refuses a line nothing is saved
 * on its side, so the lines already held are left as they are.
 */
public class RhipApprovalRequestServiceImpl extends BaseOpenmrsService implements RhipApprovalRequestService {

	private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

	/** Statuses of lines MMI no longer holds on its approval */
	static final List<String> INACTIVE_STATUSES = Arrays.asList(RhipApprovalRequestLogEntry.STATUS_FAILED,
			RhipApprovalRequestLogEntry.STATUS_REJECTED);

	/** Statuses, including MMI's own words, of lines still waiting for a decision */
	static final List<String> PENDING_STATUSES = Arrays.asList(RhipApprovalRequestLogEntry.STATUS_PENDING, "CREATED",
			"EDITED", "UPDATED", "REQUESTED");

	private InsuranceEligibilityProvider provider;

	private RhipInsuranceDao dao;

	private RhipApprovalRequestService self;

	public void setProvider(InsuranceEligibilityProvider provider) {
		this.provider = provider;
	}

	public void setDao(RhipInsuranceDao dao) {
		this.dao = dao;
	}

	/**
	 * The transactional service, used to read and save around the call to RHIP; set in tests, otherwise looked up
	 */
	void setSelf(RhipApprovalRequestService self) {
		this.self = self;
	}

	private RhipApprovalRequestService self() {
		return self != null ? self : Context.getService(RhipApprovalRequestService.class);
	}

	@Override
	public Result submit(RhipApprovalRequestLogEntry line) {
		return submitAll(Collections.singletonList(line), false);
	}

	@Override
	public Result submitAll(List<RhipApprovalRequestLogEntry> requested, boolean additional) {
		if (requested == null || requested.isEmpty()) {
			return Result.failure("No procedure to request approval for.");
		}
		RhipApprovalRequestLogEntry first = requested.get(0);
		List<Planned> plan = new ArrayList<Planned>();
		if (first.isMmi()) {
			for (RhipApprovalRequestLogEntry held : self().getActiveByVisitReference(first.getVisitReferenceNumber())) {
				plan.add(new Planned(held, held.getRequestedQuantity(), Kind.HELD));
			}
		}
		for (RhipApprovalRequestLogEntry line : requested) {
			BigDecimal quantity = wholeQuantity(line.getRequestedQuantity());
			line.setRequestedQuantity(quantity);
			Planned same = first.isMmi() ? findByCode(plan, line.getProductCode()) : null;
			if (same == null) {
				plan.add(new Planned(line, quantity, Kind.NEW));
			}
			else if (same.kind == Kind.NEW) {
				// The same procedure twice in one request: ask for the larger quantity
				same.quantity = same.quantity.max(quantity);
			}
			else {
				// Asking again for a procedure already on the approval adds to its quantity, or replaces it
				same.quantity = additional ? same.quantity.add(quantity) : quantity;
				same.kind = Kind.EDIT;
			}
		}
		return send(first, plan);
	}

	@Override
	public Result resend(Integer approvalRequestId) {
		RhipApprovalRequestLogEntry entry = self().getApprovalRequest(approvalRequestId);
		if (entry == null) {
			return Result.failure("Approval request was not found.");
		}
		List<Planned> plan = new ArrayList<Planned>();
		if (!entry.isMmi()) {
			if (!isFailed(entry)) {
				return Result.failure("Only failed approval requests can be sent again.");
			}
			plan.add(new Planned(entry, entry.getRequestedQuantity(), Kind.RETRY));
			return send(entry, plan);
		}
		if (StringUtils.isBlank(entry.getVisitReferenceNumber())) {
			entry.setVisitReferenceNumber(visitReferenceOf(entry));
		}
		if (StringUtils.isBlank(entry.getVisitReferenceNumber())) {
			return Result.failure("This approval request has no MMI reception number.");
		}
		for (RhipApprovalRequestLogEntry held : self().getActiveByVisitReference(entry.getVisitReferenceNumber())) {
			Kind kind = held.getId() != null && held.getId().equals(entry.getId()) ? Kind.RETRY : Kind.HELD;
			plan.add(new Planned(held, held.getRequestedQuantity(), kind));
		}
		if (findById(plan, entry.getId()) == null) {
			if (findByCode(plan, entry.getProductCode()) != null) {
				return Result.failure(entry.getProductCode() + " is already on this reception's MMI approval.");
			}
			plan.add(new Planned(entry, entry.getRequestedQuantity(), Kind.RETRY));
		}
		return send(entry, plan);
	}

	/**
	 * Calls RHIP, then records its answer on the lines in one transaction.
	 *
	 * @param context the line giving the insurance, reception, practitioner and note of the request
	 * @param plan every line to send. New lines are saved whatever RHIP answers (as failed when it refuses), a retried
	 * line is updated, and lines MMI already holds are only changed when RHIP accepts the request, since nothing is
	 * saved on MMI's side when it refuses one.
	 */
	private Result send(RhipApprovalRequestLogEntry context, List<Planned> plan) {
		List<ApprovalLine> approvalLines = new ArrayList<ApprovalLine>();
		Set<String> diagnosisIds = new LinkedHashSet<String>();
		boolean edited = false;
		for (Planned planned : plan) {
			approvalLines.add(new ApprovalLine(planned.entry.getProductCode(), planned.quantity));
			diagnosisIds.addAll(splitDiagnosisIds(planned.entry.getDiagnosisIds()));
			edited = edited || planned.kind == Kind.EDIT;
		}
		Map<String, Object> payload = provider.buildApprovalRequestPayload(context.getInsuranceType(),
				context.getFacilityFosaId(), context.getPatientIdentifier(), context.getVisitReferenceNumber(),
				context.getPractitionerLicenseNumber(), new ArrayList<String>(diagnosisIds),
				context.getClinicalKnowledge(), approvalLines);
		IntegrationResponse response = provider.requestApproval(payload);
		JsonNode root = response == null || !(response.getResponseEntity() instanceof JsonNode)
				? null : (JsonNode) response.getResponseEntity();
		boolean success = isSuccess(root, response);
		String approvalCode = RhipApprovalDecision.text(root == null ? null : root.get("data"), "approvalCode");
		String message = RhipApprovalDecision.describeRequestAnswer(root, response == null ? null : response.getErrorMessage());
		String requestPayload = toJson(payload);
		String responsePayload = toJson(root);
		Integer responseCode = response == null ? null : response.getResponseCode();
		Date now = new Date();
		List<RhipApprovalRequestLogEntry> toSave = new ArrayList<RhipApprovalRequestLogEntry>();

		if (!success) {
			String failure = StringUtils.defaultIfBlank(message, "RHIP approval request failed.");
			for (Planned planned : plan) {
				RhipApprovalRequestLogEntry entry = planned.entry;
				if (planned.kind == Kind.NEW || (planned.kind == Kind.RETRY && isFailed(entry))) {
					entry.setApprovalStatus(RhipApprovalRequestLogEntry.STATUS_FAILED);
					recordRequest(entry, entry.getRequestedQuantity(), failure, requestPayload, responsePayload,
							responseCode, now);
					toSave.add(entry);
				}
			}
			self().saveApprovalRequests(toSave);
			return Result.failure(failure);
		}

		for (Planned planned : plan) {
			RhipApprovalRequestLogEntry entry = planned.entry;
			boolean changed = planned.kind != Kind.HELD || isFailed(entry);
			entry.setApprovalStatus(changed ? RhipApprovalRequestLogEntry.STATUS_PENDING
					: StringUtils.defaultIfBlank(RhipApprovalDecision.normalizeStatus(entry.getApprovalStatus()),
					RhipApprovalRequestLogEntry.STATUS_PENDING));
			entry.setApprovalCode(StringUtils.defaultIfBlank(approvalCode, entry.getApprovalCode()));
			entry.setVisitReferenceNumber(StringUtils.defaultIfBlank(entry.getVisitReferenceNumber(),
					context.getVisitReferenceNumber()));
			recordRequest(entry, planned.quantity, message, requestPayload, responsePayload, responseCode, now);
			toSave.add(entry);
		}
		self().saveApprovalRequests(toSave);
		return Result.success(approvalCode, message, edited);
	}

	/**
	 * Records what was sent to RHIP for a line and what came back; status checks start again from now
	 */
	private void recordRequest(RhipApprovalRequestLogEntry entry, BigDecimal quantity, String message,
	                           String requestPayload, String responsePayload, Integer responseCode, Date now) {
		entry.setRequestedQuantity(quantity);
		entry.setMessage(message);
		entry.setRequestPayload(requestPayload);
		entry.setResponsePayload(responsePayload);
		entry.setResponseCode(responseCode);
		entry.setDateRequested(now);
		entry.setAutomaticStatusCheckCount(0);
		entry.setLastStatusCheck(null);
	}

	@Override
	public RhipApprovalRequestLogEntry getApprovalRequest(Integer approvalRequestId) {
		return dao.getApprovalRequest(approvalRequestId);
	}

	@Override
	public List<RhipApprovalRequestLogEntry> getRecentApprovalRequests(Integer patientId, int limit) {
		return dao.getRecentApprovalRequests(patientId, limit <= 0 ? 50 : limit);
	}

	@Override
	public List<RhipApprovalRequestLogEntry> getActiveByVisitReference(String visitReferenceNumber) {
		return dao.getApprovalRequestsByVisitReference(visitReferenceNumber, INACTIVE_STATUSES);
	}

	@Override
	public List<RhipApprovalRequestLogEntry> getByApprovalCode(String approvalCode) {
		return dao.getApprovalRequestsByApprovalCode(approvalCode);
	}

	@Override
	public List<RhipApprovalRequestLogEntry> getPendingApprovalsRequestedSince(Date since, int limit) {
		List<RhipApprovalRequestLogEntry> ret = new ArrayList<RhipApprovalRequestLogEntry>();
		Set<String> seenCodes = new HashSet<String>();
		for (RhipApprovalRequestLogEntry entry : dao.getApprovalRequestsToCheck(PENDING_STATUSES, since, 500)) {
			if (seenCodes.add(entry.getApprovalCode())) {
				ret.add(entry);
				if (limit > 0 && ret.size() >= limit) {
					break;
				}
			}
		}
		return ret;
	}

	@Override
	public List<RhipApprovalRequestLogEntry> saveApprovalRequests(List<RhipApprovalRequestLogEntry> lines) {
		for (RhipApprovalRequestLogEntry line : lines) {
			if (line.getDateRequested() == null) {
				line.setDateRequested(new Date());
			}
			dao.saveApprovalRequest(line);
		}
		return lines;
	}

	@Override
	public RhipApprovalRequestLogEntry voidApprovalRequest(RhipApprovalRequestLogEntry line, String reason) {
		line.setVoided(true);
		line.setVoidReason(StringUtils.defaultIfBlank(reason, "Deleted from the RHIP approvals page"));
		line.setVoidedBy(Context.getAuthenticatedUser());
		line.setDateVoided(new Date());
		return dao.saveApprovalRequest(line);
	}

	private boolean isFailed(RhipApprovalRequestLogEntry entry) {
		return RhipApprovalRequestLogEntry.STATUS_FAILED.equalsIgnoreCase(StringUtils.trimToEmpty(entry.getApprovalStatus()));
	}

	private enum Kind {
		/** A procedure not yet on the approval */
		NEW,
		/** A procedure on the approval whose quantity changes */
		EDIT,
		/** A procedure on the approval, sent again unchanged so MMI keeps it */
		HELD,
		/** A line sent again from the approvals page */
		RETRY
	}

	private static class Planned {

		private final RhipApprovalRequestLogEntry entry;

		private BigDecimal quantity;

		private Kind kind;

		private Planned(RhipApprovalRequestLogEntry entry, BigDecimal quantity, Kind kind) {
			this.entry = entry;
			this.quantity = quantity;
			this.kind = kind;
		}
	}

	/**
	 * @return the MMI reception of a line, also for lines saved before the reception had its own column
	 */
	static String visitReferenceOf(RhipApprovalRequestLogEntry entry) {
		if (entry == null) {
			return null;
		}
		if (StringUtils.isNotBlank(entry.getVisitReferenceNumber())) {
			return entry.getVisitReferenceNumber().trim();
		}
		try {
			JsonNode payload = StringUtils.isBlank(entry.getRequestPayload()) ? null
					: OBJECT_MAPPER.readTree(entry.getRequestPayload());
			return StringUtils.defaultIfBlank(RhipApprovalDecision.text(payload, "visitReferenceNumber"),
					RhipApprovalDecision.text(payload, "receptionNumber"));
		}
		catch (Exception e) {
			return null;
		}
	}

	static BigDecimal wholeQuantity(BigDecimal quantity) {
		return new BigDecimal(ApprovalLine.toWholeQuantity(quantity));
	}

	static List<String> splitDiagnosisIds(String diagnosisIds) {
		List<String> ret = new ArrayList<String>();
		if (StringUtils.isBlank(diagnosisIds)) {
			return ret;
		}
		for (String value : diagnosisIds.split("[,;\\n\\r]+")) {
			if (StringUtils.isNotBlank(value)) {
				ret.add(value.trim());
			}
		}
		return ret;
	}

	private Planned findByCode(List<Planned> plan, String code) {
		for (Planned planned : plan) {
			String lineCode = planned.entry.getProductCode();
			if (lineCode != null && code != null && lineCode.trim().equalsIgnoreCase(code.trim())) {
				return planned;
			}
		}
		return null;
	}

	private Planned findById(List<Planned> plan, Integer id) {
		for (Planned planned : plan) {
			if (planned.entry.getId() != null && planned.entry.getId().equals(id)) {
				return planned;
			}
		}
		return null;
	}

	private boolean isSuccess(JsonNode root, IntegrationResponse response) {
		if (root != null && root.has("success")) {
			return root.get("success").asBoolean(false);
		}
		Integer code = response == null ? null : response.getResponseCode();
		return code != null && code >= 200 && code < 300 && StringUtils.isBlank(response.getErrorMessage());
	}

	private String toJson(Object value) {
		try {
			return value == null ? null : OBJECT_MAPPER.writeValueAsString(value);
		}
		catch (Exception e) {
			return null;
		}
	}
}
