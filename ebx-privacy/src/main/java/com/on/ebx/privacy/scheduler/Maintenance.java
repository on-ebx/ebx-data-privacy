package com.on.ebx.privacy.scheduler;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.on.ebx.privacy.breach.BreachPlanner;
import com.on.ebx.privacy.erasure.SystemOrders;
import com.on.ebx.privacy.identification.Identification;
import com.on.ebx.privacy.identification.PersonFinder;
import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationHome;
import com.onwbp.adaptation.AdaptationName;
import com.onwbp.adaptation.AdaptationTable;
import com.orchestranetworks.instance.HomeKey;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.service.ProcedureContext;
import com.orchestranetworks.service.ProcedureResult;
import com.orchestranetworks.service.ProgrammaticService;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.service.ValueContextForUpdate;

/**
 * What ebx-privacy does on its own, run by {@link PrivacyScheduledTask} (and on demand by the contract's
 * {@code maintenance.run}). Each step is independent; a failing step is reported and the others still run.
 * <ul>
 * <li>{@code orders}: the erasure orders waiting are sent to their systems and the acknowledgements on Kafka are read
 * ({@link SystemOrders});</li>
 * <li>{@code breaches}: a notification past its deadline and not sent becomes OVERDUE ({@link BreachPlanner#sweep});</li>
 * <li>{@code holds}: a legal hold past its end date is ENDED; a person whose erasure was partial and who has no hold left
 * gets a follow-up erasure request (channel {@value #HOLD_END_CHANNEL}), launched in the workflow: a person still checks
 * it before anything is erased;</li>
 * <li>{@code retention}: the identity the requester gave (name, e-mail, phone, birth date, customer number) and the
 * candidates found are removed from the requests answered, closed or refused more than {@code retentionMonths} ago (60
 * by default); the request itself, its dates and its decision stay as evidence of compliance.</li>
 * </ul>
 */
public final class Maintenance
{
	public static final List<String> STEPS = Arrays.asList("orders", "breaches", "holds", "retention");
	public static final String HOLD_END_CHANNEL = "HOLD_END";
	private static final List<String> REQUESTER_FIELDS = Arrays.asList("requesterLastName", "requesterFirstName", "requesterEmail", "requesterPhone",
		"requesterBirthDate", "requesterCustomerId");

	private final Repository repository;
	private final Session session;
	private final Adaptation privacy;

	public Maintenance(final Repository pRepository, final Session pSession)
	{
		this.repository = pRepository;
		this.session = pSession;
		final AdaptationHome home = pRepository.lookupHome(HomeKey.forBranchName(DomainAnalyzer.PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(DomainAnalyzer.PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + DomainAnalyzer.PRIVACY_DATASPACE + "/" + DomainAnalyzer.PRIVACY_DATASET + " not found");
	}

	/** Runs the steps named (all when null or empty); answers what each did. */
	public Map<String, Object> run(final List<String> pSteps, final int pRetentionMonths)
	{
		final Map<String, Object> out = new LinkedHashMap<>();
		for (final String step : pSteps == null || pSteps.isEmpty() ? STEPS : pSteps)
		{
			try
			{
				switch (step)
				{
				case "orders":
					final SystemOrders orders = new SystemOrders(this.repository, this.session, java.util.Locale.FRENCH);
					final SystemOrders.Report report = orders.dispatch(null, false);
					report.acknowledgements = orders.importAcknowledgements();
					out.put(step, report.toMap());
					break;
				case "breaches":
					out.put(step, java.util.Collections.singletonMap("overdue", new BreachPlanner(this.repository, this.session).sweep()));
					break;
				case "holds":
					out.put(step, holds());
					break;
				case "retention":
					out.put(step, retention(pRetentionMonths));
					break;
				default:
					out.put(step, java.util.Collections.singletonMap("error", "unknown step (expected " + STEPS + ")"));
				}
			}
			catch (final RuntimeException e)
			{
				out.put(step, java.util.Collections.singletonMap("error", e.getClass().getSimpleName() + ": " + e.getMessage()));
			}
		}
		return out;
	}

	/** Holds past their end date are ENDED; the persons they kept partially anonymized get a follow-up erasure request. */
	private Map<String, Object> holds()
	{
		final Date today = startOfDay(new Date());
		final List<Adaptation> ended = new ArrayList<>();
		for (final Adaptation hold : select("/root/LegalHold", "./status='ACTIVE' and osd:is-not-null(./endDate)"))
			if (hold.getDate(Path.parse("./endDate")).before(today))
				ended.add(hold);
		if (!ended.isEmpty())
			write(pContext -> {
				for (final Adaptation hold : ended)
				{
					final ValueContextForUpdate row = pContext.getContext(hold.getAdaptationName());
					row.setValue("ENDED", Path.parse("./status"));
					pContext.doModifyContent(hold, row);
				}
			});
		final List<Map<String, Object>> followUps = new ArrayList<>();
		for (final Adaptation hold : ended)
		{
			final String subjectId = hold.getString(Path.parse("./subject"));
			final Adaptation subject = select("/root/DataSubject", "./id='" + q(subjectId) + "'").stream().findFirst().orElse(null);
			if (subject == null || !"PARTIALLY_ANONYMIZED".equals(subject.getString(Path.parse("./status"))))
				continue;
			if (!select("/root/LegalHold", "./subject='" + q(subjectId) + "' and ./status='ACTIVE'").isEmpty())
				continue; // another hold still keeps data
			if (!select("/root/DataSubjectRequest", "./subject='" + q(subjectId) + "' and ./channel='" + HOLD_END_CHANNEL
				+ "' and not(./status='ANSWERED' or ./status='CLOSED' or ./status='REJECTED')").isEmpty())
				continue; // already opened by an earlier run
			followUps.add(followUp(subject, hold));
		}
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("ended", ended.size());
		out.put("followUps", followUps);
		return out;
	}

	private Map<String, Object> followUp(final Adaptation pSubject, final Adaptation pHold)
	{
		final String subjectId = pSubject.getString(Path.parse("./id"));
		final AdaptationTable requests = table("/root/DataSubjectRequest");
		final Adaptation[] created = new Adaptation[1];
		final Date now = new Date();
		write(pContext -> {
			final ValueContextForUpdate row = pContext.getContextForNewOccurrence(requests);
			row.setValue("ERASURE", Path.parse("./requestType"));
			row.setValue(HOLD_END_CHANNEL, Path.parse("./channel"));
			row.setValue(now, Path.parse("./receivedAt"));
			row.setValue(now, Path.parse("./identityVerifiedAt"));
			row.setValue(subjectId, Path.parse("./subject"));
			row.setValue("CONFIRMED", Path.parse("./identificationStatus"));
			// a note written by the scheduled task, read by French and English officers: both languages
			final String reason = pHold.getString(Path.parse("./reason"));
			final String end = new java.text.SimpleDateFormat("yyyy-MM-dd").format(pHold.getDate(Path.parse("./endDate")));
			row.setValue("Suite de l'effacement partiel : le gel légal « " + com.on.ebx.privacy.Localized.code("reason", reason, java.util.Locale.FRENCH)
				+ " » a pris fin le " + end + ". Les données qu'il conservait peuvent maintenant être effacées.\n"
				+ "Follow-up of the partial erasure: the legal hold \"" + com.on.ebx.privacy.Localized.code("reason", reason, java.util.Locale.ENGLISH)
				+ "\" ended on " + end + ". The data it kept can now be erased.", Path.parse("./internalNotes"));
			row.setValue("ebx-privacy (maintenance)", Path.parse("./submittedBy"));
			created[0] = pContext.doCreateOccurrence(row, requests);
		});
		final Map<String, Object> out = new LinkedHashMap<>();
		final String requestId = String.valueOf(created[0].get(Path.parse("./id")));
		out.put("subject", subjectId);
		out.put("request", requestId);
		try
		{
			final Identification identification = new Identification(this.repository, this.session, java.util.Locale.FRENCH);
			out.put("workflow", identification.launchWorkflow(identification.request(requestId), null));
		}
		catch (final RuntimeException e)
		{
			out.put("workflowError", e.getMessage());
		}
		return out;
	}

	/** The requester's identity is removed from the requests closed more than N months ago. */
	private Map<String, Object> retention(final int pMonths)
	{
		final Calendar limit = Calendar.getInstance();
		limit.add(Calendar.MONTH, -Math.max(1, pMonths));
		final List<String> anyRequester = new ArrayList<>();
		for (final String field : REQUESTER_FIELDS)
			anyRequester.add("osd:is-not-null(./" + field + ")");
		final List<Adaptation> old = new ArrayList<>();
		for (final Adaptation request : select("/root/DataSubjectRequest",
			"(./status='ANSWERED' or ./status='CLOSED' or ./status='REJECTED') and (" + String.join(" or ", anyRequester) + ")"))
		{
			final Date end = request.getDate(Path.parse("./respondedAt")) != null ? request.getDate(Path.parse("./respondedAt")) : request.getDate(Path.parse("./receivedAt"));
			if (end != null && end.before(limit.getTime()))
				old.add(request);
		}
		final int[] candidates = new int[1];
		final String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd").format(new Date());
		if (!old.isEmpty())
			write(pContext -> {
				for (final Adaptation request : old)
				{
					for (final Adaptation candidate : select("/root/MatchCandidate", "./request='" + request.get(Path.parse("./id")) + "'"))
					{
						pContext.doDelete(candidate.getAdaptationName(), false);
						candidates[0]++;
					}
					final ValueContextForUpdate row = pContext.getContext(request.getAdaptationName());
					for (final String field : REQUESTER_FIELDS)
						row.setValue(null, Path.parse("./" + field));
					final String notes = request.getString(Path.parse("./internalNotes"));
					row.setValue((notes == null ? "" : notes + "\n") + "Identité du demandeur purgée le " + stamp + " (conservation " + pMonths + " mois).\n"
						+ "Requester's identity purged on " + stamp + " (kept " + pMonths + " months).",
						Path.parse("./internalNotes"));
					pContext.doModifyContent(request, row);
				}
			});
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("months", pMonths);
		out.put("requestsPurged", old.size());
		out.put("candidatesDeleted", candidates[0]);
		return out;
	}

	private interface Work
	{
		void run(ProcedureContext pContext) throws Exception;
	}

	private void write(final Work pWork)
	{
		final ProcedureResult result = ProgrammaticService.createForSession(this.session, this.privacy.getHome()).execute(pContext -> {
			// the scheduler's own session, or the contract's office role: the register is written with all privileges
			pContext.setAllPrivileges(true);
			pWork.run(pContext);
		});
		if (result.hasFailed())
			throw new IllegalStateException(String.valueOf(result.getException()));
	}

	private static Date startOfDay(final Date pDate)
	{
		final Calendar c = Calendar.getInstance();
		c.setTime(pDate);
		c.set(Calendar.HOUR_OF_DAY, 0);
		c.set(Calendar.MINUTE, 0);
		c.set(Calendar.SECOND, 0);
		c.set(Calendar.MILLISECOND, 0);
		return c.getTime();
	}

	private List<Adaptation> select(final String pTable, final String pPredicate)
	{
		return PersonFinder.select(table(pTable), pPredicate);
	}

	private AdaptationTable table(final String pPath)
	{
		return this.privacy.getTable(Path.parse(pPath));
	}

	private static String q(final String pText)
	{
		return pText == null ? "" : pText.replace("'", "''");
	}
}
