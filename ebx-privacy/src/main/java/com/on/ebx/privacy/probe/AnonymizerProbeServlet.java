package com.on.ebx.privacy.probe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationHome;
import com.onwbp.adaptation.AdaptationName;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.PrimaryKey;
import com.orchestranetworks.instance.HomeKey;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.instance.RepositoryAnonymizer;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.service.ProcedureResult;
import com.orchestranetworks.service.Profile;
import com.orchestranetworks.service.ProgrammaticService;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.service.ValueContextForUpdate;

/**
 * Lot 0 probe: runs {@link RepositoryAnonymizer#anonymizeHistory} on one record key, so that the history can be read
 * back over Data Services before and after. Throwaway code, never meant for real data.
 *
 * <pre>POST /ebx-privacy/probe/anonymize-history?dataspace=X&amp;dataset=Y&amp;table=/root/T&amp;key=1&amp;fields=./a,./b&amp;value=ANON</pre>
 *
 * Guards: loopback callers only, HTTP Basic credentials of an EBX administrator (public
 * {@link Repository#createSessionFromLoginPassword}). The answer carries counts and timings, never field values.
 */
@WebServlet("/probe/anonymize-history")
public final class AnonymizerProbeServlet extends HttpServlet
{
	private static final long serialVersionUID = 1L;

	@Override
	protected void doPost(final HttpServletRequest pRequest, final HttpServletResponse pResponse) throws IOException
	{
		pResponse.setContentType("application/json");
		pResponse.setCharacterEncoding("UTF-8");
		if (!isLoopback(pRequest.getRemoteAddr()))
		{
			answer(pResponse, 403, "{\"error\":\"loopback callers only\"}");
			return;
		}
		final Repository repository = Repository.getDefault();
		final Session session = sessionOf(repository, pRequest.getHeader("Authorization"));
		if (session == null || !session.isUserInRole(Profile.ADMINISTRATOR))
		{
			pResponse.setHeader("WWW-Authenticate", "Basic realm=\"ebx-privacy\"");
			answer(pResponse, 401, "{\"error\":\"an EBX administrator is required\"}");
			return;
		}
		final String dataspace = pRequest.getParameter("dataspace");
		final String datasetName = pRequest.getParameter("dataset");
		final String tablePath = pRequest.getParameter("table");
		final String key = pRequest.getParameter("key");
		final String fieldList = pRequest.getParameter("fields");
		final String value = pRequest.getParameter("value") == null ? "ANON" : pRequest.getParameter("value");
		if (dataspace == null || datasetName == null || tablePath == null || key == null || fieldList == null)
		{
			answer(pResponse, 400, "{\"error\":\"dataspace, dataset, table, key and fields are required\"}");
			return;
		}
		final AdaptationHome home = repository.lookupHome(HomeKey.forBranchName(dataspace));
		final Adaptation dataset = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(datasetName));
		if (dataset == null)
		{
			answer(pResponse, 404, "{\"error\":\"dataset not found\"}");
			return;
		}
		final AdaptationTable table = dataset.getTable(Path.parse(tablePath));
		// each entry: "./path" (takes `value`) or "./path=literal", parsed with the field's own type (a date, a number...)
		final List<Path> fields = new ArrayList<>();
		final List<Object> values = new ArrayList<>();
		try
		{
			for (final String entry : fieldList.split(","))
			{
				final int eq = entry.indexOf('=');
				final Path path = Path.parse((eq < 0 ? entry : entry.substring(0, eq)).trim());
				final String literal = eq < 0 ? value : entry.substring(eq + 1).trim();
				fields.add(path);
				values.add(table.getTableOccurrenceRootNode().getNode(path).parseXsString(literal));
			}
		}
		catch (final Exception e)
		{
			answer(pResponse, 400, "{\"error\":" + quote("field list: " + e.getMessage()) + "}");
			return;
		}

		if ("current".equals(pRequest.getParameter("mode")))
		{
			// current values of the record in this dataspace, in one Procedure; triggers=off switches table triggers off
			final Adaptation record = table.lookupAdaptationByPrimaryKey(PrimaryKey.parseString(key));
			if (record == null)
			{
				answer(pResponse, 404, "{\"error\":\"record not found\"}");
				return;
			}
			final boolean triggers = !"off".equals(pRequest.getParameter("triggers"));
			final long begin = System.nanoTime();
			final ProcedureResult result = ProgrammaticService.createForSession(session, home).execute(pContext -> {
				pContext.setTriggerActivation(triggers);
				final ValueContextForUpdate update = pContext.getContext(record.getAdaptationName());
				for (int i = 0; i < fields.size(); i++)
					update.setValue(values.get(i), fields.get(i));
				pContext.doModifyContent(record, update);
			});
			final long millis = (System.nanoTime() - begin) / 1_000_000;
			if (result.hasFailed())
				answer(pResponse, 500, "{\"error\":" + quote(String.valueOf(result.getException())) + "}");
			else
				answer(pResponse, 200, "{\"current\":true,\"triggers\":" + triggers + ",\"fields\":" + fields.size() + ",\"millis\":" + millis + "}");
			return;
		}

		final AtomicInteger rows = new AtomicInteger();
		final long start = System.nanoTime();
		final List<AdaptationHome> reopened = new ArrayList<>();
		try
		{
			if ("true".equals(pRequest.getParameter("reopenClosed")))
			{
				for (final AdaptationHome closed : closedBranchesUnder(home))
				{
					repository.reopenHome(closed, session);
					reopened.add(closed);
				}
			}
			repository.newAnonymizer()
				.setTable(table.getTablePath(), dataset.getSchemaLocation())
				.setDatasetReference(dataset.getDatasetReference())
				.setRecordKey(PrimaryKey.parseString(key))
				.anonymizeHistory(pContext -> {
					rows.incrementAndGet();
					for (int i = 0; i < fields.size(); i++)
						pContext.setValue(values.get(i), fields.get(i));
				});
		}
		catch (final Exception e)
		{
			final String closeErrors = closeAll(repository, reopened, session);
			answer(pResponse, 500, "{\"error\":" + quote(e.getClass().getName() + ": " + e.getMessage()) + ",\"historyRows\":" + rows.get()
				+ ",\"reopened\":" + reopened.size() + ",\"closeErrors\":" + quote(closeErrors) + "}");
			return;
		}
		final String closeErrors = closeAll(repository, reopened, session);
		final long millis = (System.nanoTime() - start) / 1_000_000;
		answer(pResponse, 200, "{\"historyRows\":" + rows.get() + ",\"fields\":" + fields.size() + ",\"reopened\":" + reopened.size()
			+ ",\"closeErrors\":" + quote(closeErrors) + ",\"millis\":" + millis + "}");
	}

	/** Closed branches below pHome, at any depth. A child branch hangs under a snapshot of its parent, so versions are walked too. */
	private static List<AdaptationHome> closedBranchesUnder(final AdaptationHome pHome)
	{
		final List<AdaptationHome> closed = new ArrayList<>();
		final List<AdaptationHome> todo = new ArrayList<>();
		todo.add(pHome);
		while (!todo.isEmpty())
		{
			final AdaptationHome current = todo.remove(todo.size() - 1);
			if (current.isBranch() && !current.isOpen())
				closed.add(current);
			todo.addAll(current.getBranchChildren());
			todo.addAll(current.getVersionChildren());
		}
		return closed;
	}

	private static String closeAll(final Repository pRepository, final List<AdaptationHome> pHomes, final Session pSession)
	{
		final StringBuilder errors = new StringBuilder();
		for (final AdaptationHome home : pHomes)
		{
			try
			{
				pRepository.closeHome(home, pSession);
			}
			catch (final Exception e)
			{
				errors.append(home.getKey().getName()).append(": ").append(e.getMessage()).append("; ");
			}
		}
		return errors.toString();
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

	private static void answer(final HttpServletResponse pResponse, final int pStatus, final String pJson) throws IOException
	{
		pResponse.setStatus(pStatus);
		pResponse.getOutputStream().write(pJson.getBytes(StandardCharsets.UTF_8));
	}

	private static String quote(final String pText)
	{
		final StringBuilder out = new StringBuilder("\"");
		for (final char c : String.valueOf(pText).toCharArray())
		{
			if (c == '"' || c == '\\')
				out.append('\\').append(c);
			else if (c < 0x20)
				out.append(' ');
			else
				out.append(c);
		}
		return out.append('"').toString();
	}
}
