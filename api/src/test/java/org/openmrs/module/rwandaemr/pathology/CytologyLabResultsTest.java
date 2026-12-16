package org.openmrs.module.rwandaemr.pathology;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Concept;
import org.openmrs.ConceptNumeric;
import org.openmrs.Encounter;
import org.openmrs.Obs;
import org.openmrs.Order;
import org.openmrs.TestOrder;
import org.openmrs.module.rwandaemr.labs.BacteriologyConfig;
import org.openmrs.module.rwandaemr.labs.BacteriologyService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class CytologyLabResultsTest {

	private Concept cellCountTest;
	private ConceptNumeric totalNucleatedCells;
	private ConceptNumeric lymphocytes;
	private Concept cytologyTest;
	private Encounter request;
	private List<Obs> results;
	private BacteriologyService bacteriologyService;
	private CytologyLabResults labResults;

	@BeforeEach
	public void setUp() {
		totalNucleatedCells = numeric(2, "tnc", "cells/µL");
		lymphocytes = numeric(3, "lymphocytes", "%");
		cellCountTest = concept(1, "cell-count");
		cellCountTest.addSetMember(totalNucleatedCells);
		cellCountTest.addSetMember(lymphocytes);
		cytologyTest = concept(9, "fluid-cytology");
		PathologyConfig config = mock(PathologyConfig.class);
		when(config.getCytologyCellCountTest()).thenReturn(cellCountTest);
		when(config.getOrderables(PathologyCaseKind.CYTOLOGY)).thenReturn(new LinkedHashSet<Concept>(Collections.singletonList(cytologyTest)));
		bacteriologyService = mock(BacteriologyService.class);
		when(bacteriologyService.getSusceptibility(any(Order.class))).thenReturn(Collections.<BacteriologyService.Isolate>emptyList());
		results = new ArrayList<Obs>();
		labResults = new CytologyLabResults(null, config, bacteriologyService) {
			@Override
			protected List<Obs> getResults(List<Order> orders) {
				return results;
			}

			@Override
			protected String getName(Concept concept) {
				return concept.getUuid();
			}
		};
		request = new Encounter(10);
	}

	@Test
	public void shouldShowTheCellCountReportedForTheTestOrderedWithTheRequest() {
		Order cellCount = order(cellCountTest, Order.FulfillerStatus.COMPLETED);
		order(cytologyTest, null);
		results.add(obs(cellCount, totalNucleatedCells, 1250.0));
		results.add(obs(cellCount, lymphocytes, 62.5));

		List<LabTestResult> tests = labResults.getCellCount(request);
		assertThat(tests, hasSize(1));
		LabTestResult test = tests.get(0);
		assertThat(test.getTest(), equalTo("cell-count"));
		assertThat(test.getStatus(), equalTo(LabTestResult.Status.REPORTED));
		assertThat(test.getLines(), hasSize(2));
		assertThat(test.getLines().get(0).getLabel(), equalTo("tnc"));
		assertThat(test.getLines().get(0).getValue(), equalTo("1250"));
		assertThat(test.getLines().get(0).getUnits(), equalTo("cells/µL"));
		assertThat(test.getLines().get(1).getValue(), equalTo("62.5"));
		assertThat(labResults.getMicrobiologyAndBiochemistry(request), empty());
	}

	@Test
	public void shouldShowTheOtherLabTestsOfTheRequestAsMicrobiologyAndBiochemistry() {
		ConceptNumeric glucose = numeric(20, "glucose", "mg/dL");
		Order glucoseOrder = order(glucose, Order.FulfillerStatus.COMPLETED);
		order(cytologyTest, null);
		order(cellCountTest, null);
		Obs result = obs(glucoseOrder, glucose, 45.0);
		result.setComment("hemolysed");
		results.add(result);

		List<LabTestResult> tests = labResults.getMicrobiologyAndBiochemistry(request);
		assertThat(tests, hasSize(1));
		LabTestResult.Line line = tests.get(0).getLines().get(0);
		assertThat(line.getLabel(), equalTo("glucose"));
		assertThat(line.getValue(), equalTo("45"));
		assertThat(line.getUnits(), equalTo("mg/dL"));
		assertThat(line.getComment(), equalTo("hemolysed"));
		assertThat(labResults.getCellCount(request).get(0).getStatus(), equalTo(LabTestResult.Status.PENDING));
	}

	@Test
	public void shouldNotShowResultsTheLabHasNotReported() {
		Order cellCount = order(cellCountTest, Order.FulfillerStatus.IN_PROGRESS);
		results.add(obs(cellCount, totalNucleatedCells, 1250.0));

		LabTestResult test = labResults.getCellCount(request).get(0);
		assertThat(test.getStatus(), equalTo(LabTestResult.Status.IN_PROGRESS));
		assertThat(test.getLines(), empty());
	}

	@Test
	public void shouldSayWhyTheLabCouldNotDoATest() {
		Order cellCount = order(cellCountTest, Order.FulfillerStatus.EXCEPTION);
		cellCount.setFulfillerComment("Clotted sample");

		LabTestResult test = labResults.getCellCount(request).get(0);
		assertThat(test.getStatus(), equalTo(LabTestResult.Status.NOT_DONE));
		assertThat(test.getReason(), equalTo("Clotted sample"));
	}

	@Test
	public void shouldLeaveOutCancelledTests() {
		Order cellCount = order(cellCountTest, null);
		cellCount.setDateStopped(new Date());

		assertThat(labResults.getCellCount(request), empty());
	}

	@Test
	public void shouldShowABacteriologyExamWithItsFindingsAndSusceptibility() {
		Concept exam = concept(30, "body-fluids");
		Concept wetMount = concept(31, "wet-mount");
		Concept leukocytes = concept(32, "leukocytes");
		Concept yeasts = concept(33, "yeasts");
		Concept culture = concept(34, "culture");
		Concept susceptibility = concept(35, BacteriologyConfig.SUSCEPTIBILITY);
		wetMount.addSetMember(leukocytes);
		wetMount.addSetMember(yeasts);
		exam.addSetMember(wetMount);
		exam.addSetMember(culture);
		exam.addSetMember(susceptibility);
		Order order = order(exam, Order.FulfillerStatus.COMPLETED);
		Concept positive = concept(40, "positive");
		Concept ecoli = concept(41, "e-coli");
		results.add(obs(order, leukocytes, 12.0));
		Obs cultureResult = obs(order, culture, null);
		cultureResult.setValueCoded(ecoli);
		results.add(cultureResult);
		Obs group = obs(order, susceptibility, null);
		group.addGroupMember(obs(order, concept(42, "isolate"), null));
		results.add(group);
		BacteriologyService.Isolate isolate = new BacteriologyService.Isolate();
		isolate.setOrganism(ecoli);
		isolate.getSusceptibilities().add(new BacteriologyService.Susceptibility(concept(43, "ampicillin"), positive));
		when(bacteriologyService.getSusceptibility(order)).thenReturn(Collections.singletonList(isolate));

		LabTestResult test = labResults.getMicrobiologyAndBiochemistry(request).get(0);
		List<String> labels = new ArrayList<String>();
		for (LabTestResult.Line line : test.getLines()) {
			labels.add(line.getLabel());
		}
		assertThat(labels, contains("wet-mount", "leukocytes", "culture"));
		assertThat(test.getLines().get(0).isHeading(), equalTo(true));
		assertThat(test.getLines().get(0).getValue(), nullValue());
		assertThat(test.getLines().get(1).isIndented(), equalTo(true));
		assertThat(test.getLines().get(2).getValue(), equalTo("e-coli"));
		assertThat(test.getIsolates(), contains(isolate));
	}

	private Order order(Concept concept, Order.FulfillerStatus status) {
		TestOrder order = new TestOrder();
		order.setOrderId(request.getOrders().size() + 1);
		order.setConcept(concept);
		order.setAction(Order.Action.NEW);
		order.setFulfillerStatus(status);
		request.addOrder(order);
		return order;
	}

	private Obs obs(Order order, Concept concept, Double value) {
		Obs obs = new Obs();
		obs.setOrder(order);
		obs.setConcept(concept);
		obs.setValueNumeric(value);
		obs.setObsDatetime(new Date());
		return obs;
	}

	private ConceptNumeric numeric(int id, String uuid, String units) {
		ConceptNumeric concept = new ConceptNumeric(id);
		concept.setUuid(uuid);
		concept.setUnits(units);
		return concept;
	}

	private Concept concept(int id, String uuid) {
		Concept concept = new Concept(id);
		concept.setUuid(uuid);
		return concept;
	}
}
