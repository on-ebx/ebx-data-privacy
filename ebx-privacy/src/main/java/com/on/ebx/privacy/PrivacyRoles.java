package com.on.ebx.privacy;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import com.orchestranetworks.service.Profile;
import com.orchestranetworks.service.Session;

/**
 * Who may do what in ebx-privacy: the services, the contract's operations and the reports check here, in one place.
 * The data itself (which table a profile reads, writes or does not see) is the data model's permissions extension
 * (tools/security/permissions.py); this class guards the actions that write with all privileges once allowed.
 * <p>
 * The roles: PrivacyOffice (the DPO's office: everything), PrivacyLegal (the lawyer: decisions, breaches, reports),
 * PrivacyAgent (customer service: takes requests, identifies the person, prepares the access dossier), PrivacyAuditor
 * (reads everything, changes nothing), PrivacyIntake (a channel's technical account: the contract only). An EBX
 * administrator may do everything.
 */
public final class PrivacyRoles
{
	public static final String OFFICE = "PrivacyOffice";
	public static final String LEGAL = "PrivacyLegal";
	public static final String AGENT = "PrivacyAgent";
	public static final String AUDITOR = "PrivacyAuditor";
	public static final String INTAKE = "PrivacyIntake";
	public static final List<String> ALL = Collections.unmodifiableList(Arrays.asList(OFFICE, LEGAL, AGENT, AUDITOR, INTAKE));

	/** An action and the roles allowed to take it (an administrator always is). */
	public enum Capability
	{
		ERASE(OFFICE),
		IDENTIFY(OFFICE, AGENT),
		ACCESS_DOSSIER(OFFICE, LEGAL, AGENT),
		VIEW_BREACHES(OFFICE, LEGAL, AUDITOR),
		HANDLE_BREACHES(OFFICE, LEGAL),
		REPORTS(OFFICE, LEGAL, AUDITOR),
		ANALYSE_DOMAIN(OFFICE),
		MAINTENANCE(OFFICE),
		/** The domains' operations of the contract: persons, consents, holds, requests, external systems' reports. */
		DOMAIN_CONTRACT(OFFICE, INTAKE),
		/** Opening a request (the intake endpoint, request.open). */
		SUBMIT_REQUEST(OFFICE, AGENT, INTAKE),
		/** Sending the person a code and checking it (identity.challenge, identity.verify). */
		VERIFY_IDENTITY(OFFICE, AGENT, INTAKE);

		private final Set<String> roles;

		Capability(final String... pRoles)
		{
			this.roles = Collections.unmodifiableSet(new java.util.HashSet<>(Arrays.asList(pRoles)));
		}

		public Set<String> roles()
		{
			return this.roles;
		}
	}

	private PrivacyRoles()
	{
	}

	public static boolean can(final Session pSession, final Capability pCapability)
	{
		if (pSession == null)
			return false;
		if (pSession.isUserInRole(Profile.ADMINISTRATOR))
			return true;
		for (final String role : pCapability.roles())
			if (pSession.isUserInRole(Profile.forSpecificRole(role)))
				return true;
		return false;
	}

	/** What the session may do, for the "who am I" answers and the tests. */
	public static Set<Capability> capabilities(final Session pSession)
	{
		final Set<Capability> out = EnumSet.noneOf(Capability.class);
		for (final Capability capability : Capability.values())
			if (can(pSession, capability))
				out.add(capability);
		return out;
	}

	/** "the role PrivacyOffice or PrivacyLegal is required" */
	public static String required(final Capability pCapability)
	{
		return "the role " + String.join(" or ", new java.util.TreeSet<>(pCapability.roles())) + " (or an administrator) is required";
	}
}
