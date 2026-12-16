package org.openmrs.module.rwandaemr.page.controller.patient;

import org.openmrs.Patient;
import org.openmrs.api.context.Context;
import org.openmrs.module.emrapi.patient.PatientDomainWrapper;
import org.openmrs.module.rwandaemr.pathology.PathologyCaseKind;
import org.openmrs.module.rwandaemr.pathology.PathologyConfig;
import org.openmrs.module.rwandaemr.pathology.queue.PathologyQueueRow;
import org.openmrs.module.rwandaemr.pathology.queue.PathologyQueueService;
import org.openmrs.ui.framework.annotation.InjectBeans;
import org.openmrs.ui.framework.annotation.SpringBean;
import org.openmrs.ui.framework.page.PageModel;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The pathology requests of a patient, with where each is in the lab, and the way to request a new one with the pathology
 * request form, as the radiology orders page does for radiology
 */
public class PathologyOrdersPageController {

	public void get(PageModel model,
					@InjectBeans PatientDomainWrapper patientDomainWrapper,
					@RequestParam(value = "patientId") Patient patient,
					@SpringBean PathologyQueueService pathologyQueueService,
					@SpringBean PathologyConfig pathologyConfig) {

		patientDomainWrapper.setPatient(patient);
		// Clinicians only see a report once a pathologist has signed it out; the lab sees it while it is entered
		model.addAttribute("canSeeUnsignedReports", Context.hasPrivilege(PathologyConfig.PRIVILEGE_PROCESS_SPECIMENS)
				|| Context.hasPrivilege(PathologyConfig.PRIVILEGE_SIGN_OUT));
		model.addAttribute("patient", patientDomainWrapper);
		model.addAttribute("requestForm", pathologyConfig.getRequestFormResource());
		// Cytology and peripheral blood film requests are made from this page too, with their own form
		model.addAttribute("cytologyRequestForm", pathologyConfig.getRequestFormResource(PathologyCaseKind.CYTOLOGY));
		model.addAttribute("canSeeQueue", Context.hasPrivilege(PathologyConfig.PRIVILEGE_VIEW_QUEUE));

		// Most recent first
		List<PathologyQueueRow> requests = new ArrayList<PathologyQueueRow>(pathologyQueueService.getRequests(patient));
		Collections.reverse(requests);
		model.addAttribute("requests", requests);
	}
}
