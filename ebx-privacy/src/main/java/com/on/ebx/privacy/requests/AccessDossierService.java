package com.on.ebx.privacy.requests;

import com.on.ebx.privacy.PrivacyRoles;
import java.util.List;
import java.util.Locale;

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
 * "Access dossier", on a DataSubjectRequest record: shows the answer {@link AccessDossier} builds from the register and
 * writes it into "Answer to the person" on "Save". Runs with the user's session: EBX checks the write.
 */
public final class AccessDossierService implements UserService<RecordEntitySelection>
{
	public static final String NAME = "AccessDossier";

	private String result;
	private boolean failed;
	/** The request's id, read at display (an event context carries no entity selection). */
	private String id;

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
		pConfigurator.setTitle(t(locale, "Dossier d'accès — demande ", "Access dossier — request ") + this.id);
		final StringBuilder html = new StringBuilder("<div style=\"font:13px/1.5 inherit;padding:8px 4px;max-width:960px\">");
		boolean canSave = false;
		if (this.result != null)
			html.append("<p style=\"padding:10px 12px;border-radius:6px;background:").append(this.failed ? "#fdecea" : "#e8f5e9")
				.append("\">").append(this.result).append("</p>");
		try
		{
			final AccessDossier dossier = new AccessDossier(Repository.getDefault(), pContext.getSession(), locale);
			final List<AccessDossier.Section> sections = dossier.build(record);
			canSave = !com.on.ebx.privacy.identity.IdentityChecks.needsVerification(record);
			if (!canSave)
				html.append("<p style=\"padding:10px 12px;border-radius:6px;background:#fff4e5\">").append(t(locale,
					"Identité du demandeur non vérifiée : le dossier ne peut pas encore être enregistré dans la réponse. Le canal envoie un code "
					+ "à l'adresse connue (identity.challenge), ou le service confirme une autre preuve (identity.confirm).",
					"The requester's identity is not verified: the dossier cannot be saved into the answer yet. The channel sends a code to the "
					+ "address on file (identity.challenge), or the office confirms another proof (identity.confirm).")).append("</p>");
			html.append(t(locale, "<p style=\"color:#555\">Réponse composée à partir du registre et des données du domaine. Vérifiez-la, "
				+ "puis « Enregistrer dans la réponse » l'écrit dans la demande (champ « Réponse à la personne »).</p>",
				"<p style=\"color:#555\">Answer put together from the register and the domain's data. Check it, then \"Save into the "
				+ "answer\" writes it into the request (field \"Answer to the person\").</p>"));
			for (final AccessDossier.Section section : sections)
			{
				html.append("<h3 style=\"margin:20px 0 4px;color:#3730a3\">").append(esc(section.title)).append("</h3>");
				if (section.note != null)
					html.append("<p style=\"margin:0 0 6px;color:#555\">").append(esc(section.note)).append("</p>");
				for (final AccessDossier.Block block : section.blocks)
				{
					if (block.title != null)
						html.append("<h4 style=\"margin:10px 0 2px\">").append(esc(block.title)).append("</h4>");
					html.append("<table style=\"border-collapse:collapse;width:100%\">");
					for (final String[] line : block.lines)
						html.append("<tr><td style=\"padding:3px 8px;border-bottom:1px solid #eee;width:40%;color:#444\">").append(esc(line[0]))
							.append("</td><td style=\"padding:3px 8px;border-bottom:1px solid #eee\">").append(esc(line[1])).append("</td></tr>");
					html.append("</table>");
				}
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
		if (canSave)
			pConfigurator.setRightButtons(pConfigurator.newCloseButton(),
				pConfigurator.newSubmitButton(t(locale, "Enregistrer dans la réponse", "Save into the answer"), this::save));
		else
			pConfigurator.setRightButtons(pConfigurator.newCloseButton());
	}

	private UserServiceEventOutcome save(final UserServiceEventContext pEvent)
	{
		final Locale locale = pEvent.getSession().getLocale();
		try
		{
			final AccessDossier dossier = new AccessDossier(Repository.getDefault(), pEvent.getSession(), locale);
			final Adaptation request = dossier.request(this.id);
			dossier.save(request, dossier.text(dossier.build(request)));
			this.failed = false;
			this.result = t(locale, "Dossier enregistré dans la réponse à la personne.", "Dossier saved into the answer to the person.");
		}
		catch (final RuntimeException e)
		{
			this.failed = true;
			this.result = esc(e.getMessage());
		}
		return null;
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

	/** Offered on the records of DataSubjectRequest in the Privacy dataset, for an access or portability request. */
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
			return new AccessDossierService();
		}

		@Override
		public void defineActivation(final ActivationContextOnRecord pContext)
		{
			pContext.includeAllDatasets();
			pContext.includeSchemaNodesMatching(Path.parse("/root/DataSubjectRequest"));
			pContext.setPermissionRule(pRule -> {
				final Adaptation dataset = pRule.getEntitySelection().getDataset();
				final Adaptation record = pRule.getEntitySelection().getRecord();
				final String type = record == null ? null : record.getString(Path.parse("./requestType"));
				return PrivacyRoles.can(pRule.getSession(), PrivacyRoles.Capability.ACCESS_DOSSIER)
					&& DomainAnalyzer.PRIVACY_DATASET.equals(dataset.getAdaptationName().getStringName())
					&& DomainAnalyzer.PRIVACY_DATASPACE.equals(dataset.getHome().getKey().getName())
					&& ("ACCESS".equals(type) || "PORTABILITY".equals(type))
						? UserServicePermission.getEnabled() : UserServicePermission.getDisabled();
			});
		}

		@Override
		public void defineProperties(final UserServicePropertiesDefinitionContext pContext)
		{
			pContext.setGroup(com.on.ebx.privacy.PrivacyModuleRegistration.SERVICE_GROUP);
			pContext.setLabel(text("Dossier d'accès", "Access dossier"));
			pContext.setDescription(text("Compose la réponse à une demande d'accès à partir du registre et des données du domaine.",
				"Puts together the answer to an access request from the register and the domain's data."));
		}

		@Override
		public void declareWebComponent(final WebComponentDeclarationContext pContext)
		{
			// a user task of the PrivacyRequest workflow; auto-complete: the task's own buttons send or refuse the answer
			pContext.setAvailableAsWorkflowUserTask(true, true);
		}
	}
}
