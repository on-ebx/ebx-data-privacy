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

/** "Record of processing (art. 30)", on the processing activities: the register as one printable document. */
public final class RegisterService extends ReportPage
{
	public static final String NAME = "Article30Register";

	@Override
	String title(final Locale pLocale)
	{
		return t(pLocale, "Registre des activités de traitement (RGPD art. 30)", "Record of processing activities (GDPR art. 30)");
	}

	@Override
	String html(final Locale pLocale)
	{
		final List<Map<String, Object>> activities = new Reports(Repository.getDefault(), pLocale).register(null);
		final StringBuilder out = new StringBuilder();
		out.append("<p style=\"color:#555;margin:0 0 6px\">").append(t(pLocale, "Établi le ", "Drawn up on "))
			.append(new java.text.SimpleDateFormat(Localized.french(pLocale) ? "dd/MM/yyyy" : "yyyy-MM-dd").format(new java.util.Date())).append(" · ").append(activities.size())
			.append(t(pLocale, " activité(s) en vigueur.", " activity(ies) in force.")).append("</p>");
		int index = 0;
		for (final Map<String, Object> a : activities)
		{
			index++;
			out.append("<div style=\"border:1px solid #e0e7ff;border-radius:8px;padding:10px 14px;margin:12px 0;page-break-inside:avoid\">")
				.append("<h2 style=\"margin:0 0 4px;font-size:16px;color:#3730a3\">").append(index).append(". ").append(esc(a.get("name"))).append("</h2>")
				.append("<p style=\"margin:0 0 8px;color:#444\">").append(esc(a.get("description"))).append("</p>")
				.append("<table style=\"border-collapse:collapse;width:100%\">");
			row(out, t(pLocale, "Rôle", "Role"), esc(a.get("controllerRole")) + " · " + esc(a.get("internalOwner")) + " · " + esc(a.get("domain")));
			row(out, t(pLocale, "Personnes concernées", "Data subjects"), esc(String.join(", ", strings(a.get("subjectCategories")))));
			row(out, t(pLocale, "Données traitées", "Personal data"), esc(String.join(", ", strings(a.get("dataCategories")))));
			final StringBuilder purposes = new StringBuilder();
			for (final Object o : (List<?>) a.get("purposes"))
			{
				final Map<?, ?> p = (Map<?, ?>) o;
				purposes.append("<div>• <b>").append(esc(p.get("label"))).append("</b> — ").append(esc(p.get("legalBasis")));
				if (p.get("retentionMonths") != null)
					purposes.append(" — ").append(t(pLocale, "conservation ", "kept ")).append(p.get("retentionMonths")).append(t(pLocale, " mois ", " months ")).append(start(pLocale, p.get("retentionStart")));
				if (Boolean.TRUE.equals(p.get("consentRequired")))
					purposes.append(" ").append(chip("neutral", t(pLocale, "consentement", "consent")));
				if (Boolean.TRUE.equals(p.get("saleOrSharing")))
					purposes.append(" ").append(chip("warn", t(pLocale, "vente ou partage (CCPA)", "sale or sharing (CCPA)")));
				purposes.append("</div>");
			}
			row(out, t(pLocale, "Finalités, bases légales, durées", "Purposes, legal bases, retention"), purposes.toString());
			final StringBuilder transfers = new StringBuilder();
			for (final Object o : (List<?>) a.get("transfers"))
			{
				final Map<?, ?> tr = (Map<?, ?>) o;
				transfers.append("<div>• <b>").append(esc(tr.get("recipient"))).append("</b> (").append(esc(tr.get("country"))).append(")");
				for (final Map.Entry<?, ?> s : ((Map<?, ?>) tr.get("safeguards")).entrySet())
					transfers.append("<br>&nbsp;&nbsp;").append(esc(s.getKey())).append(t(pLocale, " : ", ": ")).append(esc(s.getValue()));
				transfers.append("</div>");
			}
			row(out, t(pLocale, "Destinataires et transferts", "Recipients and transfers"),
				transfers.length() == 0 ? t(pLocale, "aucun destinataire extérieur", "no external recipient") : transfers.toString());
			row(out, t(pLocale, "Mesures de sécurité", "Security measures"), esc(a.get("securityMeasures")));
			row(out, t(pLocale, "Analyse d'impact", "Impact assessment"), Boolean.TRUE.equals(a.get("dpiaRequired"))
				? (Boolean.TRUE.equals(a.get("dpiaDone")) ? chip("ok", t(pLocale, "faite le ", "done on ") + esc(a.get("dpiaDate"))) : chip("bad", t(pLocale, "requise, non faite", "required, not done")))
				: t(pLocale, "non requise", "not required"));
			out.append("</table></div>");
		}
		return out.toString();
	}

	private static String start(final Locale pLocale, final Object pStart)
	{
		switch (String.valueOf(pStart))
		{
		case "END_OF_RELATION":
			return t(pLocale, "après la fin de la relation", "after the end of the relation");
		case "LAST_CONTACT":
			return t(pLocale, "après le dernier contact", "after the last contact");
		case "COLLECTION":
			return t(pLocale, "après la collecte", "after collection");
		case "END_OF_CONTRACT":
			return t(pLocale, "après la fin du contrat", "after the end of the contract");
		default:
			return "";
		}
	}

	private static void row(final StringBuilder pOut, final String pLabel, final String pHtml)
	{
		pOut.append("<tr style=\"vertical-align:top\"><td style=\"padding:3px 10px 3px 0;width:230px;color:#555\">").append(pLabel)
			.append("</td><td style=\"padding:3px 0\">").append(pHtml == null || pHtml.isEmpty() ? "—" : pHtml).append("</td></tr>");
	}

	@SuppressWarnings("unchecked")
	private static List<String> strings(final Object pValue)
	{
		return pValue == null ? java.util.Collections.emptyList() : (List<String>) pValue;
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
			return new RegisterService();
		}

		@Override
		public void defineActivation(final ActivationContextOnTableView pContext)
		{
			activate(pContext, "/root/ProcessingActivity");
		}

		@Override
		public void defineProperties(final UserServicePropertiesDefinitionContext pContext)
		{
			pContext.setGroup(com.on.ebx.privacy.PrivacyModuleRegistration.SERVICE_GROUP);
			pContext.setLabel(text("Registre (art. 30)", "Record (art. 30)"));
			pContext.setDescription(text("Le registre des activités de traitement, imprimable.", "The record of processing activities, printable."));
		}

		@Override
		public void declareWebComponent(final WebComponentDeclarationContext pContext)
		{
		}
	}
}
