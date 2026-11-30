package com.on.ebx.privacy.rest;

import java.io.IOException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.on.ebx.privacy.identification.Identification;
import com.on.ebx.privacy.identification.PersonFinder;
import com.onwbp.adaptation.Adaptation;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.service.Session;

/**
 * The channels' entry point (customer portal, CRM, web form), then the privacy office's confirmation of an identification.
 *
 * <pre>
 * POST /ebx-privacy/rest/v1/requests                       (role PrivacyIntake)
 *   {"type": "ACCESS", "channel": "portal", "identityVerified": true, "country": "FR", "receivedAt": "2026-10-20T09:00:00",
 *    "person": {"lastName", "firstName", "email", "phone", "birthDate": "1980-04-02", "customerId"}, "notes": "…", "language": "de"}
 *   → 201 {"request", "receivedAt", "dueDate", "identification": {"status", "note", "candidates"}, "workflow"}
 *
 * POST /ebx-privacy/rest/v1/requests/{id}/identification   (role PrivacyOffice)
 *   {}                                                   search again
 *   {"link": [{"domain", "recordKey"}], "note": "…"}     confirm these records
 *   {"notFound": true, "note": "…"}                      confirm that nothing is held
 * </pre>
 *
 * The request is created (its triggers compute the due date from the receipt), the person is searched and linked when
 * there is no doubt, and the workflow PrivacyRequest is launched: a doubt becomes the task "Identify the person", and the
 * answer is always checked by a person before it is sent.
 */
public final class IntakeEndpoint
{
	private static final List<String> TYPES = Arrays.asList("ACCESS", "RECTIFICATION", "ERASURE", "RESTRICTION", "PORTABILITY", "OBJECTION",
		"CONSENT_WITHDRAWAL", "OPT_OUT_SALE", "LIMIT_SENSITIVE", "AUTOMATED_DECISION");
	private static final ObjectMapper JSON = new ObjectMapper();

	private IntakeEndpoint()
	{
	}

	static void submit(final HttpServletRequest pRequest, final HttpServletResponse pResponse, final Locale pLocale) throws IOException
	{
		final Session session = IntakeAccess.sessionOrRefuse(pRequest, pResponse);
		if (session == null)
			return;
		final Identification.Submission submission;
		try
		{
			submission = submission(JSON.readTree(pRequest.getInputStream()));
		}
		catch (final IllegalArgumentException | IOException e)
		{
			Json.answer(pResponse, 400, Json.write(Collections.singletonMap("error", e.getMessage())));
			return;
		}
		try
		{
			Json.answer(pResponse, 201, Json.write(open(session, submission, pLocale)));
		}
		catch (final RuntimeException e)
		{
			Json.answer(pResponse, 500, Json.write(Collections.singletonMap("error", e.getClass().getName() + ": " + e.getMessage())));
		}
	}

	/** Reads a submission (the body of POST /requests, or the params of the contract's request.open); refuses what is incomplete. */
	public static Identification.Submission submission(final JsonNode pBody)
	{
		if (pBody == null || !pBody.isObject())
			throw new IllegalArgumentException("the body must be a JSON object");
		final Identification.Submission submission = new Identification.Submission();
		submission.type = text(pBody, "type");
		if (submission.type == null || !TYPES.contains(submission.type))
			throw new IllegalArgumentException("type must be one of " + TYPES);
		submission.channel = text(pBody, "channel");
		submission.identityVerified = pBody.path("identityVerified").asBoolean(false);
		submission.country = text(pBody, "country");
		submission.notes = text(pBody, "notes");
		submission.receivedAt = dateTime(text(pBody, "receivedAt"));
		submission.language = text(pBody, "language");
		final JsonNode person = pBody.path("person");
		submission.person.lastName = text(person, "lastName");
		submission.person.firstName = text(person, "firstName");
		submission.person.email = text(person, "email");
		submission.person.phone = text(person, "phone");
		submission.person.birthDate = date(text(person, "birthDate"));
		submission.person.customerId = text(person, "customerId");
		if (submission.person.isEmpty())
			throw new IllegalArgumentException("person needs at least one of lastName, email, phone, customerId");
		return submission;
	}

	/** Creates the request, identifies the person, launches the workflow as the caller; answers what POST /requests answers. */
	public static Map<String, Object> open(final Session pSession, final Identification.Submission pSubmission, final Locale pLocale)
	{
		final Identification identification = new Identification(Repository.getDefault(), pSession, pLocale);
		final Adaptation created = identification.create(pSubmission, pSession.getUserReference().getUserId());
		final String id = String.valueOf(created.get(Path.parse("./id")));
		final Identification.Outcome outcome = identification.run(identification.request(id));
		final String workflow = identification.launchWorkflow(identification.request(id), pSession.getUserReference());
		final Adaptation request = identification.request(id);
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("request", id);
		final Object received = request.get(Path.parse("./receivedAt"));
		out.put("receivedAt", received instanceof java.util.Date ? new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(received) : received);
		out.put("dueDate", request.get(Path.parse("./dueDate")) == null ? null : new SimpleDateFormat("yyyy-MM-dd").format(request.getDate(Path.parse("./dueDate"))));
		out.put("identification", identification(outcome));
		out.put("workflow", workflow);
		return out;
	}

	static void identification(final String pId, final HttpServletRequest pRequest, final HttpServletResponse pResponse, final Locale pLocale) throws IOException
	{
		final Session session = IntakeAccess.officeOrRefuse(pRequest, pResponse);
		if (session == null)
			return;
		try
		{
			final JsonNode body = JSON.readTree(pRequest.getInputStream());
			final Identification identification = new Identification(Repository.getDefault(), session, pLocale);
			final Adaptation request = identification.request(pId);
			final Map<String, Object> out = new LinkedHashMap<>();
			out.put("request", pId);
			final String note = text(body, "note");
			if (body != null && body.path("notFound").asBoolean(false))
			{
				identification.confirmNotFound(request, note);
				out.put("status", "CONFIRMED");
				out.put("subject", null);
			}
			else if (body != null && body.path("link").isArray() && body.path("link").size() > 0)
			{
				final List<Identification.Choice> choices = new ArrayList<>();
				for (final JsonNode item : body.path("link"))
					choices.add(new Identification.Choice(text(item, "domain"), text(item, "recordKey"),
						note == null ? "confirmed by " + session.getUserReference().getUserId() : note));
				out.put("subject", identification.link(request, choices, "CONFIRMED",
					note == null ? "Confirmed by " + session.getUserReference().getUserId() : note));
				out.put("status", "CONFIRMED");
			}
			else
				out.put("identification", identification(identification.run(request)));
			Json.answer(pResponse, 200, Json.write(out));
		}
		catch (final IllegalArgumentException e)
		{
			Json.answer(pResponse, 404, Json.write(Collections.singletonMap("error", e.getMessage())));
		}
		catch (final RuntimeException e)
		{
			Json.answer(pResponse, 500, Json.write(Collections.singletonMap("error", e.getClass().getName() + ": " + e.getMessage())));
		}
	}

	private static Map<String, Object> identification(final Identification.Outcome pOutcome)
	{
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("status", pOutcome.status);
		out.put("note", pOutcome.note);
		out.put("subject", pOutcome.subjectId);
		final List<Object> candidates = new ArrayList<>();
		for (final PersonFinder.Candidate c : pOutcome.candidates)
		{
			final Map<String, Object> m = new LinkedHashMap<>();
			m.put("domain", c.domain);
			m.put("recordKey", c.recordKey);
			m.put("confidence", c.confidence);
			m.put("matched", c.matched);
			m.put("conflicts", c.conflicts);
			candidates.add(m);
		}
		out.put("candidates", candidates);
		return out;
	}

	private static String text(final JsonNode pNode, final String pField)
	{
		if (pNode == null)
			return null;
		final JsonNode value = pNode.get(pField);
		return value == null || value.isNull() || value.asText().trim().isEmpty() ? null : value.asText().trim();
	}

	private static Date date(final String pText)
	{
		if (pText == null)
			return null;
		try
		{
			return new SimpleDateFormat("yyyy-MM-dd").parse(pText);
		}
		catch (final ParseException e)
		{
			throw new IllegalArgumentException("birthDate must be yyyy-MM-dd");
		}
	}

	private static Date dateTime(final String pText)
	{
		if (pText == null)
			return null;
		try
		{
			return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").parse(pText);
		}
		catch (final ParseException e)
		{
			throw new IllegalArgumentException("receivedAt must be yyyy-MM-ddTHH:mm:ss");
		}
	}
}
