package org.openmrs.module.rwandaemr.pathology;

import org.openmrs.Encounter;
import org.openmrs.Obs;
import org.openmrs.Voidable;
import org.openmrs.User;
import org.openmrs.annotation.Handler;
import org.openmrs.api.handler.VoidHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Date;

/**
 * Refuses to void an encounter or obs of a signed out pathology report, see {@link PathologyReportLock}
 */
@Component
@Handler(supports = { Encounter.class, Obs.class })
public class PathologyReportLockVoidHandler implements VoidHandler<Voidable> {

	private final PathologyReportLock lock;

	public PathologyReportLockVoidHandler(@Autowired PathologyReportLock lock) {
		this.lock = lock;
	}

	@Override
	public void handle(Voidable object, User user, Date date, String other) {
		lock.checkNotLocked(object);
	}
}
