package org.openmrs.module.rwandaemr.pathology;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Concept;
import org.openmrs.Encounter;
import org.openmrs.Order;
import org.openmrs.OrderType;
import org.openmrs.TestOrder;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.OrderService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class PathologyCaseServiceTest {

	private OrderType pathologyOrderType;
	private PathologyAccessionNumberGenerator accessionNumberGenerator;
	private Set<Concept> cytologyTests;
	private InMemoryCaseRepository caseRepository;
	private Set<String> privileges;
	private List<UpdatedOrder> updatedOrders;
	private PathologyCaseService service;
	private Encounter encounter;
	private Encounter report;
	private TestOrder biopsy;
	private TestOrder boneMarrow;
	private final List<Integer> notifiedRequests = new ArrayList<Integer>();

	@BeforeEach
	public void setUp() {
		pathologyOrderType = new OrderType(5);
		PathologyConfig pathologyConfig = mock(PathologyConfig.class);
		when(pathologyConfig.getPathologyOrderType()).thenReturn(pathologyOrderType);
		when(pathologyConfig.getKind(any())).thenCallRealMethod();
		cytologyTests = new HashSet<Concept>();
		when(pathologyConfig.getOrderables(PathologyCaseKind.CYTOLOGY)).thenReturn(cytologyTests);
		accessionNumberGenerator = mock(PathologyAccessionNumberGenerator.class);
		when(accessionNumberGenerator.next(PathologyCaseKind.PATHOLOGY)).thenReturn("PT26-0001", "PT26-0002");
		when(accessionNumberGenerator.next(PathologyCaseKind.CYTOLOGY)).thenReturn("CT26-0001", "CT26-0002");
		caseRepository = new InMemoryCaseRepository();
		privileges = new HashSet<String>();
		privileges.add(PathologyConfig.PRIVILEGE_PROCESS_SPECIMENS);
		updatedOrders = new ArrayList<UpdatedOrder>();
		service = new PathologyCaseService(mock(OrderService.class), pathologyConfig, caseRepository,
				accessionNumberGenerator) {
			@Override
			protected void updateOrder(TestOrder order, Order.FulfillerStatus fulfillerStatus, String fulfillerComment,
									   String accessionNumber) {
				updatedOrders.add(new UpdatedOrder(order, fulfillerStatus, fulfillerComment, accessionNumber));
				order.setFulfillerStatus(fulfillerStatus);
				order.setAccessionNumber(accessionNumber);
			}

			@Override
			protected boolean hasPrivilege(String privilege) {
				return privileges.contains(privilege);
			}

			@Override
			public void notifyPatientOfResult(Integer encounterId) {
				// Called once the sign out is saved; tested on its own below
				notifiedRequests.add(encounterId);
			}

			@Override
			protected PathologyCaseService getSelf() {
				return this;
			}
		};

		encounter = new Encounter(10);
		report = new Encounter(20);
		biopsy = addOrder(encounter, 1, pathologyOrderType);
		boneMarrow = addOrder(encounter, 2, pathologyOrderType);
	}

	@Test
	public void shouldOnlyTreatActivePathologyOrdersAsTheTestsOfTheRequest() {
		addOrder(encounter, 3, new OrderType(6));
		TestOrder voided = addOrder(encounter, 4, pathologyOrderType);
		voided.setVoided(true);
		TestOrder discontinuation = addOrder(encounter, 5, pathologyOrderType);
		discontinuation.setAction(Order.Action.DISCONTINUE);

		assertThat(service.getActiveOrders(encounter), hasSize(2));
		assertThat(service.getActiveOrders(encounter).contains(biopsy), equalTo(true));
		assertThat(service.getActiveOrders(encounter).contains(boneMarrow), equalTo(true));
	}

	@Test
	public void shouldBeOrderedUntilTheLabReceivesTheSpecimen() {
		assertThat(service.getCase(encounter), nullValue());
		assertThat(service.getStatus(encounter), equalTo(PathologyStatus.ORDERED));
	}

	@Test
	public void shouldGiveTheAccessionNumberToEachTestWhenTheSpecimenIsReceived() {
		PathologyCase pathologyCase = service.receive(encounter);

		assertThat(pathologyCase.getAccessionNumber(), equalTo("PT26-0001"));
		assertThat(pathologyCase.getStatus(), equalTo(PathologyStatus.RECEIVED));
		assertThat(service.getStatus(encounter), equalTo(PathologyStatus.RECEIVED));
		assertThat(updatedOrders, hasSize(2));
		for (UpdatedOrder updated : updatedOrders) {
			assertThat(updated.fulfillerStatus, equalTo(Order.FulfillerStatus.RECEIVED));
			assertThat(updated.accessionNumber, equalTo("PT26-0001"));
		}
		assertThat(caseRepository.history, contains(PathologyStatus.RECEIVED));
	}

	@Test
	public void shouldNotReceiveASpecimenTwice() {
		service.receive(encounter);

		IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.receive(encounter));
		assertThat(e.getMessage(), containsString("received"));
		verify(accessionNumberGenerator, times(1)).next(any(PathologyCaseKind.class));
	}

	@Test
	public void shouldNotReceiveARequestWithNoTestsOrdered() {
		Encounter empty = new Encounter(11);

		IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.receive(empty));
		assertThat(e.getMessage(), containsString("no pathology tests"));
		verify(accessionNumberGenerator, never()).next(any(PathologyCaseKind.class));
	}

	@Test
	public void shouldRequireThePrivilegeToProcessSpecimens() {
		privileges.clear();

		assertThrows(APIAuthenticationException.class, () -> service.receive(encounter));
		assertThrows(APIAuthenticationException.class, () -> service.reject(encounter, "Not labelled"));
		assertThat(service.getStatus(encounter), equalTo(PathologyStatus.ORDERED));
	}

	@Test
	public void shouldMoveThroughTheLabAsResultsAreSavedOnTheReport() {
		service.receive(encounter);
		service.recordReport(encounter, report, steps(PathologyStatus.GROSSED));
		service.recordReport(encounter, report, steps(PathologyStatus.GROSSED, PathologyStatus.PROCESSED));
		PathologyCase pathologyCase = service.recordReport(encounter, report,
				steps(PathologyStatus.GROSSED, PathologyStatus.PROCESSED, PathologyStatus.ADDITIONAL_STAINS));

		assertThat(pathologyCase.getStatus(), equalTo(PathologyStatus.ADDITIONAL_STAINS));
		assertThat(pathologyCase.getAccessionNumber(), equalTo("PT26-0001"));
		assertThat(pathologyCase.getReportEncounterId(), equalTo(20));
		assertThat(biopsy.getFulfillerStatus(), equalTo(Order.FulfillerStatus.IN_PROGRESS));
		assertThat(biopsy.getAccessionNumber(), equalTo("PT26-0001"));
		assertThat(caseRepository.history, contains(PathologyStatus.RECEIVED, PathologyStatus.GROSSED,
				PathologyStatus.PROCESSED, PathologyStatus.ADDITIONAL_STAINS));
	}

	@Test
	public void shouldRecordEachStepTheReportHasResultsForWhenSavedOnce() {
		service.receive(encounter);

		PathologyCase pathologyCase = service.recordReport(encounter, report,
				steps(PathologyStatus.GROSSED, PathologyStatus.PROCESSED));

		assertThat(pathologyCase.getStatus(), equalTo(PathologyStatus.PROCESSED));
		assertThat(caseRepository.history, contains(PathologyStatus.RECEIVED, PathologyStatus.GROSSED,
				PathologyStatus.PROCESSED));
	}

	@Test
	public void shouldSendTheReportForReviewThenLetAPathologistSignItOut() {
		service.receive(encounter);

		PathologyCase pathologyCase = service.recordReport(encounter, report,
				steps(PathologyStatus.PROCESSED, PathologyStatus.SENT_FOR_REVIEW));
		assertThat(pathologyCase.getStatus(), equalTo(PathologyStatus.SENT_FOR_REVIEW));
		assertThat(pathologyCase.getStatus().isInLab(), equalTo(true));
		assertThat(biopsy.getFulfillerStatus(), equalTo(Order.FulfillerStatus.IN_PROGRESS));

		privileges.add(PathologyConfig.PRIVILEGE_SIGN_OUT);
		pathologyCase = service.signOut(encounter);
		assertThat(pathologyCase.getStatus(), equalTo(PathologyStatus.SIGNED_OUT));
		assertThat(biopsy.getFulfillerStatus(), equalTo(Order.FulfillerStatus.COMPLETED));
		assertThat(caseRepository.history, contains(PathologyStatus.RECEIVED, PathologyStatus.PROCESSED,
				PathologyStatus.SENT_FOR_REVIEW, PathologyStatus.SIGNED_OUT));
	}

	@Test
	public void shouldAllowGrossingToBeSkipped() {
		service.receive(encounter);

		assertThat(service.recordReport(encounter, report, steps(PathologyStatus.PROCESSED)).getStatus(),
				equalTo(PathologyStatus.PROCESSED));
	}

	@Test
	public void shouldRecordProcessingForAStainOrDiagnosisReportedWithoutIt() {
		service.receive(encounter);

		service.recordReport(encounter, report, steps(PathologyStatus.ADDITIONAL_STAINS));

		assertThat(caseRepository.history, contains(PathologyStatus.RECEIVED, PathologyStatus.PROCESSED,
				PathologyStatus.ADDITIONAL_STAINS));
	}

	@Test
	public void shouldNotMoveACaseBackWhenResultsAreRemovedFromTheReport() {
		service.receive(encounter);
		service.recordReport(encounter, report, steps(PathologyStatus.GROSSED, PathologyStatus.PROCESSED));

		PathologyCase pathologyCase = service.recordReport(encounter, report, steps(PathologyStatus.GROSSED));

		assertThat(pathologyCase.getStatus(), equalTo(PathologyStatus.PROCESSED));
		assertThat(caseRepository.history, contains(PathologyStatus.RECEIVED, PathologyStatus.GROSSED,
				PathologyStatus.PROCESSED));
	}

	@Test
	public void shouldNotRecordAReportForASpecimenNotReceived() {
		assertThrows(IllegalStateException.class,
				() -> service.recordReport(encounter, report, steps(PathologyStatus.GROSSED)));
		service.reject(encounter, "Not labelled");
		assertThrows(IllegalStateException.class,
				() -> service.recordReport(encounter, report, steps(PathologyStatus.GROSSED)));
	}

	@Test
	public void shouldTellThePatientTheResultIsAvailableOnceSignedOut() {
		service.receive(encounter);
		service.recordReport(encounter, report, steps(PathologyStatus.PROCESSED));
		privileges.add(PathologyConfig.PRIVILEGE_SIGN_OUT);

		service.signOut(encounter);

		assertThat(notifiedRequests, contains(10));
	}

	@Test
	public void shouldNormalizeRwandanMobileNumbersForTheResultSms() {
		assertThat(PathologyCaseService.normalizePhone("0788 123 456"), equalTo("250788123456"));
		assertThat(PathologyCaseService.normalizePhone("+250788123456"), equalTo("250788123456"));
		assertThat(PathologyCaseService.normalizePhone("788123456"), equalTo("250788123456"));
		assertThat(PathologyCaseService.normalizePhone("12345"), equalTo(null));
		assertThat(PathologyCaseService.normalizePhone(null), equalTo(null));
	}

	@Test
	public void shouldNeverSignOutBySavingTheReport() {
		service.receive(encounter);
		privileges.add(PathologyConfig.PRIVILEGE_SIGN_OUT);

		PathologyCase pathologyCase = service.recordReport(encounter, report,
				steps(PathologyStatus.PROCESSED, PathologyStatus.SIGNED_OUT));

		assertThat(pathologyCase.getStatus(), equalTo(PathologyStatus.PROCESSED));
	}

	@Test
	public void shouldOnlyLetAPathologistSignOutACaseWithAReport() {
		service.receive(encounter);
		service.recordReport(encounter, report, steps(PathologyStatus.PROCESSED));
		assertThrows(APIAuthenticationException.class, () -> service.signOut(encounter));

		// A case without a report can't be signed out
		privileges.add(PathologyConfig.PRIVILEGE_SIGN_OUT);
		report.setVoided(true);
		assertThrows(IllegalStateException.class, () -> service.signOut(encounter));
		report.setVoided(false);

		privileges.clear();
		privileges.add(PathologyConfig.PRIVILEGE_SIGN_OUT);
		assertThat(service.signOut(encounter).getStatus(), equalTo(PathologyStatus.SIGNED_OUT));
	}

	@Test
	public void shouldRequireThePrivilegeOfTheLabOrOfAPathologistToRecordAReport() {
		service.receive(encounter);
		privileges.clear();

		assertThrows(APIAuthenticationException.class,
				() -> service.recordReport(encounter, report, steps(PathologyStatus.GROSSED)));
		assertThat(service.getStatus(encounter), equalTo(PathologyStatus.RECEIVED));
	}

	@Test
	public void shouldKeepOneReportForEachCase() {
		service.receive(encounter);
		service.recordReport(encounter, report, steps(PathologyStatus.GROSSED));

		IllegalStateException e = assertThrows(IllegalStateException.class,
				() -> service.recordReport(encounter, new Encounter(21), steps(PathologyStatus.PROCESSED)));
		assertThat(e.getMessage(), containsString("already has a pathology report"));
		assertThat(service.getStatus(encounter), equalTo(PathologyStatus.GROSSED));
	}

	@Test
	public void shouldGiveTestsAddedAfterReceptionTheAccessionNumber() {
		service.receive(encounter);
		TestOrder added = addOrder(encounter, 3, pathologyOrderType);

		service.recordReport(encounter, report, steps(PathologyStatus.GROSSED));

		assertThat(added.getAccessionNumber(), equalTo("PT26-0001"));
		assertThat(added.getFulfillerStatus(), equalTo(Order.FulfillerStatus.IN_PROGRESS));
	}

	@Test
	public void shouldRejectASpecimenAsItArrivesWithoutUsingANumber() {
		PathologyCase pathologyCase = service.reject(encounter, "  Not labelled ");

		assertThat(pathologyCase.getStatus(), equalTo(PathologyStatus.REJECTED));
		assertThat(pathologyCase.getRejectionReason(), equalTo("Not labelled"));
		assertThat(pathologyCase.getAccessionNumber(), nullValue());
		verify(accessionNumberGenerator, never()).next(any(PathologyCaseKind.class));
		assertThat(updatedOrders, hasSize(2));
		for (UpdatedOrder updated : updatedOrders) {
			assertThat(updated.fulfillerStatus, equalTo(Order.FulfillerStatus.DECLINED));
			assertThat(updated.fulfillerComment, equalTo("Specimen rejected: Not labelled"));
		}
	}

	@Test
	public void shouldRejectAReceivedSpecimenKeepingItsNumber() {
		service.receive(encounter);

		PathologyCase pathologyCase = service.reject(encounter, "Wrong fixative");

		assertThat(pathologyCase.getStatus(), equalTo(PathologyStatus.REJECTED));
		assertThat(pathologyCase.getAccessionNumber(), equalTo("PT26-0001"));
		assertThat(biopsy.getFulfillerStatus(), equalTo(Order.FulfillerStatus.DECLINED));
	}

	@Test
	public void shouldRequireAReasonToRejectASpecimen() {
		assertThrows(IllegalArgumentException.class, () -> service.reject(encounter, " "));
		assertThrows(IllegalArgumentException.class, () -> service.reject(encounter, new String(new char[256]).replace('\0', 'x')));
		assertThat(service.getStatus(encounter), equalTo(PathologyStatus.ORDERED));
	}

	@Test
	public void shouldNotRejectASpecimenOnceWorkHasStarted() {
		service.receive(encounter);
		service.recordReport(encounter, report, steps(PathologyStatus.GROSSED));

		assertThrows(IllegalStateException.class, () -> service.reject(encounter, "Too late"));
		assertThat(service.getReasonCannotMoveTo(encounter, PathologyStatus.REJECTED), notNullValue());
	}

	private Set<PathologyStatus> steps(PathologyStatus... steps) {
		return new HashSet<PathologyStatus>(Arrays.asList(steps));
	}

	/**
	 * @return a request of cytology tests, ordered with the pathology order type
	 */
	private Encounter cytologyRequest() {
		Concept fluidCytology = new Concept(300);
		cytologyTests.add(fluidCytology);
		Encounter request = new Encounter(30);
		addOrder(request, 31, pathologyOrderType).setConcept(fluidCytology);
		return request;
	}

	@Test
	public void shouldGiveACytologyRequestItsOwnKindAndAccessionNumber() {
		Encounter request = cytologyRequest();
		assertThat(service.getKind(request), equalTo(PathologyCaseKind.CYTOLOGY));
		assertThat(service.getKind(encounter), equalTo(PathologyCaseKind.PATHOLOGY));

		PathologyCase cytologyCase = service.receive(request);
		assertThat(cytologyCase.getKind(), equalTo(PathologyCaseKind.CYTOLOGY));
		assertThat(cytologyCase.getAccessionNumber(), equalTo("CT26-0001"));
		assertThat(service.receive(encounter).getAccessionNumber(), equalTo("PT26-0001"));
	}

	@Test
	public void shouldPutACytologyCaseUnderReviewWhenItsReportIsSavedThenLetAPathologistSignItOut() {
		Encounter request = cytologyRequest();
		service.receive(request);

		PathologyCase cytologyCase = service.recordReport(request, report, steps());
		assertThat(cytologyCase.getStatus(), equalTo(PathologyStatus.SENT_FOR_REVIEW));
		assertThat(PathologyCaseKind.CYTOLOGY.getStatusLabel(cytologyCase.getStatus()), equalTo("Under review"));
		assertThat(updatedOrders.get(updatedOrders.size() - 1).fulfillerStatus, equalTo(Order.FulfillerStatus.IN_PROGRESS));

		// Saving the report again changes nothing
		assertThat(service.recordReport(request, report, steps()).getStatus(), equalTo(PathologyStatus.SENT_FOR_REVIEW));

		privileges.add(PathologyConfig.PRIVILEGE_SIGN_OUT);
		assertThat(service.signOut(request).getStatus(), equalTo(PathologyStatus.SIGNED_OUT));
		assertThat(caseRepository.history, contains(PathologyStatus.RECEIVED, PathologyStatus.SENT_FOR_REVIEW,
				PathologyStatus.SIGNED_OUT));
	}

	@Test
	public void shouldNotGrossOrProcessACytologyCase() {
		Encounter request = cytologyRequest();
		service.receive(request);

		assertThat(service.getReasonCannotMoveTo(request, PathologyStatus.GROSSED), notNullValue());
		PathologyCase cytologyCase = service.recordReport(request, report,
				steps(PathologyStatus.GROSSED, PathologyStatus.PROCESSED));
		assertThat(cytologyCase.getStatus(), equalTo(PathologyStatus.SENT_FOR_REVIEW));
	}

	@Test
	public void shouldNotSignOutACytologyCaseBeforeItsReportIsSaved() {
		Encounter request = cytologyRequest();
		service.receive(request);
		privileges.add(PathologyConfig.PRIVILEGE_SIGN_OUT);

		IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.signOut(request));
		assertThat(e.getMessage(), containsString("cannot be moved to signed out"));
	}

	@Test
	public void shouldRejectACytologySpecimenOnlyBeforeItIsUnderReview() {
		Encounter rejected = cytologyRequest();
		PathologyCase rejectedCase = service.reject(rejected, "Not labelled");
		assertThat(rejectedCase.getKind(), equalTo(PathologyCaseKind.CYTOLOGY));
		assertThat(rejectedCase.getAccessionNumber(), nullValue());

		Encounter underReview = new Encounter(40);
		addOrder(underReview, 41, pathologyOrderType).setConcept(cytologyTests.iterator().next());
		service.receive(underReview);
		service.recordReport(underReview, new Encounter(42), steps());
		IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.reject(underReview, "Too late"));
		assertThat(e.getMessage(), containsString("under review cannot be moved to rejected"));
	}

	private TestOrder addOrder(Encounter encounter, int orderId, OrderType orderType) {
		TestOrder order = new TestOrder();
		order.setOrderId(orderId);
		order.setOrderType(orderType);
		order.setAction(Order.Action.NEW);
		order.setDateActivated(new Date(System.currentTimeMillis() - 60000));
		encounter.addOrder(order);
		return order;
	}

	private static class UpdatedOrder {

		final TestOrder order;
		final Order.FulfillerStatus fulfillerStatus;
		final String fulfillerComment;
		final String accessionNumber;

		UpdatedOrder(TestOrder order, Order.FulfillerStatus fulfillerStatus, String fulfillerComment, String accessionNumber) {
			this.order = order;
			this.fulfillerStatus = fulfillerStatus;
			this.fulfillerComment = fulfillerComment;
			this.accessionNumber = accessionNumber;
		}
	}

	private static class InMemoryCaseRepository extends PathologyCaseRepository {

		final Map<Integer, PathologyCase> cases = new HashMap<Integer, PathologyCase>();
		final List<PathologyStatus> history = new ArrayList<PathologyStatus>();

		InMemoryCaseRepository() {
			super(null);
		}

		@Override
		public PathologyCase getCase(Integer encounterId) {
			PathologyCase stored = cases.get(encounterId);
			return stored == null ? null : copy(stored);
		}

		@Override
		public Map<Integer, PathologyCase> getCases(Collection<Integer> encounterIds) {
			throw new UnsupportedOperationException();
		}

		@Override
		public void saveCase(PathologyCase pathologyCase) {
			if (pathologyCase.getPathologyCaseId() == null) {
				pathologyCase.setPathologyCaseId(cases.size() + 1);
			}
			cases.put(pathologyCase.getEncounterId(), copy(pathologyCase));
			history.add(pathologyCase.getStatus());
		}

		@Override
		public void saveReportEncounter(PathologyCase pathologyCase) {
			cases.get(pathologyCase.getEncounterId()).setReportEncounter(pathologyCase.getReportEncounter());
		}

		private PathologyCase copy(PathologyCase pathologyCase) {
			PathologyCase ret = new PathologyCase();
			ret.setPathologyCaseId(pathologyCase.getPathologyCaseId());
			ret.setEncounterId(pathologyCase.getEncounterId());
			ret.setAccessionNumber(pathologyCase.getAccessionNumber());
			ret.setKind(pathologyCase.getKind());
			ret.setStatus(pathologyCase.getStatus());
			ret.setRejectionReason(pathologyCase.getRejectionReason());
			ret.setReportEncounter(pathologyCase.getReportEncounter());
			return ret;
		}
	}
}
