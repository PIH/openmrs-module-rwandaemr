package org.openmrs.module.rwandaemr.event;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.transaction.Status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.DrugOrder;
import org.openmrs.Order;
import org.openmrs.OpenmrsObject;
import org.openmrs.OrderType;
import org.openmrs.Patient;
import org.openmrs.TestOrder;
import org.openmrs.module.pihapps.orders.LabOrderConfig;
import org.openmrs.module.rwandaemr.queue.QueueService;

public class CreateLabQueueEntryEventHandlerTest {

	private static final String REASON = CreateLabQueueEntryEventHandler.REASON;

	private QueueService queueService;

	private CreateLabQueueEntryEventHandler handler;

	private OrderType labTestOrderType;

	private OrderType radiologyOrderType;

	private OrderType pathologyOrderType;

	@BeforeEach
	public void setUp() {
		queueService = mock(QueueService.class);
		labTestOrderType = orderType("52a447d3-a64a-11e3-9aeb-50e549534c5e");
		radiologyOrderType = orderType("5a3a8d2e-97c3-4797-a6a8-5417e6e699ec");
		pathologyOrderType = orderType("fe7aad7e-c224-4f56-878e-7d7309a6d3c3");
		handler = handler(labTestOrderType);
	}

	private CreateLabQueueEntryEventHandler handler(OrderType labOrderType) {
		LabOrderConfig labOrderConfig = mock(LabOrderConfig.class);
		when(labOrderConfig.getLabTestOrderType()).thenReturn(labOrderType);
		return new CreateLabQueueEntryEventHandler(labOrderConfig, queueService);
	}

	private void committed(CreateLabQueueEntryEventHandler handler, OpenmrsObjectEvent... events) {
		handler.afterTransactionCompletion(1, Arrays.asList(events), Status.STATUS_COMMITTED);
	}

	@Test
	public void shouldOnlyQueuePatientsForLabTestOrders() {
		TestOrder radiologyOrder = testOrder(patient("p2"), Order.Action.NEW, radiologyOrderType);
		TestOrder pathologyOrder = testOrder(patient("p3"), Order.Action.NEW, pathologyOrderType);
		TestOrder labOrder = testOrder(patient("p1"), Order.Action.NEW);
		committed(handler, created(radiologyOrder), created(pathologyOrder), created(labOrder));

		verify(queueService).sendPatientToLaboratoryForOrder(labOrder.getUuid(), REASON);
		verify(queueService, never()).sendPatientToLaboratoryForOrder(eq(radiologyOrder.getUuid()), any());
		verify(queueService, never()).sendPatientToLaboratoryForOrder(eq(pathologyOrder.getUuid()), any());
	}

	@Test
	public void shouldQueueNobodyIfTheLabTestOrderTypeIsNotKnown() {
		committed(handler(null), created(testOrder(patient("p1"), Order.Action.NEW)));

		verifyNoInteractions(queueService);
	}

	@Test
	public void shouldQueuePatientOnceForSeveralNewTestOrders() {
		Patient patient = patient("p1");
		TestOrder first = testOrder(patient, Order.Action.NEW);
		committed(handler, created(first), created(testOrder(patient, Order.Action.NEW)));

		verify(queueService, times(1)).sendPatientToLaboratoryForOrder(anyString(), any());
		verify(queueService).sendPatientToLaboratoryForOrder(first.getUuid(), REASON);
	}

	@Test
	public void shouldQueueEachPatientWithNewTestOrders() {
		TestOrder o1 = testOrder(patient("p1"), Order.Action.NEW);
		TestOrder o2 = testOrder(patient("p2"), Order.Action.NEW);
		committed(handler, created(o1), created(o2));

		verify(queueService).sendPatientToLaboratoryForOrder(o1.getUuid(), REASON);
		verify(queueService).sendPatientToLaboratoryForOrder(o2.getUuid(), REASON);
	}

	@Test
	public void shouldIgnoreNonNewTestOrdersOtherOrdersAndNestedTransactions() {
		Patient patient = patient("p1");
		DrugOrder drugOrder = new DrugOrder();
		drugOrder.setPatient(patient);
		committed(handler, created(testOrder(patient, Order.Action.DISCONTINUE)), created(drugOrder),
				new OpenmrsObjectEvent(testOrder(patient, Order.Action.NEW), OpenmrsObjectEvent.Operation.UPDATE, 1));
		handler.afterTransactionCompletion(2, Collections.singletonList(created(testOrder(patient, Order.Action.NEW))),
				Status.STATUS_COMMITTED);

		verifyNoInteractions(queueService);
	}

	@Test
	public void shouldDoNothingUntilTheOrderIsCommitted() {
		List<OpenmrsObjectEvent> events = Collections.singletonList(created(testOrder(patient("p1"), Order.Action.NEW)));

		handler.beforeTransactionCompletion(1, events);
		handler.afterTransactionCompletion(1, events, Status.STATUS_ROLLEDBACK);

		verifyNoInteractions(queueService);
	}

	@Test
	public void shouldNotPropagateQueueFailures() {
		TestOrder o1 = testOrder(patient("p1"), Order.Action.NEW);
		TestOrder o2 = testOrder(patient("p2"), Order.Action.NEW);
		when(queueService.sendPatientToLaboratoryForOrder(eq(o1.getUuid()), any())).thenThrow(new RuntimeException("boom"));

		committed(handler, created(o1), created(o2));

		verify(queueService).sendPatientToLaboratoryForOrder(o2.getUuid(), REASON);
	}

	private Patient patient(String uuid) {
		Patient patient = new Patient();
		patient.setUuid(uuid);
		return patient;
	}

	private TestOrder testOrder(Patient patient, Order.Action action) {
		return testOrder(patient, action, labTestOrderType);
	}

	private TestOrder testOrder(Patient patient, Order.Action action, OrderType orderType) {
		TestOrder order = new TestOrder();
		order.setPatient(patient);
		order.setAction(action);
		order.setOrderType(orderType);
		return order;
	}

	private OrderType orderType(String uuid) {
		OrderType orderType = new OrderType();
		orderType.setUuid(uuid);
		return orderType;
	}

	private OpenmrsObjectEvent created(OpenmrsObject object) {
		return new OpenmrsObjectEvent(object, OpenmrsObjectEvent.Operation.CREATE, 1);
	}
}
