package com.on.ebx.privacy.rest;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.on.ebx.privacy.erasure.ErasureEngine;
import com.on.ebx.privacy.requests.AccessDossier;
import com.onwbp.adaptation.Adaptation;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.service.Session;

/**
 * POST /ebx-privacy/rest/v1/requests/{id}/access-dossier[?save=true][&lang=en]: the answer to a right of access, built
 * from the register; with save=true it is written into the request's "Answer to the person".
 * POST /ebx-privacy/rest/v1/requests/{id}/erasure[?execute=true][&lang=en]: the erasure plan of an erasure request
 * (tables, fields, rules, legal holds); with execute=true it is carried out and traced.
 * Loopback and EBX administrator only (the DPO's screens are the record services "Access dossier" and "Erasure").
 * POST /ebx-privacy/rest/v1/requests and /requests/{id}/identification: see {@link IntakeEndpoint} (channels, PrivacyIntake role).
 */
@WebServlet("/rest/v1/requests/*")
public final class RequestServlet extends HttpServlet
{
	private static final long serialVersionUID = 1L;

	@Override
	protected void doPost(final HttpServletRequest pRequest, final HttpServletResponse pResponse) throws IOException
	{
		final String path = pRequest.getPathInfo() == null ? "" : pRequest.getPathInfo();
		final Locale locale = pRequest.getParameter("lang") == null ? Locale.FRENCH : Locale.forLanguageTag(pRequest.getParameter("lang"));
		if (path.isEmpty() || "/".equals(path))
		{
			IntakeEndpoint.submit(pRequest, pResponse, locale);
			return;
		}
		if (path.matches("/[^/]+/identification"))
		{
			IntakeEndpoint.identification(path.substring(1, path.indexOf("/identification")), pRequest, pResponse, locale);
			return;
		}
		final Session session = AdminAccess.sessionOrRefuse(pRequest, pResponse);
		if (session == null)
			return;
		if (path.matches("/[^/]+/erasure"))
		{
			erasure(path.substring(1, path.indexOf("/erasure")), "true".equals(pRequest.getParameter("execute")), locale, session, pResponse);
			return;
		}
		if (!path.matches("/[^/]+/access-dossier"))
		{
			Json.answer(pResponse, 404, "{\"error\":\"expected /rest/v1/requests/{id}/access-dossier or /erasure\"}");
			return;
		}
		final String id = path.substring(1, path.indexOf("/access-dossier"));
		try
		{
			final AccessDossier dossier = new AccessDossier(Repository.getDefault(), session, locale);
			// ?lang= chosen by the caller wins; otherwise the dossier speaks the person's language
			if (pRequest.getParameter("lang") != null)
				dossier.fixedLanguage();
			final Adaptation request = dossier.request(id);
			final List<AccessDossier.Section> sections = dossier.build(request);
			final String text = dossier.text(sections);
			final Map<String, Object> out = AccessDossier.toMap(sections);
			out.put("request", id);
			out.put("text", text);
			if ("true".equals(pRequest.getParameter("save")))
			{
				dossier.save(request, text);
				out.put("saved", true);
			}
			Json.answer(pResponse, 200, Json.write(out));
		}
		catch (final IllegalArgumentException e)
		{
			Json.answer(pResponse, 404, Json.write(Collections.singletonMap("error", e.getMessage())));
		}
		catch (final com.on.ebx.privacy.identity.IdentityChecks.NotVerified e)
		{
			final Map<String, Object> refused = new java.util.LinkedHashMap<>();
			refused.put("error", e.getMessage());
			refused.put("code", "IDENTITY_NOT_VERIFIED");
			Json.answer(pResponse, 409, Json.write(refused));
		}
		catch (final RuntimeException e)
		{
			Json.answer(pResponse, 500, Json.write(Collections.singletonMap("error", e.getClass().getName() + ": " + e.getMessage())));
		}
	}

	private static void erasure(final String pId, final boolean pExecute, final Locale pLocale, final Session pSession, final HttpServletResponse pResponse)
		throws IOException
	{
		try
		{
			final ErasureEngine engine = new ErasureEngine(Repository.getDefault(), pSession, pLocale);
			final Adaptation request = engine.request(pId);
			final ErasureEngine.Plan plan = engine.plan(request);
			if (pExecute && engine.alreadyRun(request))
			{
				Json.answer(pResponse, 409, Json.write(Collections.singletonMap("error", "request " + pId + " has already been carried out")));
				return;
			}
			Json.answer(pResponse, 200, Json.write(ErasureEngine.toMap(plan, pExecute ? engine.execute(request, plan) : null)));
		}
		catch (final IllegalArgumentException e)
		{
			Json.answer(pResponse, 404, Json.write(Collections.singletonMap("error", e.getMessage())));
		}
		catch (final com.on.ebx.privacy.identity.IdentityChecks.NotVerified e)
		{
			final Map<String, Object> refused = new java.util.LinkedHashMap<>();
			refused.put("error", e.getMessage());
			refused.put("code", "IDENTITY_NOT_VERIFIED");
			Json.answer(pResponse, 409, Json.write(refused));
		}
		catch (final RuntimeException e)
		{
			Json.answer(pResponse, 500, Json.write(Collections.singletonMap("error", e.getClass().getName() + ": " + e.getMessage())));
		}
	}
}
