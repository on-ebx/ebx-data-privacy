package com.on.ebx.privacy.identification;

import com.on.ebx.privacy.PrivacyRoles;
import java.util.ArrayList;
import java.util.List;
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
 * "Identify the person", on a request the automatic search could not settle: what the requester gave, the candidates
 * found (what matches, what differs), and three actions — link the records ticked, confirm that nothing is held, search
 * again. A workflow user task (auto-complete): the task's own button then sends the request on.
 */
public final class IdentifyService implements UserService<RecordEntitySelection>
{
	public static final String NAME = "Identify";
	private static final String PICKS = "pvIdPicks";
	private static final String NOTE = "pvIdNote";

	private String result;
	private boolean failed;
	private String id;

	@Override
	public void setupObjectContext(final UserServiceSetupObjectContext<RecordEntitySelection> pContext, final UserServiceObjectContextBuilder pBuilder)
	{
	}

	@Override
	public void setupDisplay(final UserServiceSetupDisplayContext<RecordEntitySelection> pContext, final UserServiceDisplayConfigurator pConfigurator)
	{
		final Locale locale = pContext.getSession().getLocale();
		final Adaptation request = pContext.getEntitySelection().getRecord();
		this.id = String.valueOf(request.get(Path.parse("./id")));
		pConfigurator.setTitle(t(locale, "Identifier la personne — demande ", "Identify the person — request ") + this.id);
		pConfigurator.setDetectionOfLostModificationDisabled(true);
		final StringBuilder html = new StringBuilder("<div style=\"font:13px/1.5 inherit;padding:8px 4px;max-width:1100px\">");
		if (this.result != null)
			html.append("<p style=\"padding:10px 12px;border-radius:6px;background:").append(this.failed ? "#fdecea" : "#e8f5e9").append("\">")
				.append(this.result).append("</p>");
		final String subject = request.getString(Path.parse("./subject"));
		final String status = request.getString(Path.parse("./identificationStatus"));
		if (subject != null || "CONFIRMED".equals(status))
			html.append("<p style=\"padding:10px 12px;border-radius:6px;background:#e8f5e9\">")
				.append(subject != null ? t(locale, "Identifiée : ", "Identified: ") + esc(subject) : t(locale, "Confirmé : aucune donnée détenue.", "Confirmed: no data held."))
				.append(t(locale, " Vous pouvez valider la tâche.", " You may complete the task.")).append("</p>");
		if (request.getString(Path.parse("./identificationNote")) != null)
			html.append("<p style=\"color:#555\">").append(esc(request.getString(Path.parse("./identificationNote")))).append("</p>");

		// one comparison table: what the requester gave, then each candidate as read live in its domain, value by value
		final PersonFinder.Given given = PersonFinder.Given.of(request);
		final java.util.Map<PersonFinder.Role, String> asked = new java.util.EnumMap<>(PersonFinder.Role.class);
		put(asked, PersonFinder.Role.LAST_NAME, given.lastName);
		put(asked, PersonFinder.Role.FIRST_NAME, given.firstName);
		put(asked, PersonFinder.Role.BIRTH_DATE, given.birthDate == null ? null : new java.text.SimpleDateFormat("yyyy-MM-dd").format(given.birthDate));
		put(asked, PersonFinder.Role.EMAIL, given.email);
		put(asked, PersonFinder.Role.PHONE, given.phone);
		put(asked, PersonFinder.Role.CUSTOMER_ID, given.customerId);
		final List<Adaptation> candidates = PersonFinder.select(request.getContainer().getTable(Path.parse("/root/MatchCandidate")),
			"./request='" + this.id + "'");
		final PersonFinder finder = new PersonFinder(Repository.getDefault(), request.getContainer(), locale, pContext.getSession());
		final List<java.util.Map<PersonFinder.Role, String>> read = new ArrayList<>();
		for (final Adaptation c : candidates)
			read.add(finder.valuesOf(c.getString(Path.parse("./domain")), c.getString(Path.parse("./recordKey"))));
		html.append("<h3 style=\"margin:14px 0 6px;color:#3730a3\">").append(t(locale, "Comparaison", "Comparison")).append("</h3>");
		if (candidates.isEmpty())
			html.append("<p>").append(t(locale, "Aucun candidat dans les domaines enregistrés.", "No candidate in the registered domains.")).append("</p>");
		html.append("<table style=\"border-collapse:collapse;width:100%;table-layout:fixed\"><tr style=\"text-align:left;vertical-align:top\">")
			.append(th("")).append(th("<div style=\"color:#3730a3\">" + t(locale, "Le demandeur", "The requester") + "</div><div style=\"font-weight:400;color:#666\">"
				+ esc(request.getString(Path.parse("./channel"))) + "</div>"));
		for (int i = 0; i < candidates.size(); i++)
		{
			final Adaptation c = candidates.get(i);
			final String value = c.getString(Path.parse("./domain")) + "|" + c.getString(Path.parse("./recordKey"));
			final String confidence = c.getString(Path.parse("./confidence"));
			final String tone = "CERTAIN".equals(confidence) ? "#dcfce7;color:#166534" : "PROBABLE".equals(confidence) ? "#ffedd5;color:#9a3412" : "#f1f5f9;color:#475569";
			html.append(th("<label style=\"display:block\"><input type=\"checkbox\" class=\"pvIdPick\" value=\"" + esc(value) + "\""
				+ (Boolean.TRUE.equals(c.get(Path.parse("./chosen"))) ? " checked" : "") + "> " + esc(c.getString(Path.parse("./recordLabel"))) + "</label>"
				+ "<div style=\"font-weight:400;color:#666\">" + esc(c.getString(Path.parse("./domain"))) + " #" + esc(c.getString(Path.parse("./recordKey")))
				+ " <span style=\"background:" + tone + ";padding:1px 8px;border-radius:10px;font-size:11px;font-weight:600\">" + esc(confidence) + "</span></div>"));
		}
		html.append("</tr>");
		final String[][] rows = { { "LAST_NAME", t(locale, "Nom", "Last name") }, { "FIRST_NAME", t(locale, "Prénom", "First name") },
			{ "FULL_NAME", t(locale, "Nom complet", "Full name") }, { "BIRTH_DATE", t(locale, "Date de naissance", "Birth date") },
			{ "EMAIL", "E-mail" }, { "PHONE", t(locale, "Téléphone", "Phone") }, { "CUSTOMER_ID", t(locale, "Numéro client / clé", "Customer number / key") } };
		for (final String[] r : rows)
		{
			final PersonFinder.Role role = PersonFinder.Role.valueOf(r[0]);
			boolean any = asked.containsKey(role);
			for (final java.util.Map<PersonFinder.Role, String> values : read)
				any |= values != null && values.containsKey(role);
			if (!any)
				continue;
			html.append("<tr><td style=\"padding:4px 8px;border-top:1px solid #eee;color:#555\">").append(esc(r[1])).append("</td>")
				.append("<td style=\"padding:4px 8px;border-top:1px solid #eee;font-weight:600\">").append(esc(asked.get(role))).append("</td>");
			for (final java.util.Map<PersonFinder.Role, String> values : read)
			{
				final String found = values == null ? null : values.get(role);
				final Boolean agrees = PersonFinder.agrees(role == PersonFinder.Role.FULL_NAME ? PersonFinder.Role.FULL_NAME : role,
					role == PersonFinder.Role.FULL_NAME ? asked.get(PersonFinder.Role.LAST_NAME) : asked.get(role), found);
				final String style = Boolean.TRUE.equals(agrees) ? "background:#dcfce7;color:#166534" : Boolean.FALSE.equals(agrees) ? "background:#fee2e2;color:#991b1b" : "color:#333";
				html.append("<td style=\"padding:4px 8px;border-top:1px solid #eee;overflow-wrap:anywhere\"><span style=\"").append(style)
					.append(";padding:1px 6px;border-radius:4px\">").append(values == null ? t(locale, "introuvable", "not found") : esc(found == null ? "—" : found))
					.append("</span></td>");
			}
			html.append("</tr>");
		}
		html.append("</table><p style=\"color:#666;font-size:12px\">").append(t(locale,
			"Vert : identique au demandeur. Rouge : différent. Valeurs lues en direct dans les domaines, rien n'est recopié dans le module.",
			"Green: same as the requester. Red: different. Values read live in the domains, nothing is copied into the module.")).append("</p>");
		html.append("<p style=\"margin:14px 0 4px\">").append(t(locale, "Note (motif, vérifications faites)", "Note (reason, checks made)"))
			.append("</p><textarea name=\"").append(NOTE).append("\" rows=\"2\" style=\"width:100%\"></textarea>")
			.append("<input type=\"hidden\" name=\"").append(PICKS).append("\" id=\"").append(PICKS).append("\" value=\"\">");
		html.append("</div>");
		final String body = html.toString();
		pConfigurator.setContent(new UserServicePane()
		{
			@Override
			public void writePane(final UserServicePaneContext pPane, final UserServicePaneWriter pWriter)
			{
				pWriter.add(body);
				// the ticked candidates travel in one hidden field, posted with EBX's own form
				pWriter.addJS("(function(){var h=document.getElementById('" + PICKS + "');function s(){var v=[];"
					+ "document.querySelectorAll('input.pvIdPick:checked').forEach(function(c){v.push(c.value)});h.value=v.join(',');}"
					+ "document.querySelectorAll('input.pvIdPick').forEach(function(c){c.addEventListener('change',s)});s();})();");
			}
		});
		final UIButtonSpecSubmit link = pConfigurator.newSubmitButton(t(locale, "Rattacher la sélection", "Link the selection"), this::link);
		final UIButtonSpecSubmit none = pConfigurator.newSubmitButton(t(locale, "Aucune donnée détenue", "No data held"), this::none);
		none.setConfirmationMessage(text("Confirmer que nous ne détenons aucune donnée sur cette personne ?", "Confirm that we hold no data on this person?"));
		final UIButtonSpecSubmit again = pConfigurator.newSubmitButton(t(locale, "Relancer la recherche", "Search again"), this::again);
		pConfigurator.setLeftButtons(again);
		pConfigurator.setRightButtons(pConfigurator.newCloseButton(), none, link);
	}

	private UserServiceEventOutcome link(final UserServiceEventContext pEvent)
	{
		final Locale locale = pEvent.getSession().getLocale();
		try
		{
			final String picks = pEvent.getParameter(PICKS);
			final List<Identification.Choice> choices = new ArrayList<>();
			final String note = note(pEvent);
			for (final String pick : picks == null ? new String[0] : picks.split(","))
			{
				final int bar = pick.indexOf('|');
				if (bar > 0)
					choices.add(new Identification.Choice(pick.substring(0, bar), pick.substring(bar + 1),
						note == null ? t(locale, "confirmé par ", "confirmed by ") + pEvent.getSession().getUserReference().getUserId() : note));
			}
			final Identification identification = new Identification(Repository.getDefault(), pEvent.getSession(), locale);
			final String subject = identification.link(identification.request(this.id), choices, "CONFIRMED",
				note == null ? t(locale, "Confirmé par ", "Confirmed by ") + pEvent.getSession().getUserReference().getUserId() : note);
			this.failed = false;
			this.result = t(locale, "Personne rattachée : ", "Person linked: ") + esc(subject);
		}
		catch (final RuntimeException e)
		{
			this.failed = true;
			this.result = esc(e.getMessage());
		}
		return null;
	}

	private UserServiceEventOutcome none(final UserServiceEventContext pEvent)
	{
		final Locale locale = pEvent.getSession().getLocale();
		try
		{
			final Identification identification = new Identification(Repository.getDefault(), pEvent.getSession(), locale);
			identification.confirmNotFound(identification.request(this.id), note(pEvent));
			this.failed = false;
			this.result = t(locale, "Confirmé : aucune donnée détenue.", "Confirmed: no data held.");
		}
		catch (final RuntimeException e)
		{
			this.failed = true;
			this.result = esc(e.getMessage());
		}
		return null;
	}

	private UserServiceEventOutcome again(final UserServiceEventContext pEvent)
	{
		final Locale locale = pEvent.getSession().getLocale();
		try
		{
			final Identification identification = new Identification(Repository.getDefault(), pEvent.getSession(), locale);
			final Identification.Outcome outcome = identification.run(identification.request(this.id));
			this.failed = false;
			this.result = t(locale, "Recherche relancée : ", "Searched again: ") + esc(outcome.status) + " — " + esc(outcome.note);
		}
		catch (final RuntimeException e)
		{
			this.failed = true;
			this.result = esc(e.getMessage());
		}
		return null;
	}

	private static String note(final UserServiceEventContext pEvent)
	{
		final String note = pEvent.getParameter(NOTE);
		return note == null || note.trim().isEmpty() ? null : note.trim();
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

	private static void put(final java.util.Map<PersonFinder.Role, String> pMap, final PersonFinder.Role pRole, final String pValue)
	{
		if (pValue != null && !pValue.trim().isEmpty())
			pMap.put(pRole, pValue.trim());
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

	/** On the requests of the Privacy dataset; also the workflow's "Identify the person" task. */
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
			return new IdentifyService();
		}

		@Override
		public void defineActivation(final ActivationContextOnRecord pContext)
		{
			pContext.includeAllDatasets();
			pContext.includeSchemaNodesMatching(Path.parse("/root/DataSubjectRequest"));
			pContext.setPermissionRule(pRule -> {
				final Adaptation dataset = pRule.getEntitySelection().getDataset();
				return PrivacyRoles.can(pRule.getSession(), PrivacyRoles.Capability.IDENTIFY)
					&& DomainAnalyzer.PRIVACY_DATASET.equals(dataset.getAdaptationName().getStringName())
					&& DomainAnalyzer.PRIVACY_DATASPACE.equals(dataset.getHome().getKey().getName())
						? UserServicePermission.getEnabled() : UserServicePermission.getDisabled();
			});
		}

		@Override
		public void defineProperties(final UserServicePropertiesDefinitionContext pContext)
		{
			pContext.setGroup(com.on.ebx.privacy.PrivacyModuleRegistration.SERVICE_GROUP);
			pContext.setLabel(text("Identifier la personne", "Identify the person"));
			pContext.setDescription(text("Rattache la demande à la personne trouvée dans les domaines enregistrés, ou confirme qu'aucune donnée n'est détenue.",
				"Links the request to the person found in the registered domains, or confirms that no data is held."));
		}

		@Override
		public void declareWebComponent(final WebComponentDeclarationContext pContext)
		{
			pContext.setAvailableAsWorkflowUserTask(true, true);
		}
	}
}
