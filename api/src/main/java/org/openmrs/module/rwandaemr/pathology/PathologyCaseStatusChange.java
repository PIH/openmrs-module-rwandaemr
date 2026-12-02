package org.openmrs.module.rwandaemr.pathology;

import lombok.Getter;
import lombok.Setter;
import org.openmrs.BaseOpenmrsData;
import org.openmrs.User;

import java.util.Date;

/**
 * A case moved to a status: by whom, when, and the reason given for a rejection.  The changes of a case are its history,
 * and are never changed.
 */
@Getter
@Setter
public class PathologyCaseStatusChange extends BaseOpenmrsData {

	private Integer pathologyCaseStatusId;

	private PathologyCase pathologyCase;

	private PathologyStatus status;

	private String reason;

	public PathologyCaseStatusChange() {
	}

	public PathologyCaseStatusChange(PathologyCase pathologyCase, PathologyStatus status, String reason) {
		this.pathologyCase = pathologyCase;
		this.status = status;
		this.reason = reason;
	}

	/**
	 * A change made by the given user at the given date, as read from the history
	 */
	public PathologyCaseStatusChange(PathologyStatus status, String reason, User user, Date date) {
		this.status = status;
		this.reason = reason;
		setCreator(user);
		setDateCreated(date);
	}

	@Override
	public Integer getId() {
		return pathologyCaseStatusId;
	}

	@Override
	public void setId(Integer id) {
		this.pathologyCaseStatusId = id;
	}

	/**
	 * @return the id of the user who moved the case
	 */
	public Integer getUserId() {
		return getCreator() == null ? null : getCreator().getUserId();
	}

	public Date getDate() {
		return getDateCreated();
	}
}
