package org.openmrs.module.rwandaemr.integration.insurance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.openmrs.module.rwandaemr.integration.IntegrationResponse;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MMI approvals (RHIP Unified Insurance Integration Guide: MMI, section 7)
 */
public class RhipApprovalTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private InsuranceEligibilityProvider provider;

	private RhipInsuranceDao dao;

	private RhipApprovalRequestServiceImpl requestService;

	private RhipApprovalStatusServiceImpl statusService;

	@BeforeEach
	public void setUp() {
		provider = mock(InsuranceEligibilityProvider.class);
		when(provider.buildApprovalRequestPayload(any(), any(), any(), any(), any(), anyList(), any(), anyList()))
				.thenCallRealMethod();
		dao = mock(RhipInsuranceDao.class);
		requestService = new RhipApprovalRequestServiceImpl();
		requestService.setProvider(provider);
		requestService.setDao(dao);
		requestService.setSelf(requestService);
		statusService = new RhipApprovalStatusServiceImpl();
		statusService.setProvider(provider);
		statusService.setRequestService(requestService);
		statusService.setSelf(statusService);
		RhipApprovalStatusServiceImpl.resetPause();
	}

	@AfterEach
	public void tearDown() {
		RhipApprovalStatusServiceImpl.resetPause();
	}

	// Statuses

	@Test
	public void normalizeStatus_shouldReadMmisOwnWords() {
		assertThat(RhipApprovalDecision.normalizeStatus("Accepted"), equalTo("APPROVED"));
		assertThat(RhipApprovalDecision.normalizeStatus("approved"), equalTo("APPROVED"));
		assertThat(RhipApprovalDecision.normalizeStatus("Partially approved"), equalTo("PARTIALLY_APPROVED"));
		assertThat(RhipApprovalDecision.normalizeStatus("Declined"), equalTo("REJECTED"));
		assertThat(RhipApprovalDecision.normalizeStatus("created"), equalTo("PENDING"));
		assertThat(RhipApprovalDecision.normalizeStatus("edited"), equalTo("PENDING"));
		assertThat(RhipApprovalDecision.normalizeStatus("In review"), equalTo("PENDING"));
		assertThat(RhipApprovalDecision.normalizeStatus(" "), nullValue());
	}

	@Test
	public void lineStatus_shouldBePartialWhenMmiApprovesLessThanRequested() {
		assertThat(RhipApprovalDecision.lineStatus("approved", null, new BigDecimal("2"), new BigDecimal("1")),
				equalTo("PARTIALLY_APPROVED"));
		assertThat(RhipApprovalDecision.lineStatus("approved", null, new BigDecimal("2"), new BigDecimal("2")),
				equalTo("APPROVED"));
		assertThat(RhipApprovalDecision.lineStatus("approved", null, new BigDecimal("2"), BigDecimal.ZERO),
				equalTo("REJECTED"));
	}

	@Test
	public void lineStatus_shouldUseTheApprovalsStatusWhenTheLineHasNone() {
		assertThat(RhipApprovalDecision.lineStatus(null, "approved", BigDecimal.ONE, null), equalTo("APPROVED"));
		assertThat(RhipApprovalDecision.lineStatus(null, null, BigDecimal.ONE, null), equalTo("PENDING"));
	}

	@Test
	public void describeRequestAnswer_shouldListEachRefusedLine() throws Exception {
		JsonNode root = MAPPER.readTree("{\"success\":false,\"message\":\"Some procedures could not be requested; see details.\","
				+ "\"errors\":[{\"productCode\":\"RHIC-OPTH-072\",\"message\":\"Cataract surgery\","
				+ "\"reason\":\"Requested unit price 300,000 exceeds the maximum of 250,000 allowed for this procedure.\"}]}");
		assertThat(RhipApprovalDecision.describeRequestAnswer(root, null), equalTo(
				"Some procedures could not be requested; see details. RHIC-OPTH-072: Requested unit price 300,000 exceeds "
						+ "the maximum of 250,000 allowed for this procedure."));
	}

	// Requests

	@Test
	public void submit_shouldSendOnlyTheNewProcedureAsItsOwnApproval() throws Exception {
		RhipApprovalRequestLogEntry waiting = mmiLine(10, "RHIC-OPTH-072", "1", "PENDING");
		waiting.setApprovalCode("APR-1");
		holds(waiting);
		when(provider.requestApproval(any())).thenReturn(answer(200,
				"{\"success\":true,\"message\":\"Approval request submitted successfully\","
						+ "\"data\":{\"approvalCode\":\"APR-2\",\"status\":\"created\"}}"));

		RhipApprovalRequestLogEntry line = mmiLine(null, "RHIC-ANES-001", "1.4", null);
		RhipApprovalRequestService.Result result = requestService.submit(line);

		assertThat(result.isSuccess(), equalTo(true));
		assertThat(result.getApprovalCode(), equalTo("APR-2"));
		Map<String, Object> payload = sentPayload();
		assertThat(payload.get("insuranceType"), equalTo("mmi"));
		assertThat(payload.get("visitReferenceNumber"), equalTo("REC-1"));
		assertThat(payload.get("practitionerLicenseNumber"), equalTo("RW-MD-1"));
		assertThat(payload.get("comment"), equalTo("Needs a specialist"));
		assertThat(payload, not(hasKey("receptionNumber")));
		assertThat(payload, not(hasKey("licenseNumber")));
		assertThat(MAPPER.writeValueAsString(payload.get("procedures")),
				equalTo("[{\"code\":\"RHIC-ANES-001\",\"quantity\":1}]"));
		assertThat(line.getApprovalStatus(), equalTo("PENDING"));
		assertThat(line.getApprovalCode(), equalTo("APR-2"));
		assertThat(line.getDateRequested(), notNullValue());
		verify(dao).saveApprovalRequest(line);
		verify(dao, never()).saveApprovalRequest(waiting);
		assertThat(waiting.getApprovalCode(), equalTo("APR-1"));
	}

	@Test
	public void submitAll_shouldNotRequestAgainAProcedureWaitingForMmisDecision() throws Exception {
		RhipApprovalRequestLogEntry waiting = mmiLine(10, "RHIC-PLAS-001", "1", "created");
		RhipApprovalRequestLogEntry approved = mmiLine(11, "RHIC-OPTH-072", "1", "APPROVED");
		holds(waiting, approved);
		when(provider.requestApproval(any())).thenReturn(answer(200,
				"{\"success\":true,\"data\":{\"approvalCode\":\"APR-3\",\"status\":\"created\"}}"));
		RhipApprovalRequestLogEntry mri = mmiLine(null, "RHIC-MRSC-001", "1", null);
		RhipApprovalRequestLogEntry plasAgain = mmiLine(null, "rhic-plas-001", "2", null);
		RhipApprovalRequestLogEntry eyeAgain = mmiLine(null, "RHIC-OPTH-072", "2", null);
		RhipApprovalRequestLogEntry mriTwice = mmiLine(null, "RHIC-MRSC-001", "3", null);

		RhipApprovalRequestService.Result result = requestService.submitAll(
				Arrays.asList(mri, plasAgain, eyeAgain, mriTwice), true);

		assertThat(result.isSuccess(), equalTo(true));
		assertThat(result.getMessage(), containsString("rhic-plas-001 is already requested for this reception and "
				+ "waiting for MMI's decision"));
		assertThat("An approved procedure can be requested again; a procedure twice takes the larger quantity",
				MAPPER.writeValueAsString(sentPayload().get("procedures")),
				equalTo("[{\"code\":\"RHIC-MRSC-001\",\"quantity\":3},{\"code\":\"RHIC-OPTH-072\",\"quantity\":2}]"));
		verify(dao).saveApprovalRequest(mri);
		verify(dao).saveApprovalRequest(eyeAgain);
		verify(dao, never()).saveApprovalRequest(plasAgain);
		verify(dao, never()).saveApprovalRequest(mriTwice);
		verify(dao, never()).saveApprovalRequest(waiting);
		verify(dao, never()).saveApprovalRequest(approved);
		assertThat(approved.getApprovalStatus(), equalTo("APPROVED"));
	}

	@Test
	public void submit_shouldNotCallMmiWhenTheOnlyProcedureIsAlreadyWaiting() throws Exception {
		holds(mmiLine(10, "RHIC-PLAS-001", "1", "PENDING"));

		RhipApprovalRequestService.Result result = requestService.submit(mmiLine(null, "RHIC-PLAS-001", "1", null));

		assertThat(result.isSuccess(), equalTo(false));
		assertThat(result.getMessage(), containsString("RHIC-PLAS-001 is already requested for this reception"));
		verify(provider, never()).requestApproval(any());
		verify(dao, never()).saveApprovalRequest(any());
	}

	@Test
	public void submit_shouldSaveTheNewLineAsFailedWhenMmiRefusesTheRequest() throws Exception {
		RhipApprovalRequestLogEntry waiting = mmiLine(10, "RHIC-OPTH-072", "1", "PENDING");
		holds(waiting);
		when(provider.requestApproval(any())).thenReturn(answer(400,
				"{\"success\":false,\"message\":\"Some procedures could not be requested; see details.\","
						+ "\"errors\":[{\"productCode\":\"RHIC-ANES-001\",\"reason\":\"Unknown procedure\"}],\"data\":null}"));

		RhipApprovalRequestLogEntry line = mmiLine(null, "RHIC-ANES-001", "1", null);
		RhipApprovalRequestService.Result result = requestService.submit(line);

		assertThat(result.isSuccess(), equalTo(false));
		assertThat(result.getMessage(), containsString("RHIC-ANES-001: Unknown procedure"));
		assertThat(line.getApprovalStatus(), equalTo("FAILED"));
		verify(dao).saveApprovalRequest(line);
		verify(dao, never()).saveApprovalRequest(waiting);
		assertThat(waiting.getApprovalStatus(), equalTo("PENDING"));
	}

	@Test
	public void resend_shouldOnlySendAFailedLine() throws Exception {
		RhipApprovalRequestLogEntry waiting = mmiLine(10, "RHIC-OPTH-072", "1", "PENDING");
		when(dao.getApprovalRequest(10)).thenReturn(waiting);

		RhipApprovalRequestService.Result result = requestService.resend(10);

		assertThat(result.isSuccess(), equalTo(false));
		verify(provider, never()).requestApproval(any());
		verify(dao, never()).saveApprovalRequest(any());
		assertThat(waiting.getApprovalStatus(), equalTo("PENDING"));
	}

	@Test
	public void resend_shouldSendAFailedLineAloneAsANewApproval() throws Exception {
		RhipApprovalRequestLogEntry approved = mmiLine(10, "RHIC-OPTH-072", "1", "APPROVED");
		approved.setApprovalCode("APR-1");
		RhipApprovalRequestLogEntry failed = mmiLine(11, "RHIC-ANES-001", "1", "FAILED");
		when(dao.getApprovalRequest(11)).thenReturn(failed);
		holds(approved);
		when(provider.requestApproval(any())).thenReturn(answer(200,
				"{\"success\":true,\"data\":{\"approvalCode\":\"APR-4\",\"status\":\"created\"}}"));

		assertThat(requestService.resend(11).isSuccess(), equalTo(true));

		assertThat(MAPPER.writeValueAsString(sentPayload().get("procedures")),
				equalTo("[{\"code\":\"RHIC-ANES-001\",\"quantity\":1}]"));
		assertThat(failed.getApprovalStatus(), equalTo("PENDING"));
		assertThat(failed.getApprovalCode(), equalTo("APR-4"));
		assertThat(approved.getApprovalCode(), equalTo("APR-1"));
		verify(dao).saveApprovalRequest(failed);
		verify(dao, never()).saveApprovalRequest(approved);
	}

	@Test
	public void resend_shouldRefuseWhenTheProcedureIsAlreadyWaitingOnAnotherLine() throws Exception {
		RhipApprovalRequestLogEntry waiting = mmiLine(10, "RHIC-ANES-001", "1", "PENDING");
		RhipApprovalRequestLogEntry failed = mmiLine(11, "RHIC-ANES-001", "1", "FAILED");
		when(dao.getApprovalRequest(11)).thenReturn(failed);
		holds(waiting);

		RhipApprovalRequestService.Result result = requestService.resend(11);

		assertThat(result.isSuccess(), equalTo(false));
		assertThat(result.getMessage(), containsString("waiting for MMI's decision"));
		verify(provider, never()).requestApproval(any());
	}

	@Test
	public void submit_shouldUseTheUnifiedFieldNamesForRama() throws Exception {
		when(provider.requestApproval(any())).thenReturn(answer(200,
				"{\"success\":true,\"data\":{\"approvalCode\":\"RAMA-9\",\"status\":\"created\"}}"));
		RhipApprovalRequestLogEntry line = mmiLine(null, "RHIC-1", "1", null);
		line.setInsuranceType("rama");
		line.setVisitReferenceNumber(null);
		line.setPatientIdentifier("1199");
		line.setDiagnosisIds("9B10.0");

		requestService.submit(line);

		Map<String, Object> payload = sentPayload();
		assertThat(payload.get("patientIdentifier"), equalTo("1199"));
		assertThat(payload.get("clinicalKnowledge"), equalTo("Needs a specialist"));
		assertThat(payload.get("diagnosisIds"), equalTo(Collections.singletonList("9B10.0")));
		assertThat(payload, not(hasKey("visitReferenceNumber")));
		assertThat(MAPPER.writeValueAsString(payload.get("procedures")), equalTo("[{\"code\":\"RHIC-1\",\"quantity\":1}]"));
	}

	// Status checks

	@Test
	public void updateApprovalStatus_shouldRecordMmisDecisionOnEachLine() throws Exception {
		RhipApprovalRequestLogEntry cataract = mmiLine(10, "RHIC-OPTH-072", "2", "PENDING");
		RhipApprovalRequestLogEntry anaesthesia = mmiLine(11, "RHIC-ANES-001", "1", "PENDING");
		RhipApprovalRequestLogEntry neverHeld = mmiLine(12, "RHIC-OTHER", "1", "FAILED");
		for (RhipApprovalRequestLogEntry line : Arrays.asList(cataract, anaesthesia, neverHeld)) {
			line.setApprovalCode("APR-1");
		}
		when(dao.getApprovalRequestsByApprovalCode("APR-1")).thenReturn(Arrays.asList(cataract, anaesthesia, neverHeld));
		when(provider.checkApprovalStatus(any(), eq("APR-1"), any(), any())).thenReturn(answer(200,
				"{\"success\":true,\"data\":{\"approvalCode\":\"APR-1\",\"status\":\"approved\",\"decidedBy\":\"MMI Medical Officer\","
						+ "\"decidedAt\":\"2026-11-24\",\"procedures\":["
						+ "{\"code\":\"RHIC-OPTH-072\",\"requestedQuantity\":2,\"approvedQuantity\":1,\"approvedUnitPrice\":250000,"
						+ "\"status\":\"approved\",\"reason\":\"One eye only\",\"billed\":false},"
						+ "{\"code\":\"RHIC-ANES-001\",\"requestedQuantity\":1,\"approvedQuantity\":0,\"status\":\"rejected\","
						+ "\"reason\":\"Not needed\",\"billed\":false}]}}"));

		RhipApprovalStatusService.ApprovalStatusUpdate update = statusService.updateApprovalStatus(cataract, true);

		assertThat(update.getNewStatus(), equalTo("PARTIALLY_APPROVED"));
		assertThat(cataract.getApprovalStatus(), equalTo("PARTIALLY_APPROVED"));
		assertThat(cataract.getApprovedQuantity(), equalTo(BigDecimal.ONE));
		assertThat(cataract.getApprovedUnitPrice(), equalTo(new BigDecimal("250000")));
		assertThat(cataract.getDecisionReason(), equalTo("One eye only"));
		assertThat(cataract.getBilled(), equalTo(false));
		assertThat(cataract.getDecidedBy(), equalTo("MMI Medical Officer"));
		assertThat(cataract.getDecidedAt(), equalTo("2026-11-24"));
		assertThat(cataract.getAutomaticStatusCheckCount(), equalTo(1));
		assertThat(cataract.getLastStatusCheck(), notNullValue());
		assertThat(anaesthesia.getApprovalStatus(), equalTo("REJECTED"));
		assertThat(anaesthesia.getApprovedQuantity(), equalTo(BigDecimal.ZERO));
		assertThat(anaesthesia.getApprovedUnitPrice(), nullValue());
		assertThat(anaesthesia.getDecisionReason(), equalTo("Not needed"));
		verify(dao).saveApprovalRequest(cataract);
		verify(dao).saveApprovalRequest(anaesthesia);
		verify(dao, never()).saveApprovalRequest(neverHeld);
		assertThat(neverHeld.getApprovalStatus(), equalTo("FAILED"));
	}

	@Test
	public void updateApprovalStatus_shouldStopCheckingForTheTimeRhipAsksAfterA429() throws Exception {
		RhipApprovalRequestLogEntry line = mmiLine(10, "RHIC-OPTH-072", "1", "PENDING");
		line.setApprovalCode("APR-1");
		IntegrationResponse tooFast = answer(429, "{\"success\":false,\"message\":\"Too many requests\"}");
		tooFast.setRetryAfter("120");
		when(provider.checkApprovalStatus(any(), anyString(), any(), any())).thenReturn(tooFast);
		when(dao.getApprovalRequestsByApprovalCode("APR-1")).thenReturn(Collections.singletonList(line));

		statusService.updateApprovalStatus(line, true);

		assertThat(RhipApprovalStatusServiceImpl.isPaused(), equalTo(true));
		assertThat(line.getMessage(), equalTo("Too many requests"));
		assertThat(line.getResponseCode(), equalTo(429));
		assertThat(line.getAutomaticStatusCheckCount(), equalTo(1));
		assertThat(line.getApprovalStatus(), equalTo("PENDING"));
		when(dao.getApprovalRequestsToCheck(any(), any(), anyInt())).thenReturn(Collections.singletonList(line));
		assertThat(statusService.updatePendingApprovalStatuses(25), equalTo(0));
	}

	@Test
	public void updateApprovalStatus_shouldNotChangeLineStatusesWhenRhipAnswers404() throws Exception {
		RhipApprovalRequestLogEntry approved = mmiLine(10, "RHIC-OPTH-072", "1", "APPROVED");
		approved.setApprovalCode("APR-1");
		RhipApprovalRequestLogEntry pending = mmiLine(11, "RHIC-ANES-001", "1", "PENDING");
		pending.setApprovalCode("APR-1");
		when(provider.checkApprovalStatus(any(), anyString(), any(), any()))
				.thenReturn(answer(404, "{\"success\":false,\"message\":\"Not found\"}"));
		when(dao.getApprovalRequestsByApprovalCode("APR-1")).thenReturn(Arrays.asList(approved, pending));

		RhipApprovalStatusService.ApprovalStatusUpdate update = statusService.updateApprovalStatus(pending, true);

		assertThat(update.isChanged(), equalTo(false));
		assertThat(approved.getApprovalStatus(), equalTo("APPROVED"));
		assertThat(pending.getApprovalStatus(), equalTo("PENDING"));
		assertThat(approved.getResponseCode(), equalTo(404));
		assertThat(approved.getLastStatusCheck(), notNullValue());
		verify(dao).saveApprovalRequest(approved);
		verify(dao).saveApprovalRequest(pending);
	}

	@Test
	public void updatePendingApprovalStatuses_shouldCheckOneLinePerApproval() throws Exception {
		RhipApprovalRequestLogEntry first = mmiLine(10, "RHIC-OPTH-072", "1", "PENDING");
		first.setApprovalCode("APR-1");
		RhipApprovalRequestLogEntry second = mmiLine(11, "RHIC-ANES-001", "1", "PENDING");
		second.setApprovalCode("APR-1");
		when(dao.getApprovalRequestsToCheck(any(), any(), anyInt())).thenReturn(Arrays.asList(first, second));
		when(dao.getApprovalRequestsByApprovalCode("APR-1")).thenReturn(Arrays.asList(first, second));
		when(provider.checkApprovalStatus(any(), anyString(), any(), any())).thenReturn(answer(503, null));

		assertThat(statusService.updatePendingApprovalStatuses(25), equalTo(1));
	}

	@Test
	public void isDue_shouldCheckEveryFiveMinutesInTheFirstHourThenEveryThirtyMinutes() {
		long now = System.currentTimeMillis();
		RhipApprovalRequestLogEntry recent = mmiLine(10, "RHIC-1", "1", "PENDING");
		recent.setDateRequested(new Date(now - 20 * 60 * 1000));
		recent.setLastStatusCheck(new Date(now - 6 * 60 * 1000));
		assertThat(RhipApprovalStatusServiceImpl.isDue(recent, now), equalTo(true));

		RhipApprovalRequestLogEntry older = mmiLine(11, "RHIC-1", "1", "PENDING");
		older.setDateRequested(new Date(now - 5 * 60 * 60 * 1000));
		older.setLastStatusCheck(new Date(now - 6 * 60 * 1000));
		assertThat(RhipApprovalStatusServiceImpl.isDue(older, now), equalTo(false));
		older.setLastStatusCheck(new Date(now - 31 * 60 * 1000));
		assertThat(RhipApprovalStatusServiceImpl.isDue(older, now), equalTo(true));
	}

	private void holds(RhipApprovalRequestLogEntry... lines) {
		when(dao.getApprovalRequestsByVisitReference(eq("REC-1"), any()))
				.thenReturn(new ArrayList<RhipApprovalRequestLogEntry>(Arrays.asList(lines)));
	}

	private RhipApprovalRequestLogEntry mmiLine(Integer id, String code, String quantity, String status) {
		RhipApprovalRequestLogEntry line = new RhipApprovalRequestLogEntry();
		line.setId(id);
		line.setPatientId(7);
		line.setInsuranceType("mmi");
		line.setFacilityFosaId("3");
		line.setVisitReferenceNumber("REC-1");
		line.setProductCode(code);
		line.setRequestedQuantity(new BigDecimal(quantity));
		line.setPractitionerLicenseNumber("RW-MD-1");
		line.setClinicalKnowledge("Needs a specialist");
		line.setApprovalStatus(status);
		line.setDateCreated(new Date());
		return line;
	}

	private IntegrationResponse answer(int code, String body) throws Exception {
		IntegrationResponse response = new IntegrationResponse();
		response.setEnabled(true);
		response.setEndpointAccessible(true);
		response.setResponseCode(code);
		if (body != null) {
			response.setResponseEntity(MAPPER.readTree(body));
		}
		return response;
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> sentPayload() {
		ArgumentCaptor<Map> captor = ArgumentCaptor.forClass(Map.class);
		verify(provider).requestApproval(captor.capture());
		return captor.getValue();
	}
}
