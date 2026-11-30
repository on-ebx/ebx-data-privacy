package com.on.ebx.privacy.rest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.on.ebx.privacy.PrivacyRoles;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.service.Profile;
import com.orchestranetworks.service.Session;

/**
 * Guard of the intake endpoint, called by the channels (customer portal, CRM, web form): HTTP Basic credentials of an EBX
 * user holding the role {@value #ROLE} (or PrivacyOffice, or an administrator). Not restricted to loopback callers: a
 * portal calls from another host. Answers the refusal itself and returns null when refused.
 */
public final class IntakeAccess
{
	public static final String ROLE = "PrivacyIntake";
	public static final String OFFICE = "PrivacyOffice";

	private IntakeAccess()
	{
	}

	public static Session sessionOrRefuse(final HttpServletRequest pRequest, final HttpServletResponse pResponse) throws IOException
	{
		return check(pRequest, pResponse, PrivacyRoles.Capability.SUBMIT_REQUEST);
	}

	/** Any EBX user (the contract checks each operation's capability itself); null and a 401 otherwise. */
	public static Session authenticatedOrRefuse(final HttpServletRequest pRequest, final HttpServletResponse pResponse) throws IOException
	{
		final Session session = sessionOf(Repository.getDefault(), pRequest.getHeader("Authorization"));
		if (session == null)
		{
			pResponse.setHeader("WWW-Authenticate", "Basic realm=\"ebx-privacy\"");
			Json.answer(pResponse, 401, "{\"error\":\"EBX credentials are required\"}");
		}
		return session;
	}

	/** The privacy office's own calls (confirming an identification): PrivacyOffice or an administrator, not the channels. */
	public static Session officeOrRefuse(final HttpServletRequest pRequest, final HttpServletResponse pResponse) throws IOException
	{
		return check(pRequest, pResponse, PrivacyRoles.Capability.IDENTIFY);
	}

	private static Session check(final HttpServletRequest pRequest, final HttpServletResponse pResponse, final PrivacyRoles.Capability pCapability)
		throws IOException
	{
		final Session session = sessionOf(Repository.getDefault(), pRequest.getHeader("Authorization"));
		if (!PrivacyRoles.can(session, pCapability))
		{
			pResponse.setHeader("WWW-Authenticate", "Basic realm=\"ebx-privacy\"");
			Json.answer(pResponse, session == null ? 401 : 403, "{\"error\":\"" + PrivacyRoles.required(pCapability) + "\"}");
			return null;
		}
		return session;
	}

	private static Session sessionOf(final Repository pRepository, final String pAuthorization)
	{
		if (pAuthorization == null || !pAuthorization.regionMatches(true, 0, "Basic ", 0, 6))
			return null;
		final String decoded = new String(Base64.getDecoder().decode(pAuthorization.substring(6).trim()), StandardCharsets.UTF_8);
		final int colon = decoded.indexOf(':');
		if (colon < 0)
			return null;
		try
		{
			return pRepository.createSessionFromLoginPassword(decoded.substring(0, colon), decoded.substring(colon + 1));
		}
		catch (final Exception e)
		{
			return null;
		}
	}
}
