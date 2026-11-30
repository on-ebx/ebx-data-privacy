package com.on.ebx.privacy.breach;

import com.on.ebx.privacy.PrivacyRoles;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.base.text.UserMessage;
import com.onwbp.base.text.UserMessageString;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.service.ServiceKey;
import com.orchestranetworks.ui.selection.RecordEntitySelection;
import com.orchestranetworks.userservice.UserService;
import com.orchestranetworks.userservice.UserServiceDisplayConfigurator;
import com.orchestranetworks.userservice.UserServiceEventContext;
import com.orchestranetworks.userservice.UserServiceEventOutcome;
import com.orchestranetworks.userservice.UserServiceObjectContextBuilder;
import com.orchestranetworks.userservice.UserServicePane;
import com.orchestranetworks.userservice.UserServicePaneContext;
import com.orchestranetworks.userservice.UserServicePaneWriter;
import com.orchestranetworks.userservice.UserServiceProcessEventOutcomeContext;
import com.orchestranetworks.userservice.UserServiceSetupDisplayContext;
import com.orchestranetworks.userservice.UserServiceSetupObjectContext;
import com.orchestranetworks.userservice.UserServiceValidateContext;
import com.orchestranetworks.userservice.declaration.ActivationContextOnRecord;
import com.orchestranetworks.userservice.declaration.UserServiceDeclaration;
import com.orchestranetworks.userservice.declaration.UserServicePropertiesDefinitionContext;
import com.orchestranetworks.userservice.declaration.WebComponentDeclarationContext;
import com.orchestranetworks.userservice.permission.UserServicePermission;

/**
 * "Notification calendar", on a DataBreach: who must be told by when (authority, deadline and time left, persons
 * concerned, persons to inform), as {@link BreachPlanner} computed it; "Compute the calendar" recomputes it after a change
 * of risk or scope. A notification is recorded in its own record (date, reference, reasons of a delay): the data model
 * sets its status and refuses a late date without reasons.
 */
public final class BreachCalendarService implements UserService<RecordEntitySelection>
{
	public static final String NAME = "BreachCalendar";

	private String id;
	private String result;
	private boolean failed;

	@Override
	public void setupObjectContext(final UserServiceSetupObjectContext<RecordEntitySelection> pContext, final UserServiceObjectContextBuilder pBuilder)
	{
	}

	@Override
	public void setupDisplay(final UserServiceSetupDisplayContext<RecordEntitySelection> pContext, final UserServiceDisplayConfigurator pConfigurator)
	{
		final Locale locale = pContext.getSession().getLocale();
		final Adaptation record = pContext.getEntitySelection().getRecord();
		this.id = String.valueOf(record.get(Path.parse("./id")));
		pConfigurator.setTitle(t(locale, "Calendrier de notification — violation ", "Notification calendar — breach ") + this.id);
		final StringBuilder html = new StringBuilder("<div style=\"font:13px/1.5 inherit;padding:8px 4px;max-width:1200px\">");
		if (this.result != null)
			html.append("<div style=\"padding:10px 12px;border-radius:6px;margin-bottom:8px;background:").append(this.failed ? "#fdecea" : "#e8f5e9")
				.append("\">").append(this.result).append("</div>");
		try
		{
			final BreachPlanner planner = new BreachPlanner(Repository.getDefault(), pContext.getSession());
			final java.util.Date discovered = record.getDate(Path.parse("./discoveredAt"));
			html.append("<p style=\"margin:0 0 8px\"><b>").append(esc(record.getString(Path.parse("./title")))).append("</b><br>")
				.append(t(locale, "Découverte le ", "Discovered on ")).append(BreachPlanner.instant(discovered) == null ? "?" : BreachPlanner.instant(discovered).replace('T', ' '))
				.append(discovered == null ? "" : " (" + t(locale, "il y a ", "") + (System.currentTimeMillis() - discovered.getTime()) / 3_600_000L + " h"
					+ t(locale, "", " ago") + ")")
				.append(" · ").append(t(locale, "risque ", "risk ")).append(chip(riskTone(record.getString(Path.parse("./riskLevel"))), esc(com.on.ebx.privacy.Localized.code("riskLevel", record.getString(Path.parse("./riskLevel")), locale).toLowerCase(locale))))
				.append("</p>");
			final List<Map<String, Object>> calendar = planner.calendar(this.id);
			if (calendar.isEmpty())
				html.append("<p style=\"padding:10px 12px;border-radius:6px;background:#fff7ed\">")
					.append(t(locale, "Aucun calendrier : renseignez les pays touchés (onglet « Personnes touchées par pays ») puis calculez-le.",
						"No calendar yet: fill the countries affected (\"Persons affected per country\") then compute it."))
					.append("</p>");
			else
			{
				html.append("<table style=\"border-collapse:collapse;width:100%\"><tr style=\"background:#eef2ff;text-align:left\">")
					.append(th(t(locale, "Réglementation", "Regulation"))).append(th(t(locale, "Autorité", "Authority")))
					.append(th(t(locale, "Pays · personnes", "Countries · persons"))).append(th(t(locale, "Échéance", "Deadline")))
					.append(th(t(locale, "Statut", "Status"))).append(th(t(locale, "Personnes à informer", "Persons to inform"))).append("</tr>");
				for (final Map<String, Object> line : calendar)
				{
					final String status = String.valueOf(line.get("status"));
					final Object hours = line.get("hoursLeft");
					final String due = line.get("dueAt") == null ? t(locale, "sans délai fixe (au plus vite)", "no fixed deadline (as soon as possible)")
						: String.valueOf(line.get("dueAt")).replace('T', ' ');
					final String left = hours == null || "NOTIFIED".equals(status) || "NOTIFIED_LATE".equals(status) || "NOT_REQUIRED".equals(status) ? ""
						: " " + chip(((Number) hours).longValue() < 0 ? "bad" : ((Number) hours).longValue() < 24 ? "warn" : "ok",
							((Number) hours).longValue() < 0 ? t(locale, "dépassée de ", "overdue by ") + -((Number) hours).longValue() + " h"
								: t(locale, "reste ", "") + hours + " h" + t(locale, "", " left"));
					final String authorityName = line.get("authorityName") == null ? String.valueOf(line.get("authority")) : String.valueOf(line.get("authorityName"));
					final String authority = line.get("notificationUrl") == null ? esc(authorityName)
						: "<a href=\"" + esc(String.valueOf(line.get("notificationUrl"))) + "\" target=\"_blank\">" + esc(authorityName) + "</a>";
					String persons = "—";
					if (Boolean.TRUE.equals(line.get("subjectsRequired")))
						persons = line.get("subjectsInformedAt") != null ? chip("ok", t(locale, "informées le ", "informed on ") + String.valueOf(line.get("subjectsInformedAt")).replace('T', ' '))
							: chip("warn", t(locale, "à informer", "to inform") + (line.get("subjectsDueAt") == null ? "" : t(locale, " avant le ", " by ")
								+ String.valueOf(line.get("subjectsDueAt")).replace('T', ' ')));
					html.append("<tr style=\"vertical-align:top\">").append(td("<b>" + esc(String.valueOf(line.get("regulation"))) + "</b>"))
						.append(td(authority + (line.get("reference") == null ? "" : "<br><span style=\"color:#555\">" + t(locale, "réf. ", "ref. ") + esc(String.valueOf(line.get("reference"))) + "</span>")))
						.append(td(esc(String.valueOf(line.get("countries"))) + " · " + line.get("persons")))
						.append(td(esc(due) + left))
						.append(td(chip(tone(status), label(locale, status)) + (line.get("notifiedAt") == null ? "" : "<br><span style=\"color:#555\">"
							+ String.valueOf(line.get("notifiedAt")).replace('T', ' ') + "</span>")
							+ (line.get("lateReason") == null ? "" : "<br><span style=\"color:#9a3412\">" + esc(String.valueOf(line.get("lateReason"))) + "</span>")))
						.append(td(persons)).append("</tr>")
						.append("<tr><td></td><td colspan=\"5\" style=\"padding:0 8px 6px;color:#666;font-size:12px;border-bottom:1px solid #eee\">")
						.append(esc(String.valueOf(line.get("rule")))).append("</td></tr>");
				}
				html.append("</table><p style=\"color:#555;margin-top:8px\">")
					.append(t(locale, "Pour enregistrer une notification : ouvrez-la dans l'onglet « Notifications » et saisissez sa date, la référence de l'autorité et, si elle est tardive, les motifs du retard.",
						"To record a notification: open it in the \"Notifications\" tab and enter its date, the authority's reference and, when late, the reasons for the delay."))
					.append("</p>");
			}
		}
		catch (final RuntimeException e)
		{
			html.append("<p style=\"padding:10px 12px;border-radius:6px;background:#fdecea\">").append(esc(e.getMessage())).append("</p>");
		}
		html.append("</div>");
		final String body = html.toString();
		pConfigurator.setContent(new UserServicePane()
		{
			@Override
			public void writePane(final UserServicePaneContext pPane, final UserServicePaneWriter pWriter)
			{
				pWriter.add(body);
			}
		});
		if (PrivacyRoles.can(pContext.getSession(), PrivacyRoles.Capability.HANDLE_BREACHES))
			pConfigurator.setRightButtons(pConfigurator.newCloseButton(),
				pConfigurator.newSubmitButton(t(locale, "Calculer le calendrier", "Compute the calendar"), this::plan));
		else
			pConfigurator.setRightButtons(pConfigurator.newCloseButton());
	}

	private UserServiceEventOutcome plan(final UserServiceEventContext pEvent)
	{
		final Locale locale = pEvent.getSession().getLocale();
		try
		{
			final List<Map<String, Object>> calendar = new BreachPlanner(Repository.getDefault(), pEvent.getSession()).plan(this.id);
			long required = calendar.stream().filter(l -> !"NOT_REQUIRED".equals(l.get("status"))).count();
			this.failed = false;
			this.result = t(locale, "Calendrier calculé : ", "Calendar computed: ") + calendar.size() + t(locale, " réglementation(s), ", " regulation(s), ")
				+ required + t(locale, " notification(s) à faire ou faites.", " notification(s) to make or made.");
		}
		catch (final RuntimeException e)
		{
			this.failed = true;
			this.result = esc(e.getMessage());
		}
		return null;
	}

	private static String label(final Locale pLocale, final String pStatus)
	{
		switch (pStatus)
		{
		case "TO_NOTIFY":
			return t(pLocale, "à notifier", "to notify");
		case "NOTIFIED":
			return t(pLocale, "notifiée", "notified");
		case "NOTIFIED_LATE":
			return t(pLocale, "notifiée en retard", "notified late");
		case "OVERDUE":
			return t(pLocale, "en retard", "overdue");
		case "NOT_REQUIRED":
			return t(pLocale, "non requise", "not required");
		default:
			return pStatus;
		}
	}

	private static String tone(final String pStatus)
	{
		return "NOTIFIED".equals(pStatus) ? "ok" : "OVERDUE".equals(pStatus) ? "bad" : "NOTIFIED_LATE".equals(pStatus) || "TO_NOTIFY".equals(pStatus) ? "warn" : "neutral";
	}

	private static String riskTone(final String pRisk)
	{
		return "HIGH_RISK".equals(pRisk) ? "bad" : "RISK".equals(pRisk) ? "warn" : "neutral";
	}

	private static String chip(final String pTone, final String pLabel)
	{
		final String colors = "ok".equals(pTone) ? "#e8f5e9;color:#1b5e20" : "bad".equals(pTone) ? "#fdecea;color:#b71c1c"
			: "warn".equals(pTone) ? "#fff7ed;color:#9a3412" : "#f1f5f9;color:#334155";
		return "<span style=\"display:inline-block;padding:1px 8px;border-radius:10px;font-size:12px;white-space:nowrap;background:" + colors + "\">" + pLabel + "</span>";
	}

	private static String th(final String pText)
	{
		return "<th style=\"padding:4px 8px;border-bottom:1px solid #c7d2fe\">" + pText + "</th>";
	}

	private static String td(final String pHtml)
	{
		return "<td style=\"padding:4px 8px\">" + pHtml + "</td>";
	}

	private static String t(final Locale pLocale, final String pFrench, final String pEnglish)
	{
		return pLocale != null && "fr".equals(pLocale.getLanguage()) ? pFrench : pEnglish;
	}

	private static String esc(final String pText)
	{
		return pText == null ? "" : pText.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}

	private static UserMessage text(final String pFrench, final String pEnglish)
	{
		final UserMessageString message = new UserMessageString();
		message.setString(Locale.FRENCH, pFrench);
		message.setStringForDefault(pEnglish);
		return message;
	}

	@Override
	public void validate(final UserServiceValidateContext<RecordEntitySelection> pContext)
	{
	}

	@Override
	public UserServiceEventOutcome processEventOutcome(final UserServiceProcessEventOutcomeContext<RecordEntitySelection> pContext, final UserServiceEventOutcome pOutcome)
	{
		return pOutcome;
	}

	/** Offered on the breaches of the Privacy dataset. */
	public static final class Declaration implements UserServiceDeclaration.OnRecord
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
		public UserService<RecordEntitySelection> createUserService()
		{
			return new BreachCalendarService();
		}

		@Override
		public void defineActivation(final ActivationContextOnRecord pContext)
		{
			pContext.includeAllDatasets();
			pContext.includeSchemaNodesMatching(Path.parse("/root/DataBreach"));
			pContext.setPermissionRule(pRule -> {
				final Adaptation dataset = pRule.getEntitySelection().getDataset();
				return PrivacyRoles.can(pRule.getSession(), PrivacyRoles.Capability.VIEW_BREACHES)
					&& DomainAnalyzer.PRIVACY_DATASET.equals(dataset.getAdaptationName().getStringName())
					&& DomainAnalyzer.PRIVACY_DATASPACE.equals(dataset.getHome().getKey().getName())
						? UserServicePermission.getEnabled() : UserServicePermission.getDisabled();
			});
		}

		@Override
		public void defineProperties(final UserServicePropertiesDefinitionContext pContext)
		{
			pContext.setGroup(com.on.ebx.privacy.PrivacyModuleRegistration.SERVICE_GROUP);
			pContext.setLabel(text("Calendrier de notification", "Notification calendar"));
			pContext.setDescription(text("Qui notifier, avant quand, selon les réglementations des personnes touchées.",
				"Who to notify, by when, under the regulations of the persons affected."));
		}

		@Override
		public void declareWebComponent(final WebComponentDeclarationContext pContext)
		{
			// none: a record service of the breach form
		}
	}
}
