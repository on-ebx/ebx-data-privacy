package com.on.ebx.privacy.reports;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import com.on.ebx.privacy.Localized;
import com.on.ebx.privacy.identification.PersonFinder;
import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.on.ebx.privacy.requests.Transfers;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationHome;
import com.onwbp.adaptation.AdaptationName;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.PrimaryKey;
import com.orchestranetworks.instance.HomeKey;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;

/**
 * The privacy office's reports, read from the register as it stands.
 * <ul>
 * <li>{@link #register}: the record of processing activities of GDPR art. 30(1) (and its UK and Swiss twins): per
 * activity, the controller's role, the purposes with their legal basis and retention, the categories of persons and of
 * data, the recipients and transfers with their safeguard per regulation, the security measures, the impact
 * assessment;</li>
 * <li>{@link #dashboard}: requests (open, overdue, due within a week, answered on time, average time to answer, per type
 * and per regulation), breaches (open, notifications overdue or due within 24 h), consents, legal holds, persons, the
 * orders to external systems, the transfer gaps.</li>
 * </ul>
 */
public final class Reports
{
	private static final List<String> CLOSED = java.util.Arrays.asList("ANSWERED", "CLOSED", "REJECTED");

	private final Repository repository;
	private final Adaptation privacy;
	private final Locale locale;

	public Reports(final Repository pRepository)
	{
		this(pRepository, Locale.FRENCH);
	}

	/** Texts of the register in pLocale's language (English twins of the reference texts when it is not French). */
	public Reports(final Repository pRepository, final Locale pLocale)
	{
		this.repository = pRepository;
		this.locale = pLocale == null ? Locale.FRENCH : pLocale;
		final AdaptationHome home = pRepository.lookupHome(HomeKey.forBranchName(DomainAnalyzer.PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(DomainAnalyzer.PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + DomainAnalyzer.PRIVACY_DATASPACE + "/" + DomainAnalyzer.PRIVACY_DATASET + " not found");
	}

	// ---------------------------------------------------------------- record of processing activities

	/** The active activities (of one domain, or all), each as the sections of art. 30(1). */
	public List<Map<String, Object>> register(final String pDomain)
	{
		final List<Map<String, Object>> out = new ArrayList<>();
		for (final Adaptation activity : select("/root/ProcessingActivity",
			"./status='ACTIVE'" + (pDomain == null ? "" : " and ./domain='" + q(pDomain) + "'")))
		{
			final String id = String.valueOf(activity.get(Path.parse("./id")));
			final Map<String, Object> a = new LinkedHashMap<>();
			a.put("id", id);
			a.put("name", Localized.text(activity, "./name", this.locale));
			a.put("description", Localized.text(activity, "./description", this.locale));
			a.put("controllerRole", Localized.code("controllerRole", activity.getString(Path.parse("./controllerRole")), this.locale));
			a.put("internalOwner", Localized.text(activity, "./internalOwner", this.locale));
			final Adaptation domain = byKey("/root/RegisteredDomain", activity.getString(Path.parse("./domain")));
			a.put("domain", domain == null ? activity.getString(Path.parse("./domain")) : Localized.text(domain, "./label", this.locale));
			a.put("subjectCategories", labels("/root/DataSubjectCategory", activity.getList(Path.parse("./subjectCategories"))));
			a.put("dataCategories", labels("/root/PersonalDataCategory", activity.getList(Path.parse("./dataCategories"))));
			final List<Map<String, Object>> purposes = new ArrayList<>();
			for (final Adaptation purpose : select("/root/Purpose", "./activity='" + id + "'"))
			{
				final Map<String, Object> p = new LinkedHashMap<>();
				p.put("label", Localized.text(purpose, "./label", this.locale));
				final Adaptation basis = byKey("/root/LegalBasis", purpose.getString(Path.parse("./legalBasis")));
				p.put("legalBasis", basis == null ? null : Localized.text(basis, "./label", this.locale));
				p.put("retentionMonths", purpose.get(Path.parse("./retentionMonths")));
				p.put("retentionStart", purpose.getString(Path.parse("./retentionStart")));
				p.put("consentRequired", purpose.get(Path.parse("./consentRequired")));
				p.put("saleOrSharing", purpose.get(Path.parse("./saleOrSharing")));
				purposes.add(p);
			}
			a.put("purposes", purposes);
			final List<Map<String, Object>> transfers = new ArrayList<>();
			for (final Adaptation transfer : select("/root/Transfer", "./activity='" + id + "'"))
			{
				final Map<String, Object> t = new LinkedHashMap<>();
				final String tid = String.valueOf(transfer.get(Path.parse("./id")));
				t.put("recipient", Localized.text(transfer, "./recipient", this.locale));
				final Adaptation country = byKey("/root/Country", transfer.getString(Path.parse("./country")));
				t.put("country", country == null ? transfer.getString(Path.parse("./country")) : Localized.text(country, "./name", this.locale));
				final Map<String, String> safeguards = new TreeMap<>();
				final Adaptation gdpr = byKey("/root/TransferSafeguard", transfer.getString(Path.parse("./safeguard")));
				if (gdpr != null)
					safeguards.put("GDPR", Localized.text(gdpr, "./label", this.locale));
				for (final Adaptation basis : select("/root/TransferBasis", "./transfer='" + tid + "'"))
				{
					final Adaptation safeguard = byKey("/root/TransferSafeguard", basis.getString(Path.parse("./safeguard")));
					safeguards.put(basis.getString(Path.parse("./regulation")), safeguard == null ? Localized.text(basis, "./note", this.locale) : Localized.text(safeguard, "./label", this.locale));
				}
				t.put("safeguards", safeguards);
				t.put("note", Localized.text(transfer, "./note", this.locale));
				transfers.add(t);
			}
			a.put("transfers", transfers);
			a.put("securityMeasures", Localized.text(activity, "./securityMeasures", this.locale));
			a.put("highRisk", activity.get(Path.parse("./highRisk")));
			a.put("dpiaRequired", activity.get(Path.parse("./dpiaRequired")));
			a.put("dpiaDone", activity.get(Path.parse("./dpiaDone")));
			a.put("dpiaDate", day(activity.getDate(Path.parse("./dpiaDate"))));
			out.add(a);
		}
		return out;
	}

	// ---------------------------------------------------------------- dashboard

	public Map<String, Object> dashboard()
	{
		final Map<String, Object> out = new LinkedHashMap<>();
		final Date now = new Date();
		final Date today = startOfDay(now);
		final Date inAWeek = plusDays(today, 7);

		// requests
		final Map<String, Object> requests = new LinkedHashMap<>();
		final Map<String, Integer> byStatus = new TreeMap<>();
		final Map<String, Integer> openByType = new TreeMap<>();
		final Map<String, Integer> openByRegulation = new TreeMap<>();
		final List<Map<String, Object>> overdue = new ArrayList<>();
		int open = 0;
		int dueSoon = 0;
		int answered90 = 0;
		int onTime90 = 0;
		long days90 = 0;
		final Date since90 = plusDays(today, -90);
		for (final Adaptation r : select("/root/DataSubjectRequest", null))
		{
			final String status = r.getString(Path.parse("./status")) == null ? "RECEIVED" : r.getString(Path.parse("./status"));
			byStatus.merge(status, 1, Integer::sum);
			final Date due = Boolean.TRUE.equals(r.get(Path.parse("./extended"))) && r.getDate(Path.parse("./extendedDueDate")) != null
				? r.getDate(Path.parse("./extendedDueDate")) : r.getDate(Path.parse("./dueDate"));
			if (!CLOSED.contains(status))
			{
				open++;
				openByType.merge(r.getString(Path.parse("./requestType")), 1, Integer::sum);
				final List<?> regulations = r.getList(Path.parse("./regulations"));
				for (final Object code : regulations == null ? java.util.Collections.emptyList() : regulations)
					openByRegulation.merge(String.valueOf(code), 1, Integer::sum);
				if (due != null && due.before(today))
				{
					final Map<String, Object> late = new LinkedHashMap<>();
					late.put("request", String.valueOf(r.get(Path.parse("./id"))));
					late.put("type", r.getString(Path.parse("./requestType")));
					late.put("dueDate", day(due));
					late.put("daysLate", Long.valueOf((today.getTime() - due.getTime()) / 86_400_000L));
					late.put("status", status);
					overdue.add(late);
				}
				else if (due != null && due.before(inAWeek))
					dueSoon++;
			}
			final Date responded = r.getDate(Path.parse("./respondedAt"));
			final Date received = r.getDate(Path.parse("./receivedAt"));
			if (responded != null && received != null && responded.after(since90))
			{
				answered90++;
				days90 += (responded.getTime() - received.getTime()) / 86_400_000L;
				if (due == null || !startOfDay(responded).after(due))
					onTime90++;
			}
		}
		overdue.sort((a, b) -> Long.compare((Long) b.get("daysLate"), (Long) a.get("daysLate")));
		requests.put("open", open);
		requests.put("overdue", overdue.size());
		requests.put("dueWithinAWeek", dueSoon);
		requests.put("answeredLast90Days", answered90);
		requests.put("onTimeRate", answered90 == 0 ? null : Integer.valueOf(Math.round(100f * onTime90 / answered90)));
		requests.put("averageDaysToAnswer", answered90 == 0 ? null : Long.valueOf(Math.round((double) days90 / answered90)));
		requests.put("byStatus", byStatus);
		requests.put("openByType", openByType);
		requests.put("openByRegulation", openByRegulation);
		requests.put("overdueList", overdue.size() > 20 ? overdue.subList(0, 20) : overdue);
		out.put("requests", requests);

		// breaches
		final Map<String, Object> breaches = new LinkedHashMap<>();
		int openBreaches = 0;
		final List<Map<String, Object>> urgent = new ArrayList<>();
		for (final Adaptation b : select("/root/DataBreach", "osd:is-null(./closedAt)"))
		{
			openBreaches++;
			for (final Adaptation n : select("/root/BreachNotification", "./breach='" + b.get(Path.parse("./id")) + "' and (./status='OVERDUE' or ./status='TO_NOTIFY')"))
			{
				final Date due = n.getDate(Path.parse("./dueAt"));
				final boolean late = "OVERDUE".equals(n.getString(Path.parse("./status")));
				if (!late && (due == null || due.getTime() - now.getTime() > 24 * 3_600_000L))
					continue;
				final Map<String, Object> u = new LinkedHashMap<>();
				u.put("breach", String.valueOf(b.get(Path.parse("./id"))));
				u.put("title", b.getString(Path.parse("./title")));
				u.put("regulation", n.getString(Path.parse("./regulation")));
				final Adaptation authority = byKey("/root/SupervisoryAuthority", n.getString(Path.parse("./authority")));
				u.put("authority", authority == null ? n.getString(Path.parse("./authority")) : Localized.text(authority, "./name", this.locale));
				u.put("status", n.getString(Path.parse("./status")));
				u.put("dueAt", due == null ? null : new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(due));
				u.put("hoursLeft", due == null ? null : Long.valueOf((due.getTime() - now.getTime()) / 3_600_000L));
				urgent.add(u);
			}
		}
		breaches.put("open", openBreaches);
		breaches.put("notificationsOverdue", urgent.stream().filter(u -> "OVERDUE".equals(u.get("status"))).count());
		breaches.put("notificationsDueWithin24h", urgent.stream().filter(u -> !"OVERDUE".equals(u.get("status"))).count());
		breaches.put("urgent", urgent);
		out.put("breaches", breaches);

		// consents, holds, persons, orders
		final Map<String, Integer> consents = new TreeMap<>();
		int withdrawn30 = 0;
		final Date since30 = plusDays(today, -30);
		for (final Adaptation c : select("/root/Consent", "not(./status='SUPERSEDED')"))
		{
			consents.merge(c.getString(Path.parse("./status")), 1, Integer::sum);
			if (c.getDate(Path.parse("./withdrawnAt")) != null && c.getDate(Path.parse("./withdrawnAt")).after(since30))
				withdrawn30++;
		}
		final Map<String, Object> consent = new LinkedHashMap<>();
		consent.put("byStatus", consents);
		consent.put("withdrawnLast30Days", withdrawn30);
		out.put("consents", consent);
		int activeHolds = 0;
		int ending90 = 0;
		final Date in90 = plusDays(today, 90);
		final Map<String, Integer> holdsByReason = new TreeMap<>();
		for (final Adaptation h : select("/root/LegalHold", "./status='ACTIVE'"))
		{
			activeHolds++;
			holdsByReason.merge(h.getString(Path.parse("./reason")), 1, Integer::sum);
			final Date end = h.getDate(Path.parse("./endDate"));
			if (end != null && end.before(in90))
				ending90++;
		}
		final Map<String, Object> holds = new LinkedHashMap<>();
		holds.put("active", activeHolds);
		holds.put("endingWithin90Days", ending90);
		holds.put("byReason", holdsByReason);
		out.put("legalHolds", holds);
		final Map<String, Integer> persons = new TreeMap<>();
		for (final Adaptation s : select("/root/DataSubject", null))
			persons.merge(s.getString(Path.parse("./status")) == null ? "ACTIVE" : s.getString(Path.parse("./status")), 1, Integer::sum);
		out.put("persons", persons);
		final Map<String, Integer> orders = new TreeMap<>();
		for (final Adaptation e : select("/root/RequestExecution", "osd:is-not-null(./system) and not(./status='DONE')"))
			orders.merge(e.getString(Path.parse("./system")) + " · " + e.getString(Path.parse("./status")), 1, Integer::sum);
		out.put("ordersPending", orders);

		// transfer gaps, every domain
		final List<Map<String, Object>> gaps = new ArrayList<>();
		final Transfers transfers = new Transfers(this.repository, this.locale);
		for (final Adaptation domain : select("/root/RegisteredDomain", "./active='true'"))
			for (final Map<String, Object> gap : transfers.gaps(domain.getString(Path.parse("./code"))))
			{
				gap.remove("persons");
				gap.put("domain", domain.getString(Path.parse("./code")));
				gaps.add(gap);
			}
		out.put("transferGaps", gaps);
		return out;
	}

	private List<String> labels(final String pTable, final List<?> pCodes)
	{
		final List<String> out = new ArrayList<>();
		for (final Object code : pCodes == null ? java.util.Collections.emptyList() : pCodes)
		{
			final Adaptation row = byKey(pTable, String.valueOf(code));
			out.add(row == null ? String.valueOf(code) : Localized.text(row, "./label", this.locale));
		}
		return out;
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

	private static Date plusDays(final Date pDate, final int pDays)
	{
		final Calendar c = Calendar.getInstance();
		c.setTime(pDate);
		c.add(Calendar.DAY_OF_MONTH, pDays);
		return c.getTime();
	}

	static String day(final Date pDate)
	{
		return pDate == null ? null : new java.text.SimpleDateFormat("yyyy-MM-dd").format(pDate);
	}

	private static String q(final String pText)
	{
		return pText == null ? "" : pText.replace("'", "''");
	}
}
