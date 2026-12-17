package org.openmrs.module.rwandaemr.page.controller.pathology;

import org.openmrs.module.rwandaemr.pathology.PathologyCaseKind;
import org.openmrs.module.rwandaemr.pathology.PathologyConfig;
import org.openmrs.module.rwandaemr.pathology.queue.PathologyQueueService;
import org.openmrs.ui.framework.annotation.SpringBean;
import org.openmrs.ui.framework.page.PageModel;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Cytology queue (RWA-1156): the cytopathology and peripheral blood film requests, those with a test of the cytology
 * orderables, with where each is in the lab and whether it is paid.  It is a page of its own, at
 * pathology/cytologyQueue.page, laid out as the pathology queue: it shows the pathology queue's view for cytology cases.
 */
@Controller
public class CytologyQueuePageController {

	static final String VIEW = "rwandaemr:pathology/pathologyQueue";

	public Object get(PageModel model,
					  @SpringBean PathologyQueueService pathologyQueueService,
					  @SpringBean PathologyConfig pathologyConfig,
					  @RequestParam(value = "startDate", required = false) String startDate,
					  @RequestParam(value = "endDate", required = false) String endDate,
					  @RequestParam(value = "status", required = false) String status,
					  @RequestParam(value = "paymentStatus", required = false) String paymentStatus,
					  @RequestParam(value = "test", required = false) String test,
					  @RequestParam(value = "query", required = false) String query,
					  @RequestParam(value = "inLab", required = false) String inLab,
					  @RequestParam(value = "urgent", required = false) String urgent,
					  @RequestParam(value = "export", required = false) String export) {
		Object ret = new PathologyQueuePageController().get(model, pathologyQueueService, pathologyConfig, startDate,
				endDate, status, paymentStatus, test, query, inLab, urgent, export, PathologyCaseKind.CYTOLOGY.name());
		// An Excel export is a download; anything else is the queue's view
		return ret != null ? ret : VIEW;
	}
}
