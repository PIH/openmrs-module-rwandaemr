package org.openmrs.module.rwandaemr.sms;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SmsGatewayConfigTest {

	private final SmsGatewayConfig config = new SmsGatewayConfig();

	@After
	public void tearDown() {
		clear(SmsGatewayConfig.POST_URL_PROPERTY);
		clear(SmsGatewayConfig.USERNAME_PROPERTY);
		clear(SmsGatewayConfig.PASSWORD_PROPERTY);
		clear(SmsGatewayConfig.SENDER_PROPERTY);
		clear(SmsGatewayConfig.CODING_PROPERTY);
		clear(SmsGatewayConfig.DLR_URL_PROPERTY);
		clear(SmsGatewayConfig.DLR_LEVEL_PROPERTY);
		clear("rwandaemr.labNotification.intouch.url");
		clear("rwandaemr.labNotification.intouch.username");
		clear("rwandaemr.labNotification.intouch.password");
		clear("rwandaemr.labNotification.intouch.sender");
		clear("rwandaemr.labNotification.intouch.coding");
		clear("rwandaemr.labNotification.intouch.dlrUrl");
		clear("rwandaemr.labNotification.intouch.dlrLevel");
	}

	@Test
	public void shouldPreferSharedSmsProperties() {
		System.setProperty(SmsGatewayConfig.POST_URL_PROPERTY, "http://sms.example/send");
		System.setProperty(SmsGatewayConfig.USERNAME_PROPERTY, "shared-user");
		System.setProperty(SmsGatewayConfig.PASSWORD_PROPERTY, "shared-password");
		System.setProperty(SmsGatewayConfig.SENDER_PROPERTY, "RwandaEMR");
		System.setProperty(SmsGatewayConfig.CODING_PROPERTY, "8");
		System.setProperty(SmsGatewayConfig.DLR_URL_PROPERTY, "http://sms.example/dlr");
		System.setProperty(SmsGatewayConfig.DLR_LEVEL_PROPERTY, "3");
		System.setProperty("rwandaemr.labNotification.intouch.username", "legacy-user");

		assertEquals("http://sms.example/send", config.getIntouchUrl());
		assertEquals("shared-user", config.getUsername());
		assertEquals("shared-password", config.getPassword());
		assertEquals("RwandaEMR", config.getSender());
		assertEquals("8", config.getCoding());
		assertEquals("http://sms.example/dlr", config.getDlrUrl());
		assertEquals("3", config.getDlrLevel());
		assertTrue(config.hasRequiredSettings());
	}

	@Test
	public void shouldFallBackToLegacyLabNotificationProperties() {
		System.setProperty("rwandaemr.labNotification.intouch.url", "http://legacy.example/send");
		System.setProperty("rwandaemr.labNotification.intouch.username", "legacy-user");
		System.setProperty("rwandaemr.labNotification.intouch.password", "legacy-password");
		System.setProperty("rwandaemr.labNotification.intouch.sender", "LegacySender");

		assertEquals("http://legacy.example/send", config.getIntouchUrl());
		assertEquals("legacy-user", config.getUsername());
		assertEquals("legacy-password", config.getPassword());
		assertEquals("LegacySender", config.getSender());
		assertTrue(config.hasRequiredSettings());
	}

	private void clear(String propertyName) {
		System.clearProperty(propertyName);
	}
}
