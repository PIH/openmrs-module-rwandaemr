/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.rwandaemr.integration.insurance;

import org.apache.commons.lang3.StringUtils;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openmrs.api.db.hibernate.DbSessionFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;

public class HibernateRhipInsuranceDao implements RhipInsuranceDao {

	private DbSessionFactory sessionFactory;

	public void setSessionFactory(DbSessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	private Session session() {
		return sessionFactory.getHibernateSessionFactory().getCurrentSession();
	}

	@Override
	public RhipApprovalRequestLogEntry getApprovalRequest(Integer id) {
		if (id == null) {
			return null;
		}
		RhipApprovalRequestLogEntry entry = session().get(RhipApprovalRequestLogEntry.class, id);
		return entry == null || Boolean.TRUE.equals(entry.getVoided()) ? null : entry;
	}

	@Override
	public RhipApprovalRequestLogEntry saveApprovalRequest(RhipApprovalRequestLogEntry entry) {
		session().saveOrUpdate(entry);
		return entry;
	}

	@Override
	public List<RhipApprovalRequestLogEntry> getRecentApprovalRequests(Integer patientId, int limit) {
		Query<RhipApprovalRequestLogEntry> query = session().createQuery("from RhipApprovalRequestLogEntry e "
				+ "where e.voided = false" + (patientId == null ? "" : " and e.patientId = :patientId")
				+ " order by e.dateCreated desc, e.id desc", RhipApprovalRequestLogEntry.class);
		if (patientId != null) {
			query.setParameter("patientId", patientId);
		}
		query.setMaxResults(limit);
		return query.list();
	}

	@Override
	public List<RhipApprovalRequestLogEntry> getApprovalRequestsByVisitReference(String visitReferenceNumber,
	                                                                             Collection<String> excludedStatuses) {
		if (StringUtils.isBlank(visitReferenceNumber)) {
			return new ArrayList<RhipApprovalRequestLogEntry>();
		}
		return session().createQuery("from RhipApprovalRequestLogEntry e where e.voided = false "
						+ "and e.visitReferenceNumber = :visitReferenceNumber and upper(e.approvalStatus) not in (:excluded) "
						+ "order by e.dateCreated asc, e.id asc", RhipApprovalRequestLogEntry.class)
				.setParameter("visitReferenceNumber", visitReferenceNumber.trim())
				.setParameterList("excluded", excludedStatuses)
				.list();
	}

	@Override
	public List<RhipApprovalRequestLogEntry> getApprovalRequestsByApprovalCode(String approvalCode) {
		if (StringUtils.isBlank(approvalCode)) {
			return new ArrayList<RhipApprovalRequestLogEntry>();
		}
		return session().createQuery("from RhipApprovalRequestLogEntry e where e.voided = false "
						+ "and e.approvalCode = :approvalCode order by e.dateCreated asc, e.id asc", RhipApprovalRequestLogEntry.class)
				.setParameter("approvalCode", approvalCode.trim())
				.list();
	}

	@Override
	public List<RhipApprovalRequestLogEntry> getApprovalRequestsToCheck(Collection<String> statuses, Date requestedSince,
	                                                                    int limit) {
		Query<RhipApprovalRequestLogEntry> query = session().createQuery("from RhipApprovalRequestLogEntry e "
				+ "where e.voided = false and upper(e.approvalStatus) in (:statuses) "
				+ "and e.approvalCode is not null and e.approvalCode <> '' "
				+ "and coalesce(e.dateRequested, e.dateCreated) >= :since "
				+ "order by coalesce(e.lastStatusCheck, e.dateCreated) asc, e.id asc", RhipApprovalRequestLogEntry.class);
		query.setParameterList("statuses", statuses);
		query.setParameter("since", requestedSince);
		query.setMaxResults(limit);
		return query.list();
	}

	@Override
	public MmiPatientReceptionLogEntry saveReception(MmiPatientReceptionLogEntry entry) {
		session().saveOrUpdate(entry);
		return entry;
	}

	@Override
	public List<MmiPatientReceptionLogEntry> getSuccessfulReceptions(Integer visitId, String receptionNumber,
	                                                                String insuranceCardNo, Date createdFrom,
	                                                                Date createdBefore, int limit) {
		StringBuilder hql = new StringBuilder("from MmiPatientReceptionLogEntry r where r.voided = false "
				+ "and r.status = :status and r.receptionNumber is not null and r.receptionNumber <> ''");
		if (visitId != null) {
			hql.append(" and r.visitId = :visitId");
		}
		if (StringUtils.isNotBlank(receptionNumber)) {
			hql.append(" and r.receptionNumber = :receptionNumber");
		}
		if (StringUtils.isNotBlank(insuranceCardNo)) {
			hql.append(" and (r.insuranceCardNo = :insuranceCardNo or r.patientIdentifier = :insuranceCardNo)");
		}
		if (createdFrom != null) {
			hql.append(" and r.dateCreated >= :createdFrom");
		}
		if (createdBefore != null) {
			hql.append(" and r.dateCreated < :createdBefore");
		}
		hql.append(" order by r.dateCreated desc, r.id desc");
		Query<MmiPatientReceptionLogEntry> query = session().createQuery(hql.toString(), MmiPatientReceptionLogEntry.class);
		query.setParameter("status", MmiPatientReceptionLogEntry.STATUS_SUCCESS);
		if (visitId != null) {
			query.setParameter("visitId", visitId);
		}
		if (StringUtils.isNotBlank(receptionNumber)) {
			query.setParameter("receptionNumber", receptionNumber.trim());
		}
		if (StringUtils.isNotBlank(insuranceCardNo)) {
			query.setParameter("insuranceCardNo", insuranceCardNo.trim());
		}
		if (createdFrom != null) {
			query.setParameter("createdFrom", createdFrom);
		}
		if (createdBefore != null) {
			query.setParameter("createdBefore", createdBefore);
		}
		if (limit > 0) {
			query.setMaxResults(limit);
		}
		return query.list();
	}
}
