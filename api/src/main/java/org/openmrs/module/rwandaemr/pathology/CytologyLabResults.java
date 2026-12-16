package org.openmrs.module.rwandaemr.pathology;

import org.apache.commons.lang.StringUtils;
import org.openmrs.Concept;
import org.openmrs.ConceptNumeric;
import org.openmrs.Encounter;
import org.openmrs.Obs;
import org.openmrs.Order;
import org.openmrs.TestOrder;
import org.openmrs.api.context.Context;
import org.openmrs.api.db.hibernate.DbSessionFactory;
import org.openmrs.module.pihapps.PihAppsUtils;
import org.openmrs.module.rwandaemr.labs.BacteriologyConfig;
import org.openmrs.module.rwandaemr.labs.BacteriologyService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The results of the routine lab shown on a cytology report.  The microbiology, biochemistry and fluid cell count tests
 * of a sample are lab tests ordered on the cytology request form with the cytology tests, and the lab enters their
 * results like any other.  The cytology report shows the results of the tests ordered by its request, so that the
 * doctor has all the results of the sample in one report:
 * <ul>
 *     <li>the fluid cell count and differential, the test configured in cytology.report.cellCountTest.concept</li>
 *     <li>the microbiology and biochemistry, every other lab test of the request, with the antimicrobial susceptibility
 *     of the bacteriology exams</li>
 * </ul>
 * As on the lab results pages, only reported results are shown: those of the orders the lab has completed.
 */
@Component
public class CytologyLabResults {

	private final DbSessionFactory dbSessionFactory;
	private final PathologyConfig pathologyConfig;
	private final BacteriologyService bacteriologyService;

	public CytologyLabResults(@Autowired DbSessionFactory dbSessionFactory, @Autowired PathologyConfig pathologyConfig,
							  @Autowired BacteriologyService bacteriologyService) {
		this.dbSessionFactory = dbSessionFactory;
		this.pathologyConfig = pathologyConfig;
		this.bacteriologyService = bacteriologyService;
	}

	/**
	 * @return the microbiology and biochemistry tests ordered by the request, with their results, in the order they were
	 * ordered
	 */
	@Transactional(readOnly = true)
	public List<LabTestResult> getMicrobiologyAndBiochemistry(Encounter request) {
		return getTestResults(request, false);
	}

	/**
	 * @return the fluid cell count ordered by the request, with its results: none if it was not ordered
	 */
	@Transactional(readOnly = true)
	public List<LabTestResult> getCellCount(Encounter request) {
		return getTestResults(request, true);
	}

	private List<LabTestResult> getTestResults(Encounter request, boolean cellCount) {
		List<LabTestResult> ret = new ArrayList<LabTestResult>();
		List<Order> orders = getLabOrders(request, cellCount);
		if (orders.isEmpty()) {
			return ret;
		}
		List<Obs> results = getResults(orders);
		for (Order order : orders) {
			ret.add(getTestResult(order, results));
		}
		return ret;
	}

	/**
	 * @return the lab tests ordered by the request that were not cancelled: the cell count, or else all but the cell
	 * count and the cytology tests
	 */
	List<Order> getLabOrders(Encounter request, boolean cellCount) {
		List<Order> ret = new ArrayList<Order>();
		if (request == null) {
			return ret;
		}
		Concept cellCountTest = pathologyConfig.getCytologyCellCountTest();
		Set<Concept> cytologyTests = pathologyConfig.getOrderables(PathologyCaseKind.CYTOLOGY);
		List<Order> orders = new ArrayList<Order>(request.getOrders());
		Collections.sort(orders, (a, b) -> Integer.compare(
				a.getOrderId() == null ? Integer.MAX_VALUE : a.getOrderId(),
				b.getOrderId() == null ? Integer.MAX_VALUE : b.getOrderId()));
		for (Order order : orders) {
			if (!(order instanceof TestOrder) || Boolean.TRUE.equals(order.getVoided())
					|| order.getAction() == Order.Action.DISCONTINUE || cytologyTests.contains(order.getConcept())) {
				continue;
			}
			boolean cancelled = order.getDateStopped() != null && order.getFulfillerStatus() != Order.FulfillerStatus.COMPLETED;
			boolean isCellCount = cellCountTest != null && cellCountTest.equals(order.getConcept());
			if (!cancelled && isCellCount == cellCount) {
				ret.add(order);
			}
		}
		return ret;
	}

	LabTestResult getTestResult(Order order, List<Obs> results) {
		LabTestResult ret = new LabTestResult(getName(order.getConcept()), getStatus(order));
		ret.setReason(StringUtils.trimToNull(order.getFulfillerComment()));
		if (ret.getStatus() != LabTestResult.Status.REPORTED) {
			return ret;
		}
		List<Obs> orderResults = new ArrayList<Obs>();
		for (Obs obs : results) {
			if (order.equals(obs.getOrder()) && !obs.hasGroupMembers()) {
				orderResults.add(obs);
			}
		}
		Concept test = order.getConcept();
		if (test.getSetMembers().isEmpty()) {
			addLine(ret, test, orderResults, false);
		}
		for (Concept member : test.getSetMembers()) {
			if (BacteriologyConfig.SUSCEPTIBILITY.equals(member.getUuid())) {
				continue;
			}
			if (member.getSetMembers().isEmpty()) {
				addLine(ret, member, orderResults, false);
			}
			else {
				// A test that is a set of findings, such as the wet mount, has a heading and a line per finding
				int size = ret.getLines().size();
				for (Concept finding : member.getSetMembers()) {
					addLine(ret, finding, orderResults, true);
				}
				if (ret.getLines().size() > size) {
					LabTestResult.Line heading = new LabTestResult.Line(getName(member), null, null, null);
					heading.setHeading(true);
					ret.getLines().add(size, heading);
				}
			}
		}
		if (bacteriologyService != null) {
			ret.setIsolates(bacteriologyService.getSusceptibility(order));
		}
		return ret;
	}

	/**
	 * Adds the results of the question as one line, the values separated by commas, if it has any
	 */
	private void addLine(LabTestResult result, Concept question, List<Obs> orderResults, boolean indented) {
		Set<String> values = new LinkedHashSet<String>();
		List<String> comments = new ArrayList<String>();
		for (Obs obs : orderResults) {
			if (question.equals(obs.getConcept())) {
				String value = getValue(obs);
				if (value != null) {
					values.add(value);
				}
				if (StringUtils.isNotBlank(obs.getComment())) {
					comments.add(obs.getComment().trim());
				}
			}
		}
		if (values.isEmpty()) {
			return;
		}
		LabTestResult.Line line = new LabTestResult.Line(getName(question), StringUtils.join(values, ", "),
				getUnits(question), comments.isEmpty() ? null : StringUtils.join(comments, "; "));
		line.setIndented(indented);
		result.getLines().add(line);
	}

	static LabTestResult.Status getStatus(Order order) {
		Order.FulfillerStatus status = order.getFulfillerStatus();
		if (status == Order.FulfillerStatus.COMPLETED) {
			return LabTestResult.Status.REPORTED;
		}
		if (status == Order.FulfillerStatus.IN_PROGRESS || status == Order.FulfillerStatus.ON_HOLD) {
			return LabTestResult.Status.IN_PROGRESS;
		}
		if (status == Order.FulfillerStatus.EXCEPTION || status == Order.FulfillerStatus.DECLINED) {
			return LabTestResult.Status.NOT_DONE;
		}
		return LabTestResult.Status.PENDING;
	}

	/**
	 * @return the results entered for the orders, most recent first
	 */
	protected List<Obs> getResults(List<Order> orders) {
		if (orders.isEmpty()) {
			return Collections.emptyList();
		}
		return dbSessionFactory.getHibernateSessionFactory().getCurrentSession()
				.createQuery("from Obs o where o.voided = false and o.order in (:orders) order by o.obsDatetime desc, o.obsId desc",
						Obs.class)
				.setParameterList("orders", orders)
				.list();
	}

	/**
	 * @return the name of the test, question or answer as the lab results pages show it
	 */
	protected String getName(Concept concept) {
		return getDisplayName(concept);
	}

	/**
	 * @return the name of the test, question or answer as the lab results pages show it: its best short name
	 */
	public static String getDisplayName(Concept concept) {
		if (concept == null) {
			return "";
		}
		List<PihAppsUtils> utils = Context.getRegisteredComponents(PihAppsUtils.class);
		String name = utils.isEmpty() ? null : utils.get(0).getBestShortName(concept);
		return StringUtils.isBlank(name) ? concept.getDisplayString() : name;
	}

	/**
	 * @return the units of a numeric question, or null
	 */
	protected String getUnits(Concept question) {
		if (question instanceof ConceptNumeric) {
			return StringUtils.trimToNull(((ConceptNumeric) question).getUnits());
		}
		if (question.isNumeric()) {
			ConceptNumeric numeric = Context.getConceptService().getConceptNumeric(question.getConceptId());
			return numeric == null ? null : StringUtils.trimToNull(numeric.getUnits());
		}
		return null;
	}

	/**
	 * @return the value of the result as text, or null if it has none
	 */
	String getValue(Obs obs) {
		String value;
		if (obs.getValueNumeric() != null) {
			double number = obs.getValueNumeric();
			value = number == Math.rint(number) ? String.valueOf((long) number) : String.valueOf(number);
		}
		else if (obs.getValueCoded() != null) {
			value = getName(obs.getValueCoded());
		}
		else if (obs.getValueText() != null) {
			value = obs.getValueText();
		}
		else {
			value = obs.getValueAsString(Context.getLocale());
		}
		return StringUtils.trimToNull(value);
	}
}
