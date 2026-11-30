package com.on.ebx.privacy.breach;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.on.ebx.privacy.Localized;
import com.on.ebx.privacy.identification.PersonFinder;
import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationHome;
import com.onwbp.adaptation.AdaptationName;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.PrimaryKey;
import com.orchestranetworks.instance.HomeKey;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.service.ProcedureContext;
import com.orchestranetworks.service.ProcedureResult;
import com.orchestranetworks.service.ProgrammaticService;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.service.ValueContextForUpdate;

/**
 * The notification calendar of a data breach (lot 7): who must be told, by when, under each regulation of the persons
 * affected.
 * <p>
 * The scope (BreachScope: persons affected per country) gives the regulations (CountryRegulation appliesOnResidence, the
 * parent country included) and the number of persons under each. Per regulation, from its rules as data: the authority
 * (breachAuthority, else the regulation's own, else, for the GDPR's one-stop shop, the authority of the controller's
 * country {@value #LEAD_COUNTRY_PROPERTY}); notification required when the breach's risk reaches breachAuthorityRisk OR
 * the persons reach breachAuthorityThreshold; due breachDeadlineHours after discovery (0 = immediately) or
 * breachDeadlineBusinessDays, none ("without undue delay") otherwise; the persons informed when the risk reaches
 * breachSubjectsRisk, within breachSubjectsDays (else by the authority's deadline).
 * <p>
 * One INITIAL BreachNotification per regulation, updated in place when the risk or the scope changes; a notification
 * already sent is never touched; a regulation no longer concerned loses its unsent notification. A notification past its
 * deadline and not sent reads OVERDUE ({@link #sweep}, run by the scheduled task too). Sending it is recorded by
 * {@link #notified}: a late notification needs its reasons (GDPR art. 33(1)), and the data model's trigger sets
 * NOTIFIED or NOTIFIED_LATE whoever records it.
 */
public final class BreachPlanner
{
	public static final String LEAD_COUNTRY_PROPERTY = "ebx.privacy.leadCountry";
	private static final List<String> RISKS = java.util.Arrays.asList("NONE", "RISK", "HIGH_RISK");

	private final Session session;
	private final Adaptation privacy;
	private final java.util.Locale locale;

	public BreachPlanner(final Repository pRepository, final Session pSession)
	{
		this.session = pSession;
		this.locale = pSession == null || pSession.getLocale() == null ? java.util.Locale.FRENCH : pSession.getLocale();
		final AdaptationHome home = pRepository.lookupHome(HomeKey.forBranchName(DomainAnalyzer.PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(DomainAnalyzer.PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + DomainAnalyzer.PRIVACY_DATASPACE + "/" + DomainAnalyzer.PRIVACY_DATASET + " not found");
	}

	public Adaptation breach(final String pId)
	{
		final Adaptation breach = table("/root/DataBreach").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pId));
		if (breach == null)
			throw new IllegalArgumentException("no breach " + pId);
		return breach;
	}

	/** Computes (or recomputes) the calendar of a breach; answers it. */
	public List<Map<String, Object>> plan(final String pBreachId)
	{
		final Adaptation breach = breach(pBreachId);
		final Date discovered = breach.getDate(Path.parse("./discoveredAt"));
		if (discovered == null)
			throw new IllegalArgumentException("the breach has no discovery date: the deadlines run from it");
		final String risk = breach.getString(Path.parse("./riskLevel")) == null ? "RISK" : breach.getString(Path.parse("./riskLevel"));

		// regulation -> persons, countries
		final Map<String, int[]> persons = new TreeMap<>();
		final Map<String, List<String>> countries = new TreeMap<>();
		for (final Adaptation scope : select("/root/BreachScope", "./breach='" + pBreachId + "'"))
		{
			final String country = scope.getString(Path.parse("./country"));
			final int count = scope.get(Path.parse("./persons")) == null ? 0 : ((Number) scope.get(Path.parse("./persons"))).intValue();
			final List<String> territory = new ArrayList<>();
			territory.add(country);
			final Adaptation c = byKey("/root/Country", country);
			if (c != null && c.getString(Path.parse("./parent")) != null)
				territory.add(c.getString(Path.parse("./parent")));
			for (final String t : territory)
				for (final Adaptation cr : select("/root/CountryRegulation", "./country='" + q(t) + "' and ./appliesOnResidence='true'"))
				{
					final String regulation = cr.getString(Path.parse("./regulation"));
					persons.computeIfAbsent(regulation, k -> new int[1])[0] += count;
					final List<String> list = countries.computeIfAbsent(regulation, k -> new ArrayList<>());
					if (!list.contains(country))
						list.add(country);
				}
		}

		final Map<String, Adaptation> existing = new LinkedHashMap<>();
		for (final Adaptation n : select("/root/BreachNotification", "./breach='" + pBreachId + "' and ./notificationType='INITIAL'"))
			existing.put(n.getString(Path.parse("./regulation")), n);
		final Date now = new Date();
		write(pContext -> {
			final AdaptationTable notifications = table("/root/BreachNotification");
			for (final Map.Entry<String, int[]> entry : persons.entrySet())
			{
				final Adaptation regulation = byKey("/root/Regulation", entry.getKey());
				if (regulation == null)
					continue;
				final Adaptation known = existing.remove(entry.getKey());
				if (known != null && known.getDate(Path.parse("./notifiedAt")) != null)
					continue; // sent: what was told stays as it was; a change of scope is a SUPPLEMENTARY notification
				final int count = entry.getValue()[0];
				final Integer threshold = integer(regulation, "./breachAuthorityThreshold");
				final boolean required = reaches(risk, regulation.getString(Path.parse("./breachAuthorityRisk")))
					|| threshold != null && count >= threshold.intValue();
				final Date due = due(discovered, integer(regulation, "./breachDeadlineHours"), integer(regulation, "./breachDeadlineBusinessDays"));
				final String subjectsRisk = regulation.getString(Path.parse("./breachSubjectsRisk"));
				final boolean subjects = subjectsRisk != null && !"NEVER".equals(subjectsRisk) && reaches(risk, subjectsRisk);
				final Integer subjectDays = integer(regulation, "./breachSubjectsDays");
				final Date subjectsDue = !subjects ? null : subjectDays != null ? plusDays(discovered, subjectDays.intValue()) : due;
				final ValueContextForUpdate row = known == null ? pContext.getContextForNewOccurrence(notifications) : pContext.getContext(known.getAdaptationName());
				row.setValue(pBreachId, Path.parse("./breach"));
				row.setValue(entry.getKey(), Path.parse("./regulation"));
				row.setValue(authority(regulation), Path.parse("./authority"));
				row.setValue("INITIAL", Path.parse("./notificationType"));
				row.setValue(due, Path.parse("./dueAt"));
				row.setValue(Integer.valueOf(count), Path.parse("./persons"));
				row.setValue(cut(String.join(", ", countries.get(entry.getKey())), 200), Path.parse("./countries"));
				row.setValue(cut(join(regulation.getString(Path.parse("./breachAuthorityRule")), regulation.getString(Path.parse("./breachSubjectsRule"))), 500),
					Path.parse("./rule"));
				row.setValue(Boolean.valueOf(subjects), Path.parse("./subjectsRequired"));
				row.setValue(subjectsDue, Path.parse("./subjectsDueAt"));
				row.setValue(!required ? "NOT_REQUIRED" : due != null && now.after(due) ? "OVERDUE" : "TO_NOTIFY", Path.parse("./status"));
				if (known == null)
					pContext.doCreateOccurrence(row, notifications);
				else
					pContext.doModifyContent(known, row);
			}
			// regulations no longer concerned by the scope: their unsent notification goes
			for (final Adaptation gone : existing.values())
				if (gone.getDate(Path.parse("./notifiedAt")) == null)
					pContext.doDelete(gone.getAdaptationName(), false);
		});
		return calendar(pBreachId);
	}

	/** The calendar as stored, soonest deadline first (no deadline last), with the time left. */
	public List<Map<String, Object>> calendar(final String pBreachId)
	{
		final List<Map<String, Object>> out = new ArrayList<>();
		final Date now = new Date();
		for (final Adaptation n : select("/root/BreachNotification", "./breach='" + pBreachId + "'"))
		{
			final Map<String, Object> line = new LinkedHashMap<>();
			line.put("notification", String.valueOf(n.get(Path.parse("./id"))));
			line.put("regulation", n.getString(Path.parse("./regulation")));
			line.put("authority", n.getString(Path.parse("./authority")));
			final Adaptation authority = byKey("/root/SupervisoryAuthority", n.getString(Path.parse("./authority")));
			line.put("authorityName", authority == null ? null : Localized.text(authority, "./name", this.locale));
			line.put("notificationUrl", authority == null || authority.get(Path.parse("./notificationUrl")) == null ? null
				: String.valueOf(authority.get(Path.parse("./notificationUrl"))));
			line.put("type", n.getString(Path.parse("./notificationType")));
			line.put("status", n.getString(Path.parse("./status")));
			line.put("persons", n.get(Path.parse("./persons")));
			line.put("countries", n.getString(Path.parse("./countries")));
			final Date due = n.getDate(Path.parse("./dueAt"));
			line.put("dueAt", instant(due));
			line.put("hoursLeft", due == null ? null : Long.valueOf((due.getTime() - now.getTime()) / 3_600_000L));
			line.put("notifiedAt", instant(n.getDate(Path.parse("./notifiedAt"))));
			line.put("reference", n.getString(Path.parse("./reference")));
			line.put("lateReason", n.getString(Path.parse("./lateReason")));
			line.put("subjectsRequired", n.get(Path.parse("./subjectsRequired")));
			line.put("subjectsDueAt", instant(n.getDate(Path.parse("./subjectsDueAt"))));
			line.put("subjectsInformedAt", instant(n.getDate(Path.parse("./subjectsInformedAt"))));
			// the rule in the reader's language, read from the regulation; the stored copy when the regulation is gone
			final Adaptation regulation = byKey("/root/Regulation", n.getString(Path.parse("./regulation")));
			line.put("rule", regulation == null ? n.getString(Path.parse("./rule"))
				: join(Localized.text(regulation, "./breachAuthorityRule", this.locale), Localized.text(regulation, "./breachSubjectsRule", this.locale)));
			out.add(line);
		}
		out.sort((a, b) -> a.get("dueAt") == null ? (b.get("dueAt") == null ? 0 : 1) : b.get("dueAt") == null ? -1
			: String.valueOf(a.get("dueAt")).compareTo(String.valueOf(b.get("dueAt"))));
		return out;
	}

	/**
	 * Records that the authority was notified: at (now by default), its reference; past the deadline, the reasons of the
	 * delay are required (GDPR art. 33(1)). The data model's trigger sets NOTIFIED or NOTIFIED_LATE.
	 */
	public Map<String, Object> notified(final String pNotificationId, final Date pAt, final String pReference, final String pLateReason)
	{
		final Adaptation n = table("/root/BreachNotification").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pNotificationId));
		if (n == null)
			throw new IllegalArgumentException("no notification " + pNotificationId);
		final Date at = pAt == null ? new Date() : pAt;
		final Date due = n.getDate(Path.parse("./dueAt"));
		if (due != null && at.after(due) && (pLateReason == null || pLateReason.trim().isEmpty()))
			throw new IllegalStateException("late notification (due " + instant(due) + "): the reasons of the delay are required");
		write(pContext -> {
			final ValueContextForUpdate row = pContext.getContext(n.getAdaptationName());
			row.setValue(at, Path.parse("./notifiedAt"));
			if (pReference != null)
				row.setValue(cut(pReference, 200), Path.parse("./reference"));
			if (pLateReason != null)
				row.setValue(cut(pLateReason, 500), Path.parse("./lateReason"));
			pContext.doModifyContent(n, row);
		});
		return line(pNotificationId);
	}

	/** Records that the persons were informed (at, now by default). */
	public Map<String, Object> subjectsInformed(final String pNotificationId, final Date pAt)
	{
		final Adaptation n = table("/root/BreachNotification").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pNotificationId));
		if (n == null)
			throw new IllegalArgumentException("no notification " + pNotificationId);
		write(pContext -> {
			final ValueContextForUpdate row = pContext.getContext(n.getAdaptationName());
			row.setValue(pAt == null ? new Date() : pAt, Path.parse("./subjectsInformedAt"));
			pContext.doModifyContent(n, row);
		});
		return line(pNotificationId);
	}

	/** Every unsent notification of an open breach whose deadline passed becomes OVERDUE; answers those. */
	public List<Map<String, Object>> sweep()
	{
		final List<Map<String, Object>> overdue = new ArrayList<>();
		final Date now = new Date();
		final List<Adaptation> late = new ArrayList<>();
		for (final Adaptation n : select("/root/BreachNotification", "./status='TO_NOTIFY' and osd:is-not-null(./dueAt)"))
			if (now.after(n.getDate(Path.parse("./dueAt"))))
			{
				final Adaptation breach = byKey("/root/DataBreach", n.getString(Path.parse("./breach")));
				if (breach != null && breach.getDate(Path.parse("./closedAt")) == null)
					late.add(n);
			}
		if (!late.isEmpty())
			write(pContext -> {
				for (final Adaptation n : late)
				{
					final ValueContextForUpdate row = pContext.getContext(n.getAdaptationName());
					row.setValue("OVERDUE", Path.parse("./status"));
					pContext.doModifyContent(n, row);
				}
			});
		for (final Adaptation n : late)
			overdue.add(line(String.valueOf(n.get(Path.parse("./id")))));
		return overdue;
	}

	private Map<String, Object> line(final String pNotificationId)
	{
		final Adaptation n = table("/root/BreachNotification").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pNotificationId));
		for (final Map<String, Object> line : calendar(n.getString(Path.parse("./breach"))))
			if (pNotificationId.equals(line.get("notification")))
				return line;
		return null;
	}

	/** The authority told of a breach under this regulation. */
	private String authority(final Adaptation pRegulation)
	{
		if (pRegulation.getString(Path.parse("./breachAuthority")) != null)
			return pRegulation.getString(Path.parse("./breachAuthority"));
		if (pRegulation.getString(Path.parse("./authority")) != null)
			return pRegulation.getString(Path.parse("./authority"));
		// one-stop shop (GDPR art. 56): the lead authority is the one of the controller's main establishment
		final String lead = System.getProperty(LEAD_COUNTRY_PROPERTY, "FR");
		for (final Adaptation a : select("/root/SupervisoryAuthority", "./country='" + q(lead) + "'"))
			return a.getString(Path.parse("./code"));
		return null;
	}

	/** True when the breach's risk is at least the level a rule asks; ALWAYS always, an empty rule never. */
	private static boolean reaches(final String pRisk, final String pLevel)
	{
		if (pLevel == null || "NEVER".equals(pLevel))
			return false;
		if ("ALWAYS".equals(pLevel))
			return true;
		return RISKS.indexOf(pRisk) >= RISKS.indexOf(pLevel);
	}

	/** Discovery + hours (0 = immediately), or + business days (week-ends skipped), or none ("without undue delay"). */
	static Date due(final Date pDiscovered, final Integer pHours, final Integer pBusinessDays)
	{
		if (pHours != null)
		{
			final Calendar c = Calendar.getInstance();
			c.setTime(pDiscovered);
			c.add(Calendar.HOUR_OF_DAY, pHours.intValue());
			return c.getTime();
		}
		if (pBusinessDays != null)
		{
			final Calendar c = Calendar.getInstance();
			c.setTime(pDiscovered);
			int left = pBusinessDays.intValue();
			while (left > 0)
			{
				c.add(Calendar.DAY_OF_MONTH, 1);
				final int day = c.get(Calendar.DAY_OF_WEEK);
				if (day != Calendar.SATURDAY && day != Calendar.SUNDAY)
					left--;
			}
			return c.getTime();
		}
		return null;
	}

	private static Date plusDays(final Date pDate, final int pDays)
	{
		final Calendar c = Calendar.getInstance();
		c.setTime(pDate);
		c.add(Calendar.DAY_OF_MONTH, pDays);
		return c.getTime();
	}

	private static Integer integer(final Adaptation pRecord, final String pPath)
	{
		final Object value = pRecord.get(Path.parse(pPath));
		return value instanceof Number ? Integer.valueOf(((Number) value).intValue()) : null;
	}

	private interface Work
	{
		void run(ProcedureContext pContext) throws Exception;
	}

	private void write(final Work pWork)
	{
		final ProcedureResult result = ProgrammaticService.createForSession(this.session, this.privacy.getHome()).execute(pContext -> {
			// callers are checked before (the contract's office role, the service's activation, the scheduled task)
			pContext.setAllPrivileges(true);
			pWork.run(pContext);
		});
		if (result.hasFailed())
			throw new IllegalStateException(String.valueOf(result.getException()));
	}

	private Adaptation byKey(final String pTable, final String pKey)
	{
		return pKey == null ? null : table(pTable).lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pKey));
	}

	private List<Adaptation> select(final String pTable, final String pPredicate)
	{
		return PersonFinder.select(table(pTable), pPredicate);
	}

	private AdaptationTable table(final String pPath)
	{
		return this.privacy.getTable(Path.parse(pPath));
	}

	static String instant(final Date pDate)
	{
		return pDate == null ? null : new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(pDate);
	}

	private static String join(final String pA, final String pB)
	{
		return pA == null ? pB : pB == null ? pA : pA + " — " + pB;
	}

	private static String cut(final String pText, final int pMax)
	{
		return pText == null || pText.length() <= pMax ? pText : pText.substring(0, pMax - 1) + "…";
	}

	private static String q(final String pText)
	{
		return pText == null ? "" : pText.replace("'", "''");
	}
}
