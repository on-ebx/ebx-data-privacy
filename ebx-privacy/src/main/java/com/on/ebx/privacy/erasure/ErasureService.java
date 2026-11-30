package com.on.ebx.privacy.erasure;

import com.on.ebx.privacy.PrivacyRoles;
import java.util.Locale;

import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.base.text.UserMessage;
import com.onwbp.base.text.UserMessageString;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.service.ServiceKey;
import com.orchestranetworks.ui.UIButtonSpecSubmit;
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
 * "Erasure", on an erasure request of DataSubjectRequest: shows what {@link ErasureEngine} will do (each table, each
 * field with its rule, the fields a legal hold keeps, the external systems to notify, the snapshots that keep old values)
 * and runs it on "Erase", after a confirmation. Runs with the user's session; the history step needs an administrator
 * when closed dataspaces must be reopened.
 */
public final class ErasureService implements UserService<RecordEntitySelection>
{
	public static final String NAME = "Erasure";

	private String result;
	private boolean failed;
	private String id;
	private boolean pendingOrders;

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
		pConfigurator.setTitle(t(locale, "Effacement — demande ", "Erasure — request ") + this.id);
		this.pendingOrders = false;
		final StringBuilder html = new StringBuilder("<div style=\"font:13px/1.5 inherit;padding:8px 4px;max-width:1100px\">");
		boolean canRun = false;
		if (this.result != null)
			html.append("<div style=\"padding:10px 12px;border-radius:6px;white-space:pre-wrap;background:").append(this.failed ? "#fdecea" : "#e8f5e9")
				.append("\">").append(this.result).append("</div>");
		try
		{
			final ErasureEngine engine = new ErasureEngine(Repository.getDefault(), pContext.getSession(), locale);
			final ErasureEngine.Plan plan = engine.plan(record);
			final String subjectStatus = statusOf(record);
			final boolean run = engine.alreadyRun(record);
			final boolean done = "ANONYMIZED".equals(subjectStatus) || "ERASED".equals(subjectStatus);
			canRun = !plan.blocked() && !done && !run;
			if (canRun && com.on.ebx.privacy.identity.IdentityChecks.needsVerification(record))
			{
				canRun = false;
				html.append(banner("#fff4e5", t(locale, "Identité du demandeur non vérifiée : l'effacement ne peut pas encore être lancé. Le canal envoie un "
					+ "code à l'adresse connue (identity.challenge), ou le service confirme une autre preuve (identity.confirm).", "The requester's identity is not "
					+ "verified: the erasure cannot be run yet. The channel sends a code to the address on file (identity.challenge), or the office confirms "
					+ "another proof (identity.confirm).")));
			}
			if (run && this.result == null)
				html.append(banner("#e8f5e9", t(locale, "Cette demande a déjà été exécutée : voir ses exécutions et la réponse à la personne. "
					+ "Un nouvel effacement (fin d'un gel légal par exemple) passe par une nouvelle demande.", "This request has already been carried out: "
					+ "see its executions and the answer to the person. A new erasure (when a legal hold ends, say) needs a new request.")));
			else if (done)
				html.append(p(t(locale, "La personne est déjà anonymisée : rien à refaire.", "The person is already anonymized: nothing left to do.")));
			if (plan.blocked())
				html.append(banner("#fff7ed", t(locale, "<b>Effacement bloqué</b> : un gel légal conserve toutes les données de la personne. Refusez la demande en citant le motif.",
					"<b>Erasure blocked</b>: a legal hold keeps all of the person's data. Refuse the request, quoting the reason.")));
			else if (plan.partial())
				html.append(banner("#fff7ed", t(locale, "<b>Effacement partiel</b> : les champs en orange sont conservés au titre d'un gel légal ; tout le reste est effacé.",
					"<b>Partial erasure</b>: the fields in orange are kept under a legal hold; everything else is erased.")));
			if (!plan.holds.isEmpty())
			{
				html.append("<h3 style=\"margin:16px 0 4px;color:#9a3412\">").append(t(locale, "Gels légaux", "Legal holds")).append("</h3><ul style=\"margin:0\">");
				for (final String hold : plan.holds)
					html.append("<li>").append(esc(hold)).append("</li>");
				html.append("</ul>");
			}
			final java.util.List<java.util.Map<String, Object>> orders = run
				? new SystemOrders(Repository.getDefault(), pContext.getSession(), locale).ofRequest(this.id) : java.util.Collections.emptyList();
			if (!orders.isEmpty())
			{
				html.append("<h3 style=\"margin:16px 0 4px;color:#3730a3\">").append(t(locale, "Suivi dans les systèmes externes", "Follow-up in the external systems"))
					.append("</h3><table style=\"border-collapse:collapse;width:100%\"><tr style=\"background:#eef2ff;text-align:left\">")
					.append(th(t(locale, "Système", "System"))).append(th(t(locale, "Clé", "Key"))).append(th(t(locale, "Ordre", "Order")))
					.append(th(t(locale, "Tentatives", "Attempts"))).append(th(t(locale, "Dernier message", "Last message")))
					.append(th(t(locale, "Référence", "Reference"))).append("</tr>");
				for (final java.util.Map<String, Object> order : orders)
				{
					final String status = String.valueOf(order.get("status"));
					if (!"DONE".equals(status))
						this.pendingOrders = true;
					html.append("<tr>").append(td("<b>" + esc(String.valueOf(order.get("system"))) + "</b>")).append(td(esc(String.valueOf(order.get("externalKey")))))
						.append(td(chip(status, orderLabel(locale, status)))).append(td(order.get("attempts") == null ? "0" : String.valueOf(order.get("attempts"))))
						.append(td(esc(order.get("message") == null ? "" : String.valueOf(order.get("message")))))
						.append(td(order.get("referenceStatus") == null ? "" : chip("ANONYMIZED".equals(order.get("referenceStatus")) || "DELETED".equals(order.get("referenceStatus"))
							? "DONE" : "SENT", esc(String.valueOf(order.get("referenceStatus")))))).append("</tr>");
				}
				html.append("</table>");
			}
			html.append("<h3 style=\"margin:16px 0 4px;color:#3730a3\">").append(run ? t(locale, "Ce qui a été fait dans EBX", "What was done in EBX")
				: t(locale, "Ce qui sera fait", "What will be done")).append("</h3>");
			for (final ErasureEngine.TableStep step : plan.tables)
			{
				html.append("<h4 style=\"margin:12px 0 2px\">").append(esc(step.label)).append(" <span style=\"font-weight:normal;color:#555\">(")
					.append(esc(step.tablePath)).append(") · ").append(step.recordKeys.size()).append(t(locale, " enregistrement(s) · ", " record(s) · "))
					.append(action(locale, step.action)).append(step.historized ? t(locale, " · historique compris", " · history included") : "")
					.append("</span></h4>");
				if (step.fields.isEmpty())
				{
					html.append(p(t(locale, "Aucun champ classé : rien à modifier dans cette table.", "No classified field: nothing to change in this table.")));
					continue;
				}
				html.append("<table style=\"border-collapse:collapse;width:100%\"><tr style=\"background:#eef2ff;text-align:left\">")
					.append(th(t(locale, "Champ", "Field"))).append(th(t(locale, "Catégorie", "Category"))).append(th(t(locale, "Règle", "Rule"))).append("</tr>");
				for (final ErasureEngine.FieldStep field : step.fields)
					html.append("<tr style=\"").append(field.held ? "background:#fff7ed" : "").append("\">").append(td(esc(field.label)))
						.append(td(esc(field.category))).append(td(field.held ? "<b style=\"color:#c2410c\">" + t(locale, "conservé (gel légal)", "kept (legal hold)") + "</b>"
							: "DELETE".equals(step.action) ? t(locale, "supprimé", "deleted") : esc(rule(locale, field.rule))))
						.append("</tr>");
				html.append("</table>");
			}
			if (orders.isEmpty() && !plan.systems.isEmpty())
			{
				html.append("<h3 style=\"margin:16px 0 4px;color:#3730a3\">").append(t(locale, "Systèmes à prévenir", "Systems to notify")).append("</h3><ul style=\"margin:0\">");
				for (final String system : plan.systems)
					html.append("<li>").append(esc(system)).append("</li>");
				html.append("</ul>");
			}
			if (plan.snapshots > 0)
				html.append(banner("#f1f5f9", plan.snapshots + t(locale, " instantané(s) du jeu de données gardent les anciennes valeurs : un instantané n'est pas de "
					+ "l'historique et n'est pas réécrit. Fermez-les selon votre politique de conservation.", " snapshot(s) of the dataset keep the old values: a snapshot is "
					+ "not history and is not rewritten. Close them according to your retention policy.")));
		}
		catch (final RuntimeException e)
		{
			html.append(banner("#fdecea", esc(e.getMessage())));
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
		if (canRun)
		{
			final UIButtonSpecSubmit erase = pConfigurator.newSubmitButton(t(locale, "Effacer", "Erase"), this::erase);
			erase.setConfirmationMessage(text("Effacer les données de cette personne, historique compris ? Cette opération est irréversible.",
				"Erase this person's data, history included? This cannot be undone."));
			pConfigurator.setRightButtons(pConfigurator.newCloseButton(), erase);
		}
		else if (this.pendingOrders)
		{
			final UIButtonSpecSubmit sync = pConfigurator.newSubmitButton(t(locale, "Relancer les envois et lire les accusés", "Resend and read the acknowledgements"),
				this::sync);
			pConfigurator.setRightButtons(pConfigurator.newCloseButton(), sync);
		}
		else
			pConfigurator.setRightButtons(pConfigurator.newCloseButton());
	}

	/** Sends the orders waiting or failed, then reads the acknowledgements waiting on Kafka. */
	private UserServiceEventOutcome sync(final UserServiceEventContext pEvent)
	{
		final Locale locale = pEvent.getSession().getLocale();
		try
		{
			final SystemOrders orders = new SystemOrders(Repository.getDefault(), pEvent.getSession(), locale);
			final SystemOrders.Report report = orders.dispatch(this.id, true);
			final java.util.Map<String, Object> acks = orders.importAcknowledgements();
			this.failed = acks.containsKey("error");
			this.result = report.orders.size() + t(locale, " ordre(s) envoyé(s) ou relancé(s) ; ", " order(s) sent or resent; ")
				+ (acks.containsKey("error") ? t(locale, "lecture des accusés impossible : ", "could not read the acknowledgements: ") + esc(String.valueOf(acks.get("error")))
					: acks.get("updated") + t(locale, " accusé(s) de réception lu(s).", " acknowledgement(s) read."));
		}
		catch (final RuntimeException e)
		{
			this.failed = true;
			this.result = esc(e.getMessage());
		}
		return null;
	}

	private static String orderLabel(final Locale pLocale, final String pStatus)
	{
		switch (pStatus)
		{
		case "TO_SEND":
			return t(pLocale, "à envoyer", "to send");
		case "SENT":
			return t(pLocale, "envoyé, en attente", "sent, waiting");
		case "DONE":
			return t(pLocale, "fait", "done");
		case "FAILED":
			return t(pLocale, "échec", "failed");
		case "BLOCKED_BY_HOLD":
			return t(pLocale, "bloqué (gel légal)", "blocked (legal hold)");
		default:
			return pStatus;
		}
	}

	private static String chip(final String pStatus, final String pLabel)
	{
		final String colors = "DONE".equals(pStatus) ? "#e8f5e9;color:#1b5e20" : "FAILED".equals(pStatus) ? "#fdecea;color:#b71c1c"
			: "TO_SEND".equals(pStatus) ? "#fff7ed;color:#9a3412" : "#e3f2fd;color:#0d47a1";
		return "<span style=\"display:inline-block;padding:1px 8px;border-radius:10px;font-size:12px;white-space:nowrap;background:" + colors + "\">" + pLabel + "</span>";
	}

	private UserServiceEventOutcome erase(final UserServiceEventContext pEvent)
	{
		final Locale locale = pEvent.getSession().getLocale();
		try
		{
			final ErasureEngine engine = new ErasureEngine(Repository.getDefault(), pEvent.getSession(), locale);
			final Adaptation request = engine.request(this.id);
			final ErasureEngine.Outcome outcome = engine.execute(request, engine.plan(request));
			final StringBuilder out = new StringBuilder(t(locale, "<b>Effacement fait</b> en ", "<b>Erasure done</b> in ")).append(outcome.millis).append(" ms. ");
			for (final java.util.Map.Entry<String, int[]> entry : outcome.perTable.entrySet())
				out.append(esc(entry.getKey())).append(" : ").append(entry.getValue()[0]).append(t(locale, " enregistrement(s), ", " record(s), "))
					.append(entry.getValue()[1]).append(t(locale, " ligne(s) d'historique. ", " history row(s). "));
			if (outcome.reopened > 0)
				out.append(outcome.reopened).append(t(locale, " espace(s) fermé(s) rouvert(s) puis refermé(s). ", " closed dataspace(s) reopened then closed. "));
			if (!outcome.closeErrors.isEmpty())
				out.append(t(locale, "À refermer à la main : ", "To close by hand: ")).append(esc(outcome.closeErrors));
			out.append(t(locale, "La réponse à la personne est écrite dans la demande.", "The answer to the person is written into the request."));
			this.failed = false;
			this.result = out.toString();
		}
		catch (final RuntimeException e)
		{
			this.failed = true;
			this.result = esc(e.getMessage());
		}
		return null;
	}

	private static String statusOf(final Adaptation pRequest)
	{
		final String subject = pRequest.getString(Path.parse("./subject"));
		if (subject == null)
			return null;
		final Adaptation person = pRequest.getContainer().getTable(Path.parse("/root/DataSubject"))
			.lookupAdaptationByPrimaryKey(com.onwbp.adaptation.PrimaryKey.parseString(subject));
		return person == null ? null : person.getString(Path.parse("./status"));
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

	private static String action(final Locale pLocale, final String pAction)
	{
		switch (pAction)
		{
		case "DELETE":
			return t(pLocale, "suppression", "deletion");
		case "ANONYMIZE":
			return t(pLocale, "anonymisation", "anonymization");
		default:
			return t(pLocale, "aucune modification", "no change");
		}
	}

	private static String rule(final Locale pLocale, final String pRule)
	{
		switch (pRule == null ? "" : pRule)
		{
		case "EMPTY":
			return t(pLocale, "vidé", "emptied");
		case "MASK":
			return t(pLocale, "masqué (***)", "masked (***)");
		case "YEAR_ONLY":
			return t(pLocale, "année seule", "year only");
		case "FIXED":
			return t(pLocale, "valeur fixe", "fixed value");
		case "UNIQUE_TOKEN":
			return t(pLocale, "jeton unique", "unique token");
		default:
			return pRule;
		}
	}

	private static String banner(final String pBackground, final String pHtml)
	{
		return "<p style=\"padding:10px 12px;border-radius:6px;background:" + pBackground + "\">" + pHtml + "</p>";
	}

	private static String p(final String pHtml)
	{
		return "<p style=\"margin:2px 0 6px;color:#555\">" + pHtml + "</p>";
	}

	private static String th(final String pText)
	{
		return "<th style=\"padding:4px 8px;border-bottom:1px solid #c7d2fe\">" + pText + "</th>";
	}

	private static String td(final String pHtml)
	{
		return "<td style=\"padding:4px 8px;border-bottom:1px solid #eee\">" + pHtml + "</td>";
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

	/** Offered on the erasure requests of DataSubjectRequest in the Privacy dataset; also a workflow user task. */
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
			return new ErasureService();
		}

		@Override
		public void defineActivation(final ActivationContextOnRecord pContext)
		{
			pContext.includeAllDatasets();
			pContext.includeSchemaNodesMatching(Path.parse("/root/DataSubjectRequest"));
			pContext.setPermissionRule(pRule -> {
				final Adaptation dataset = pRule.getEntitySelection().getDataset();
				final Adaptation record = pRule.getEntitySelection().getRecord();
				return PrivacyRoles.can(pRule.getSession(), PrivacyRoles.Capability.ERASE)
					&& DomainAnalyzer.PRIVACY_DATASET.equals(dataset.getAdaptationName().getStringName())
					&& DomainAnalyzer.PRIVACY_DATASPACE.equals(dataset.getHome().getKey().getName())
					&& record != null && "ERASURE".equals(record.getString(Path.parse("./requestType")))
						? UserServicePermission.getEnabled() : UserServicePermission.getDisabled();
			});
		}

		@Override
		public void defineProperties(final UserServicePropertiesDefinitionContext pContext)
		{
			pContext.setGroup(com.on.ebx.privacy.PrivacyModuleRegistration.SERVICE_GROUP);
			pContext.setLabel(text("Effacement", "Erasure"));
			pContext.setDescription(text("Montre puis exécute l'effacement de la personne (valeurs courantes et historique), en respectant les gels légaux.",
				"Shows then carries out the erasure of the person (current values and history), honouring legal holds."));
		}

		@Override
		public void declareWebComponent(final WebComponentDeclarationContext pContext)
		{
			// a user task of the PrivacyRequest workflow; auto-complete: the task's own buttons send or refuse the answer
			pContext.setAvailableAsWorkflowUserTask(true, true);
		}
	}
}
