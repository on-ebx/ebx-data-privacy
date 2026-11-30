package com.on.ebx.privacy.rest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.service.Profile;
import com.orchestranetworks.service.Session;

/**
 * Guards of the module's technical endpoints: loopback callers only, HTTP Basic credentials of an EBX administrator
 * (public {@link Repository#createSessionFromLoginPassword}). Answers the refusal itself and returns null when refused.
 */
public final class AdminAccess
{
	private AdminAccess()
	{
	}

	public static Session sessionOrRefuse(final HttpServletRequest pRequest, final HttpServletResponse pResponse) throws IOException
	{
		if (!isLoopback(pRequest.getRemoteAddr()))
		{
			Json.answer(pResponse, 403, "{\"error\":\"loopback callers only\"}");
			return null;
		}
		final Session session = sessionOf(Repository.getDefault(), pRequest.getHeader("Authorization"));
		if (session == null || !session.isUserInRole(Profile.ADMINISTRATOR))
		{
			pResponse.setHeader("WWW-Authenticate", "Basic realm=\"ebx-privacy\"");
			Json.answer(pResponse, 401, "{\"error\":\"an EBX administrator is required\"}");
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

	private static boolean isLoopback(final String pAddress)
	{
		return "127.0.0.1".equals(pAddress) || "0:0:0:0:0:0:0:1".equals(pAddress) || "::1".equals(pAddress);
	}
}
