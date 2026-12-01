package org.openmrs.module.rwandaemr.labnotification;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
public class LabNotificationResult {

	private boolean success;
	private String status;
	private String message;
	private String providerMessageId;
	private String patientUuid;
	private String phoneNumber;
	private String responseBody;
	/** Orders that were included in the SMS */
	private List<String> orderUuids = new ArrayList<>();
	/** Orders that were left out of the SMS, with the reason */
	private Map<String, String> skippedOrders = new LinkedHashMap<>();
}
