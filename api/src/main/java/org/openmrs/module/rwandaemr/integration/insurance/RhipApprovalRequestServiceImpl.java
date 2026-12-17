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
 * Each request to MMI is its own approval, and an open reception can have as many as needed: a request carries only
 * the procedures asked for now. MMI refuses a procedure that is already on the reception waiting for its decision,
 * so such a procedure is not sent again and the clinician is told it is already waiting.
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
		List<RhipApprovalRequestLogEntry> waiting = first.isMmi()
				? waitingForDecision(self().getActiveByVisitReference(first.getVisitReferenceNumber()))
				: Collections.<RhipApprovalRequestLogEntry>emptyList();
		List<Planned> plan = new ArrayList<Planned>();
		Set<String> alreadyWaiting = new LinkedHashSet<String>();
		for (RhipApprovalRequestLogEntry line : requested) {
			BigDecimal quantity = wholeQuantity(line.getRequestedQuantity());
			line.setRequestedQuantity(quantity);
			if (findByCode(waiting, line.getProductCode()) != null) {
				alreadyWaiting.add(line.getProductCode().trim());
				continue;
			}
			Planned same = findPlannedByCode(plan, line.getProductCode());
			if (same == null) {
				plan.add(new Planned(line, quantity, Kind.NEW));
			}
			else {
				// The same procedure twice in one request: ask for the larger quantity
				same.quantity = same.quantity.max(quantity);
			}
		}
		String waitingMessage = alreadyWaiting.isEmpty() ? null
				: StringUtils.join(alreadyWaiting, ", ") + (alreadyWaiting.size() == 1 ? " is" : " are")
				+ " already requested for this reception and waiting for MMI's decision, so "
				+ (alreadyWaiting.size() == 1 ? "it was" : "they were") + " not requested again.";
		if (plan.isEmpty()) {
			return Result.failure(waitingMessage);
		}
		Result result = send(first, plan);
		if (waitingMessage == null) {
			return result;
		}
		String message = StringUtils.isBlank(result.getMessage()) ? waitingMessage
				: result.getMessage() + " " + waitingMessage;
		return result.isSuccess() ? Result.success(result.getApprovalCode(), message, false) : Result.failure(message);
	}

	@Override
	public Result resend(Integer approvalRequestId) {
		RhipApprovalRequestLogEntry entry = self().getApprovalRequest(approvalRequestId);
		if (entry == null) {
			return Result.failure("Approval request was not found.");
		}
		if (!isFailed(entry)) {
			return Result.failure("Only failed approval requests can be sent again.");
		}
		if (entry.isMmi()) {
			if (StringUtils.isBlank(entry.getVisitReferenceNumber())) {
				entry.setVisitReferenceNumber(visitReferenceOf(entry));
			}
			if (StringUtils.isBlank(entry.getVisitReferenceNumber())) {
				return Result.failure("This approval request has no MMI reception number.");
			}
			RhipApprovalRequestLogEntry same = findByCode(
					waitingForDecision(self().getActiveByVisitReference(entry.getVisitReferenceNumber())),
					entry.getProductCode());
			if (same != null && !same.equals(entry)) {
				return Result.failure(entry.getProductCode()
						+ " is already requested for this reception and waiting for MMI's decision.");
			}
		}
		List<Planned> plan = new ArrayList<Planned>();
		plan.add(new Planned(entry, entry.getRequestedQuantity(), Kind.RETRY));
		return send(entry, plan);
	}

	/**
	 * @return the lines MMI has not decided on yet (failed and rejected lines are not given)
	 */
	private List<RhipApprovalRequestLogEntry> waitingForDecision(List<RhipApprovalRequestLogEntry> active) {
		List<RhipApprovalRequestLogEntry> ret = new ArrayList<RhipApprovalRequestLogEntry>();
		if (active != null) {
			for (RhipApprovalRequestLogEntry line : active) {
				if (line != null && !isFailed(line) && !RhipApprovalDecision.isDecided(line.getApprovalStatus())) {
					ret.add(line);
				}
			}
		}
		return ret;
	}

	/**
	 * Calls RHIP, then records its answer on the lines in one transaction.
	 *
	 * @param context the line giving the insurance, reception, practitioner and note of the request
	 * @param plan every line to send. New lines are saved whatever RHIP answers (as failed when it refuses), and a
	 * retried line is updated.
	 */
	private Result send(RhipApprovalRequestLogEntry context, List<Planned> plan) {
		List<ApprovalLine> approvalLines = new ArrayList<ApprovalLine>();
		Set<String> diagnosisIds = new LinkedHashSet<String>();
		for (Planned planned : plan) {
			approvalLines.add(new ApprovalLine(planned.entry.getProductCode(), planned.quantity));
			diagnosisIds.addAll(splitDiagnosisIds(planned.entry.getDiagnosisIds()));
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
				if (planned.kind == Kind.NEW || isFailed(entry)) {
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
			entry.setApprovalStatus(RhipApprovalRequestLogEntry.STATUS_PENDING);
			// Each request is its own approval: a resent line takes the code of the new request
			entry.setApprovalCode(StringUtils.defaultIfBlank(approvalCode, entry.getApprovalCode()));
			entry.setVisitReferenceNumber(StringUtils.defaultIfBlank(entry.getVisitReferenceNumber(),
					context.getVisitReferenceNumber()));
			recordRequest(entry, planned.quantity, message, requestPayload, responsePayload, responseCode, now);
			toSave.add(entry);
		}
		self().saveApprovalRequests(toSave);
		return Result.success(approvalCode, message, false);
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
		/** A procedure requested now */
		NEW,
		/** A failed line sent again from the approvals page */
		RETRY
	}

	private static class Planned {

		private final RhipApprovalRequestLogEntry entry;

		private BigDecimal quantity;

		private final Kind kind;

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

	private Planned findPlannedByCode(List<Planned> plan, String code) {
		for (Planned planned : plan) {
			if (sameCode(planned.entry.getProductCode(), code)) {
				return planned;
			}
		}
		return null;
	}

	private RhipApprovalRequestLogEntry findByCode(List<RhipApprovalRequestLogEntry> lines, String code) {
		for (RhipApprovalRequestLogEntry line : lines) {
			if (sameCode(line.getProductCode(), code)) {
				return line;
			}
		}
		return null;
	}

	private static boolean sameCode(String a, String b) {
		return a != null && b != null && a.trim().equalsIgnoreCase(b.trim());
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
