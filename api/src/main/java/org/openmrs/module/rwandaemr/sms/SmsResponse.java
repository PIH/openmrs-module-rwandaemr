package org.openmrs.module.rwandaemr.sms;

import lombok.Data;

@Data
public class SmsResponse {

	private boolean success;
	private Integer responseCode;
	private String responseBody;
	private String providerMessageId;
	private String errorMessage;
	private String requestPayload;
}
