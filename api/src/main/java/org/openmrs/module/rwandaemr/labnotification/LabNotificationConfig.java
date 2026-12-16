package org.openmrs.module.rwandaemr.labnotification;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.util.ConfigUtil;
import org.springframework.stereotype.Component;

/**
 * Lab result notification settings. The SMS itself is sent through the rbcmessaging module, whose
 * rbcmessaging.gateway setting (fdibiz or intouch) chooses the SMS gateway for the whole server.
 */
@Component
public class LabNotificationConfig {

	public static final String ENABLED_PROPERTY = "rwandaemr.labNotification.enabled";
	/** When true, an SMS is also sent automatically each time a lab order is completed (one SMS per order). */
	public static final String AUTO_SEND_PROPERTY = "rwandaemr.labNotification.autoSend";
	public static final String MESSAGE_TEMPLATE_PROPERTY = "rwandaemr.labNotification.messageTemplate";

	public static final String DEFAULT_MESSAGE_TEMPLATE =
			"{patientName}. Ibisubizo by'ibizamini byawe byabonetse. Wasubira aho muganga wagusuzumye akorera.";

	public boolean isEnabled() {
		return getBoolean(ENABLED_PROPERTY, false);
	}

	public boolean isAutoSendEnabled() {
		return getBoolean(AUTO_SEND_PROPERTY, false);
	}

	public String getMessageTemplate() {
		return getString(MESSAGE_TEMPLATE_PROPERTY, DEFAULT_MESSAGE_TEMPLATE);
	}

	protected String getString(String propertyName, String defaultValue) {
		String value = ConfigUtil.getProperty(propertyName);
		return StringUtils.isBlank(value) ? defaultValue : value.trim();
	}

	protected boolean getBoolean(String propertyName, boolean defaultValue) {
		String value = ConfigUtil.getProperty(propertyName);
		return StringUtils.isBlank(value) ? defaultValue : Boolean.parseBoolean(value.trim());
	}
}
