package org.openmrs.module.rwandaemr.pathology;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.Encounter;
import org.openmrs.Patient;
import org.openmrs.PersonAttribute;
import org.openmrs.PersonAttributeType;
import org.openmrs.module.rbcmessaging.api.RBCMessagingService;
import org.openmrs.module.rwandaemr.RwandaEmrConfig;
import org.openmrs.module.rwandaemr.sms.SmsMessageFormatter;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.openmrs.Order;
import org.openmrs.OrderType;
import org.openmrs.TestOrder;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.OrderService;
import org.openmrs.api.context.Context;
import org.openmrs.util.PrivilegeConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Moves pathology requests through the lab.  A request is the encounter of the request form, and its tests are the
 * pathology orders of that encounter.  The lab receives or rejects the specimen from the queue; grossing, processing,
 * additional stains and sending for review are recorded from the results saved on the pathology report, and a
 * pathologist signs the case out from the queue once its report is saved.  Each change sets the
 * fulfiller status of the orders, and receiving the specimen gives the case its accession number.
 * <p>
 * Cytology requests (see {@link PathologyCaseKind}) go through the same steps, fewer of them: saving the report puts the
 * case under review, and a pathologist signs it out from the cytology queue.
 */
@Component
public class PathologyCaseService {

	private static final int MAX_REASON_LENGTH = 255;

	private final Log log = LogFactory.getLog(getClass());

	private final OrderService orderService;
	private final PathologyConfig pathologyConfig;
	private final PathologyCaseRepository caseRepository;
	private final PathologyAccessionNumberGenerator accessionNumberGenerator;

	public PathologyCaseService(@Autowired OrderService orderService,
								@Autowired PathologyConfig pathologyConfig,
								@Autowired PathologyCaseRepository caseRepository,
								@Autowired PathologyAccessionNumberGenerator accessionNumberGenerator) {
		this.orderService = orderService;
		this.pathologyConfig = pathologyConfig;
		this.caseRepository = caseRepository;
		this.accessionNumberGenerator = accessionNumberGenerator;
	}

	/**
	 * @return the pathology tests of the request that are still ordered: not voided, cancelled or discontinued
	 */
	public List<TestOrder> getActiveOrders(Encounter encounter) {
		List<TestOrder> ret = new ArrayList<TestOrder>();
		OrderType pathologyOrderType = pathologyConfig.getPathologyOrderType();
		if (encounter == null || pathologyOrderType == null) {
			return ret;
		}
		for (Order order : encounter.getOrders()) {
			if (order instanceof TestOrder && pathologyOrderType.equals(order.getOrderType()) && order.isActive()) {
				ret.add((TestOrder) order);
			}
		}
		return ret;
	}

	/**
	 * @return the kind of the request: the kind of its case, or else the kind of its pathology tests, cancelled or not
	 */
	@Transactional(readOnly = true)
	public PathologyCaseKind getKind(Encounter encounter) {
		PathologyCase pathologyCase = encounter == null || encounter.getEncounterId() == null ? null : getCase(encounter);
		if (pathologyCase != null && pathologyCase.getKind() != null) {
			return pathologyCase.getKind();
		}
		List<Order> orders = new ArrayList<Order>();
		OrderType pathologyOrderType = pathologyConfig.getPathologyOrderType();
		if (encounter != null && pathologyOrderType != null) {
			for (Order order : encounter.getOrders()) {
				if (pathologyOrderType.equals(order.getOrderType()) && !Boolean.TRUE.equals(order.getVoided())) {
					orders.add(order);
				}
			}
		}
		return pathologyConfig.getKind(orders);
	}

	/**
	 * @return the case of the request, or null if the lab has not received or rejected its specimen yet
	 */
	@Transactional(readOnly = true)
	public PathologyCase getCase(Encounter encounter) {
		return caseRepository.getCase(encounter.getEncounterId());
	}

	/**
	 * @return the status of the request
	 */
	@Transactional(readOnly = true)
	public PathologyStatus getStatus(Encounter encounter) {
		PathologyCase pathologyCase = getCase(encounter);
		return pathologyCase == null ? PathologyStatus.ORDERED : pathologyCase.getStatus();
	}

	/**
	 * Records that the lab has received the specimen, and gives the case its accession number.  The specimen is
	 * received even if the tests are not paid; the queue warns about it.
	 * @return the case
	 */
	@Transactional
	public PathologyCase receive(Encounter encounter) {
		checkPrivilege(PathologyConfig.PRIVILEGE_PROCESS_SPECIMENS);
		List<TestOrder> orders = getOrdersToMove(encounter, PathologyStatus.RECEIVED);
		PathologyCaseKind kind = getKind(encounter);
		PathologyCase pathologyCase = getCase(encounter);
		if (pathologyCase == null) {
			pathologyCase = new PathologyCase();
			pathologyCase.setEncounterId(encounter.getEncounterId());
		}
		pathologyCase.setKind(kind);
		pathologyCase.setAccessionNumber(accessionNumberGenerator.next(kind));
		pathologyCase.setStatus(PathologyStatus.RECEIVED);
		caseRepository.saveCase(pathologyCase);
		updateOrders(orders, pathologyCase, null);
		log.info(kind + " specimen of encounter " + encounter.getEncounterId() + " received as "
				+ pathologyCase.getAccessionNumber());
		return pathologyCase;
	}

	/**
	 * Records the results saved on the pathology report of the case, and moves the case to each step the results show
	 * was done: grossed, processed, additional stains, then sent for review.  A case never moves back, so results removed
	 * from the report later leave the case where it is.  Results that need a step not recorded yet record it too: slides
	 * are processed before stains or review.  Saving the report of a cytology case puts it under review, whatever its
	 * results.  Saving the report never signs the case out: see {@link #signOut}.
	 * @param request the request encounter of the case
	 * @param report the report encounter
	 * @param stepsWithResults the steps the report has results for
	 * @return the case
	 */
	@Transactional
	public PathologyCase recordReport(Encounter request, Encounter report, Set<PathologyStatus> stepsWithResults) {
		if (!hasPrivilege(PathologyConfig.PRIVILEGE_PROCESS_SPECIMENS) && !hasPrivilege(PathologyConfig.PRIVILEGE_SIGN_OUT)) {
			throw new APIAuthenticationException("You do not have permission to do this: "
					+ PathologyConfig.PRIVILEGE_PROCESS_SPECIMENS + " or " + PathologyConfig.PRIVILEGE_SIGN_OUT);
		}
		PathologyCase pathologyCase = getCase(request);
		if (pathologyCase == null || pathologyCase.getStatus() == PathologyStatus.REJECTED) {
			throw new IllegalStateException("The lab has not received the specimen of this request");
		}
		// A report that was voided no longer reports the case, which can then be reported again
		if (pathologyCase.getReportEncounterId() == null) {
			pathologyCase.setReportEncounter(report);
			caseRepository.saveReportEncounter(pathologyCase);
		}
		else if (!pathologyCase.getReportEncounterId().equals(report.getEncounterId())) {
			throw new IllegalStateException("Case " + pathologyCase.getAccessionNumber() + " already has a pathology report");
		}
		List<TestOrder> orders = getActiveOrders(request);
		PathologyCaseKind kind = pathologyCase.getKind();
		for (PathologyStatus step : getStepsToRecord(kind, stepsWithResults)) {
			if (kind.canMove(pathologyCase.getStatus(), step)) {
				pathologyCase.setStatus(step);
				caseRepository.saveCase(pathologyCase);
				updateOrders(orders, pathologyCase, null);
			}
		}
		return pathologyCase;
	}

	/**
	 * @return the steps to record for the results of a report, in the order of the lab's work
	 */
	List<PathologyStatus> getStepsToRecord(PathologyCaseKind kind, Set<PathologyStatus> stepsWithResults) {
		if (kind == PathologyCaseKind.CYTOLOGY) {
			return Collections.singletonList(PathologyStatus.SENT_FOR_REVIEW);
		}
		return getStepsToRecord(stepsWithResults);
	}

	List<PathologyStatus> getStepsToRecord(Set<PathologyStatus> stepsWithResults) {
		Set<PathologyStatus> steps = EnumSet.noneOf(PathologyStatus.class);
		for (PathologyStatus step : stepsWithResults) {
			if (step.isRecordedFromReport()) {
				steps.add(step);
			}
		}
		if (steps.contains(PathologyStatus.ADDITIONAL_STAINS) || steps.contains(PathologyStatus.SENT_FOR_REVIEW)) {
			steps.add(PathologyStatus.PROCESSED);
		}
		return new ArrayList<PathologyStatus>(steps);
	}

	/**
	 * Signs the case out: a pathologist validates its report, which becomes final.  Clinicians can see the report from
	 * then on, and only a pathologist can change it.
	 * @return the case
	 */
	@Transactional
	public PathologyCase signOut(Encounter encounter) {
		checkPrivilege(PathologyConfig.PRIVILEGE_SIGN_OUT);
		List<TestOrder> orders = getOrdersToMove(encounter, PathologyStatus.SIGNED_OUT);
		PathologyCase pathologyCase = getCase(encounter);
		if (pathologyCase.getReportEncounterId() == null) {
			throw new IllegalStateException("Enter the results on the pathology report before signing the case out");
		}
		pathologyCase.setStatus(PathologyStatus.SIGNED_OUT);
		caseRepository.saveCase(pathologyCase);
		updateOrders(orders, pathologyCase, null);
		log.info(pathologyCase.getKind() + " case " + pathologyCase.getAccessionNumber() + " signed out");
		notifyPatientOnceSignedOut(encounter.getEncounterId());
		return pathologyCase;
	}

	/**
	 * Tells the patient their result is available once the sign out is saved, so that a failed SMS never undoes it
	 */
	private void notifyPatientOnceSignedOut(Integer encounterId) {
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			getSelf().notifyPatientOfResult(encounterId);
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				try {
					getSelf().notifyPatientOfResult(encounterId);
				}
				catch (RuntimeException e) {
					log.error("Unable to tell the patient of request " + encounterId + " that the pathology result is available", e);
				}
			}
		});
	}

	/**
	 * Sends the patient the SMS that their result is available (rwandaemr.pathology.resultSmsTemplate), once, for a
	 * signed out case, through rbcmessaging and the server's SMS gateway.  Records when it was sent, or why it failed.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void notifyPatientOfResult(Integer encounterId) {
		Encounter encounter = Context.getEncounterService().getEncounter(encounterId);
		PathologyCase pathologyCase = encounter == null ? null : getCase(encounter);
		String template = pathologyCase == null ? null : pathologyConfig.getResultSmsTemplate(pathologyCase.getKind());
		if (pathologyCase == null || pathologyCase.getStatus() != PathologyStatus.SIGNED_OUT
				|| pathologyCase.getDatePatientNotified() != null || template == null) {
			return;
		}
		Patient patient = encounter.getPatient();
		String phoneNumber = normalizePhone(getPhoneNumber(patient));
		try {
			if (phoneNumber == null) {
				throw new IllegalStateException("The patient has no valid mobile phone number");
			}
			String name = patient.getPersonName() == null ? "" : patient.getPersonName().getFullName();
			sendSms(phoneNumber, appendHospitalName(template.replace("{patientName}", name), encounter));
			pathologyCase.setDatePatientNotified(new Date());
			pathologyCase.setPatientNotificationError(null);
			log.info("Patient of pathology case " + pathologyCase.getAccessionNumber() + " told the result is available");
		}
		catch (RuntimeException e) {
			log.warn("Unable to send the pathology result SMS of case " + pathologyCase.getAccessionNumber(), e);
			pathologyCase.setPatientNotificationError(StringUtils.abbreviate(
					StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()), 255));
		}
		caseRepository.savePatientNotification(pathologyCase);
	}

	/**
	 * @return the patient's phone number as 2507XXXXXXXX, or null if it is not a Rwandan mobile number
	 */
	static String normalizePhone(String phoneNumber) {
		String digits = phoneNumber == null ? "" : phoneNumber.replaceAll("[^0-9]", "");
		if (digits.startsWith("250") && digits.length() == 12) {
			return digits;
		}
		if (digits.startsWith("0") && digits.length() == 10) {
			return "250" + digits.substring(1);
		}
		if (digits.startsWith("7") && digits.length() == 9) {
			return "250" + digits;
		}
		return null;
	}

	protected String getPhoneNumber(Patient patient) {
		PersonAttributeType type = Context.getRegisteredComponents(RwandaEmrConfig.class).get(0).getTelephoneNumber();
		PersonAttribute attribute = type == null || patient == null ? null : patient.getAttribute(type);
		return attribute == null ? null : attribute.getValue();
	}

	protected String appendHospitalName(String message, Encounter encounter) {
		return new SmsMessageFormatter().appendHospitalName(message, encounter.getLocation());
	}

	protected void sendSms(String phoneNumber, String message) {
		Context.getService(RBCMessagingService.class).sendSms(phoneNumber, message);
	}

	/**
	 * This service with its transactions, to call from a transaction synchronization
	 */
	protected PathologyCaseService getSelf() {
		return Context.getRegisteredComponents(PathologyCaseService.class).get(0);
	}

	/**
	 * Rejects the specimen, for example because it is not labelled or was not fixed properly.  A specimen rejected as it
	 * arrives gets no accession number.
	 * @return the case
	 */
	@Transactional
	public PathologyCase reject(Encounter encounter, String reason) {
		checkPrivilege(PathologyConfig.PRIVILEGE_PROCESS_SPECIMENS);
		if (StringUtils.isBlank(reason)) {
			throw new IllegalArgumentException("Please give the reason the specimen is rejected");
		}
		String trimmedReason = reason.trim();
		if (trimmedReason.length() > MAX_REASON_LENGTH) {
			throw new IllegalArgumentException("The reason cannot be longer than " + MAX_REASON_LENGTH + " characters");
		}
		List<TestOrder> orders = getOrdersToMove(encounter, PathologyStatus.REJECTED);
		PathologyCase pathologyCase = getCase(encounter);
		if (pathologyCase == null) {
			pathologyCase = new PathologyCase();
			pathologyCase.setEncounterId(encounter.getEncounterId());
			pathologyCase.setKind(getKind(encounter));
		}
		pathologyCase.setStatus(PathologyStatus.REJECTED);
		pathologyCase.setRejectionReason(trimmedReason);
		caseRepository.saveCase(pathologyCase);
		updateOrders(orders, pathologyCase, "Specimen rejected: " + trimmedReason);
		return pathologyCase;
	}

	/**
	 * @return why the request cannot be moved to the given status, or null if it can
	 */
	@Transactional(readOnly = true)
	public String getReasonCannotMoveTo(Encounter encounter, PathologyStatus status) {
		if (getActiveOrders(encounter).isEmpty()) {
			return "This request has no pathology tests ordered.";
		}
		PathologyStatus current = getStatus(encounter);
		PathologyCaseKind kind = getKind(encounter);
		if (!kind.canMove(current, status)) {
			return "A case that is " + kind.getStatusLabel(current).toLowerCase() + " cannot be moved to "
					+ kind.getStatusLabel(status).toLowerCase() + ".";
		}
		return null;
	}

	private List<TestOrder> getOrdersToMove(Encounter encounter, PathologyStatus status) {
		String reason = getReasonCannotMoveTo(encounter, status);
		if (reason != null) {
			throw new IllegalStateException(reason);
		}
		return getActiveOrders(encounter);
	}

	/**
	 * Sets the fulfiller status of the case on each of its orders, with its accession number.  Tests added to the request
	 * after the specimen was received get the case's accession number this way too.
	 */
	private void updateOrders(List<TestOrder> orders, PathologyCase pathologyCase, String fulfillerComment) {
		for (TestOrder order : orders) {
			updateOrder(order, pathologyCase.getStatus().getFulfillerStatus(), fulfillerComment,
					pathologyCase.getAccessionNumber());
		}
	}

	/**
	 * Lab staff moving cases through the lab may not otherwise be allowed to change orders
	 */
	protected void updateOrder(TestOrder order, Order.FulfillerStatus fulfillerStatus, String fulfillerComment,
							   String accessionNumber) {
		Context.addProxyPrivilege(PrivilegeConstants.EDIT_ORDERS);
		try {
			orderService.updateOrderFulfillerStatus(order, fulfillerStatus, fulfillerComment, accessionNumber);
		}
		finally {
			Context.removeProxyPrivilege(PrivilegeConstants.EDIT_ORDERS);
		}
	}

	protected void checkPrivilege(String privilege) {
		if (!hasPrivilege(privilege)) {
			throw new APIAuthenticationException("You do not have permission to do this: " + privilege);
		}
	}

	protected boolean hasPrivilege(String privilege) {
		return Context.hasPrivilege(privilege);
	}
}
