package com.on.ebx.privacy.rest;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.service.Session;

/**
 * POST /ebx-privacy/rest/v1/domains/{code}/analysis[?apply=true]: the proposals for a registered domain (tables linked to
 * the person, personal fields with category and anonymization rule); with apply=true they are written. Loopback and
 * EBX administrator only (the screen for the DPO is a user service).
 */
@WebServlet("/rest/v1/domains/*")
public final class DomainAnalysisServlet extends HttpServlet
{
	private static final long serialVersionUID = 1L;

	@Override
	protected void doPost(final HttpServletRequest pRequest, final HttpServletResponse pResponse) throws IOException
	{
		final Session session = AdminAccess.sessionOrRefuse(pRequest, pResponse);
		if (session == null)
			return;
		final String path = pRequest.getPathInfo() == null ? "" : pRequest.getPathInfo();
		if (!path.matches("/[^/]+/analysis"))
		{
			Json.answer(pResponse, 404, "{\"error\":\"expected /rest/v1/domains/{code}/analysis\"}");
			return;
		}
		final String code = path.substring(1, path.indexOf("/analysis"));
		try
		{
			final DomainAnalyzer analyzer = new DomainAnalyzer(Repository.getDefault(), session);
			final List<DomainAnalyzer.TableProposal> proposals = analyzer.analyse(code);
			final Map<String, Object> out = new LinkedHashMap<>();
			out.put("domain", code);
			final List<Object> tables = new ArrayList<>();
			for (final DomainAnalyzer.TableProposal table : proposals)
			{
				final Map<String, Object> t = new LinkedHashMap<>();
				t.put("tablePath", table.tablePath);
				t.put("pathToSubject", table.pathToSubject);
				t.put("historized", table.historized);
				final List<Object> fields = new ArrayList<>();
				for (final DomainAnalyzer.FieldProposal field : table.fields)
				{
					final Map<String, Object> f = new LinkedHashMap<>();
					f.put("fieldPath", field.fieldPath);
					f.put("category", field.category);
					f.put("rule", field.rule);
					f.put("status", field.status);
					f.put("tags", field.tags);
					fields.add(f);
				}
				t.put("fields", fields);
				tables.add(t);
			}
			out.put("tables", tables);
			if ("true".equals(pRequest.getParameter("apply")))
				out.put("applied", analyzer.apply(code, proposals));
			Json.answer(pResponse, 200, Json.write(out));
		}
		catch (final IllegalArgumentException e)
		{
			Json.answer(pResponse, 404, Json.write(java.util.Collections.singletonMap("error", e.getMessage())));
		}
		catch (final RuntimeException e)
		{
			Json.answer(pResponse, 500, Json.write(java.util.Collections.singletonMap("error", e.getClass().getName() + ": " + e.getMessage())));
		}
	}
}
