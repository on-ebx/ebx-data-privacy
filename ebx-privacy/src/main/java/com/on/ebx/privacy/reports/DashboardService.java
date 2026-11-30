package com.on.ebx.privacy.reports;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.on.ebx.privacy.Localized;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.service.ServiceKey;
import com.orchestranetworks.ui.selection.TableViewEntitySelection;
import com.orchestranetworks.userservice.UserService;
import com.orchestranetworks.userservice.declaration.ActivationContextOnTableView;
import com.orchestranetworks.userservice.declaration.UserServiceDeclaration;
import com.orchestranetworks.userservice.declaration.UserServicePropertiesDefinitionContext;
import com.orchestranetworks.userservice.declaration.WebComponentDeclarationContext;

/** "Dashboard", on the requests: what needs the privacy office now, then the state of requests, breaches, consents, holds. */
public final class DashboardService extends ReportPage
{
	public static final String NAME = "PrivacyDashboard";

	@Override
	String title(final Locale pLocale)
	{
		return t(pLocale, "Tableau de bord — protection des données", "Dashboard — data protection");
	}

	@Override
	@SuppressWarnings("unchecked")
	String html(final Locale pLocale)
	{
		final Map<String, Object> d = new Reports(Repository.getDefault(), pLocale).dashboard();
		final Map<String, Object> requests = (Map<String, Object>) d.get("requests");
		final Map<String, Object> breaches = (Map<String, Object>) d.get("breaches");
		final Map<String, Object> holds = (Map<String, Object>) d.get("legalHolds");
		final Map<String, Object> consents = (Map<String, Object>) d.get("consents");
		final List<Map<String, Object>> gaps = (List<Map<String, Object>>) d.get("transferGaps");
		final StringBuilder out = new StringBuilder("<div style=\"display:flex;flex-wrap:wrap;gap:10px;margin:4px 0 8px\">");
		tile(out, t(pLocale, "Demandes ouvertes", "Open requests"), requests.get("open"), "neutral");
		tile(out, t(pLocale, "Demandes en retard", "Overdue requests"), requests.get("overdue"), number(requests.get("overdue")) > 0 ? "bad" : "ok");
		tile(out, t(pLocale, "Échéance sous 7 jours", "Due within 7 days"), requests.get("dueWithinAWeek"), number(requests.get("dueWithinAWeek")) > 0 ? "warn" : "ok");
		tile(out, t(pLocale, "Répondues à temps (90 j)", "Answered on time (90 d)"), requests.get("onTimeRate") == null ? "—" : requests.get("onTimeRate") + " %", "neutral");
		tile(out, t(pLocale, "Délai moyen de réponse", "Average time to answer"), requests.get("averageDaysToAnswer") == null ? "—" : requests.get("averageDaysToAnswer") + t(pLocale, " j", " d"), "neutral");
		tile(out, t(pLocale, "Violations ouvertes", "Open breaches"), breaches.get("open"), number(breaches.get("open")) > 0 ? "warn" : "ok");
		tile(out, t(pLocale, "Notifications en retard", "Notifications overdue"), breaches.get("notificationsOverdue"), number(breaches.get("notificationsOverdue")) > 0 ? "bad" : "ok");
		tile(out, t(pLocale, "Notifications sous 24 h", "Notifications due in 24 h"), breaches.get("notificationsDueWithin24h"), number(breaches.get("notificationsDueWithin24h")) > 0 ? "warn" : "ok");
		tile(out, t(pLocale, "Gels légaux actifs", "Active legal holds"), holds.get("active"), "neutral");
		tile(out, t(pLocale, "Écarts de transfert", "Transfer gaps"), gaps.size(), gaps.isEmpty() ? "ok" : "bad");
		out.append("</div>");

		final List<Map<String, Object>> overdue = (List<Map<String, Object>>) requests.get("overdueList");
		if (!overdue.isEmpty())
		{
			out.append(h2(t(pLocale, "Demandes en retard", "Overdue requests"))).append(table(new String[] { t(pLocale, "Demande", "Request"), "Type",
				t(pLocale, "Échéance", "Deadline"), t(pLocale, "Retard", "Late by"), t(pLocale, "Statut", "Status") }));
			for (final Map<String, Object> r : overdue)
				out.append(tr(esc(r.get("request")), esc(Localized.code("requestType", r.get("type"), pLocale)), esc(r.get("dueDate")), chip("bad", r.get("daysLate") + t(pLocale, " j", " d")),
					esc(Localized.code("status", r.get("status"), pLocale))));
			out.append("</table>");
		}
		final List<Map<String, Object>> urgent = (List<Map<String, Object>>) breaches.get("urgent");
		if (!urgent.isEmpty())
		{
			out.append(h2(t(pLocale, "Notifications de violation à faire", "Breach notifications to make"))).append(table(new String[] { t(pLocale, "Violation", "Breach"),
				t(pLocale, "Réglementation", "Regulation"), t(pLocale, "Autorité", "Authority"), t(pLocale, "Échéance", "Deadline"), t(pLocale, "Statut", "Status") }));
			for (final Map<String, Object> u : urgent)
				out.append(tr(esc(u.get("breach")) + " — " + esc(u.get("title")), esc(u.get("regulation")), esc(u.get("authority")),
					u.get("dueAt") == null ? t(pLocale, "au plus vite", "as soon as possible") : esc(u.get("dueAt")),
					"OVERDUE".equals(u.get("status")) ? chip("bad", t(pLocale, "en retard", "overdue")) : chip("warn", u.get("hoursLeft") + " h")));
			out.append("</table>");
		}
		if (!gaps.isEmpty())
		{
			out.append(h2(t(pLocale, "Transferts sans garantie", "Transfers without a safeguard"))).append(table(new String[] { t(pLocale, "Domaine", "Domain"),
				t(pLocale, "Destinataire", "Recipient"), t(pLocale, "Pays", "Country"), t(pLocale, "Réglementation", "Regulation"), t(pLocale, "Personnes", "Persons") }));
			for (final Map<String, Object> g : gaps)
				out.append(tr(esc(g.get("domain")), esc(g.get("recipient")), esc(g.get("country")), chip("bad", esc(g.get("regulation"))), esc(g.get("count"))));
			out.append("</table>");
		}
		out.append("<div style=\"display:flex;flex-wrap:wrap;gap:24px\">");
		block(out, t(pLocale, "Demandes ouvertes par type", "Open requests by type"), (Map<String, ?>) requests.get("openByType"), "requestType", pLocale);
		block(out, t(pLocale, "Demandes ouvertes par réglementation", "Open requests by regulation"), (Map<String, ?>) requests.get("openByRegulation"), null, pLocale);
		block(out, t(pLocale, "Demandes par statut", "Requests by status"), (Map<String, ?>) requests.get("byStatus"), "status", pLocale);
		block(out, t(pLocale, "Consentements en cours", "Current consents"), (Map<String, ?>) consents.get("byStatus"), "status", pLocale);
		block(out, t(pLocale, "Personnes par statut", "Persons by status"), (Map<String, ?>) d.get("persons"), "status", pLocale);
		block(out, t(pLocale, "Gels actifs par motif", "Active holds by reason"), (Map<String, ?>) holds.get("byReason"), "reason", pLocale);
		block(out, t(pLocale, "Ordres aux systèmes externes en cours", "Orders to external systems in progress"), (Map<String, ?>) d.get("ordersPending"), "status", pLocale);
		out.append("</div><p style=\"color:#555;margin-top:10px\">").append(t(pLocale, "Retraits de consentement sur 30 jours : ", "Consent withdrawals over 30 days: "))
			.append(consents.get("withdrawnLast30Days")).append(" · ").append(t(pLocale, "gels se terminant sous 90 jours : ", "holds ending within 90 days: "))
			.append(holds.get("endingWithin90Days")).append("</p>");
		return out.toString();
	}

	private static int number(final Object pValue)
	{
		return pValue instanceof Number ? ((Number) pValue).intValue() : 0;
	}

	private static void tile(final StringBuilder pOut, final String pLabel, final Object pValue, final String pTone)
	{
		final String color = "ok".equals(pTone) ? "#1b5e20" : "bad".equals(pTone) ? "#b71c1c" : "warn".equals(pTone) ? "#9a3412" : "#1e293b";
		pOut.append("<div style=\"min-width:150px;padding:10px 14px;border:1px solid #e2e8f0;border-radius:8px\"><div style=\"font-size:24px;font-weight:600;color:")
			.append(color).append("\">").append(esc(pValue)).append("</div><div style=\"color:#555;font-size:12px\">").append(pLabel).append("</div></div>");
	}

	private static void block(final StringBuilder pOut, final String pTitle, final Map<String, ?> pCounts, final String pField, final Locale pLocale)
	{
		pOut.append("<div style=\"min-width:220px\">").append(h2(pTitle));
		if (pCounts == null || pCounts.isEmpty())
			pOut.append("<div style=\"color:#888\">—</div>");
		else
			for (final Map.Entry<String, ?> e : pCounts.entrySet())
				pOut.append("<div style=\"display:flex;justify-content:space-between;gap:16px;border-bottom:1px solid #f1f5f9\"><span>").append(esc(codes(pField, e.getKey(), pLocale)))
					.append("</span><b>").append(esc(e.getValue())).append("</b></div>");
		pOut.append("</div>");
	}

	/** The label of a count's key: an enumeration code, or "system · CODE" for the orders; a regulation code stays as it is. */
	private static String codes(final String pField, final String pKey, final Locale pLocale)
	{
		if (pField == null)
			return pKey;
		final int dot = pKey.lastIndexOf(" · ");
		return dot < 0 ? Localized.code(pField, pKey, pLocale) : pKey.substring(0, dot + 3) + Localized.code(pField, pKey.substring(dot + 3), pLocale);
	}

	private static String table(final String[] pHeaders)
	{
		final StringBuilder out = new StringBuilder("<table style=\"border-collapse:collapse;width:100%\"><tr style=\"background:#eef2ff;text-align:left\">");
		for (final String h : pHeaders)
			out.append("<th style=\"padding:4px 8px\">").append(h).append("</th>");
		return out.append("</tr>").toString();
	}

	private static String tr(final String... pCells)
	{
		final StringBuilder out = new StringBuilder("<tr>");
		for (final String c : pCells)
			out.append("<td style=\"padding:4px 8px;border-bottom:1px solid #eee\">").append(c).append("</td>");
		return out.append("</tr>").toString();
	}

	public static final class Declaration implements UserServiceDeclaration.OnTableView
	{
		private final ServiceKey key;

		public Declaration(final String pModule)
		{
			this.key = ServiceKey.forModuleServiceName(pModule, NAME);
		}

		@Override
		public ServiceKey getServiceKey()
		{
			return this.key;
		}

		@Override
		public UserService<TableViewEntitySelection> createUserService()
		{
			return new DashboardService();
		}

		@Override
		public void defineActivation(final ActivationContextOnTableView pContext)
		{
			activate(pContext, "/root/DataSubjectRequest");
		}

		@Override
		public void defineProperties(final UserServicePropertiesDefinitionContext pContext)
		{
			pContext.setGroup(com.on.ebx.privacy.PrivacyModuleRegistration.SERVICE_GROUP);
			pContext.setLabel(text("Tableau de bord", "Dashboard"));
			pContext.setDescription(text("Ce qui attend le DPO : demandes en retard, notifications de violation, écarts de transfert.",
				"What waits for the DPO: overdue requests, breach notifications, transfer gaps."));
		}

		@Override
		public void declareWebComponent(final WebComponentDeclarationContext pContext)
		{
		}
	}
}
