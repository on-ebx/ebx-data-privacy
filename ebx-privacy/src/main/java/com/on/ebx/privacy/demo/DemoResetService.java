package com.on.ebx.privacy.demo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.base.text.UserMessage;
import com.onwbp.base.text.UserMessageString;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.service.Profile;
import com.orchestranetworks.service.ServiceKey;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.ui.UIButtonSpecSubmit;
import com.orchestranetworks.ui.selection.TableViewEntitySelection;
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
import com.orchestranetworks.userservice.declaration.ActivationContextOnTableView;
import com.orchestranetworks.userservice.declaration.UserServiceDeclaration;
import com.orchestranetworks.userservice.declaration.UserServicePropertiesDefinitionContext;
import com.orchestranetworks.userservice.declaration.WebComponentDeclarationContext;
import com.orchestranetworks.userservice.permission.UserServicePermission;

/**
 * "Reset the demo" (administrators only), on the requests of the Privacy dataset: lists what the demo left ({@link DemoReset}),
 * the presenter ticks the groups to remove, then shows what was done and how to recreate the data sets.
 */
public final class DemoResetService implements UserService<TableViewEntitySelection>
{
	public static final String NAME = "PrivacyDemoReset";
	private static final String PREPARE = "tools/demo/prepare.sh";

	private List<String> report;

	static boolean isAdmin(final Session pSession)
	{
		return pSession != null && pSession.isUserInRole(Profile.ADMINISTRATOR);
	}

	@Override
	public void setupObjectContext(final UserServiceSetupObjectContext<TableViewEntitySelection> pContext, final UserServiceObjectContextBuilder pBuilder)
	{
	}

	@Override
	public void setupDisplay(final UserServiceSetupDisplayContext<TableViewEntitySelection> pContext, final UserServiceDisplayConfigurator pConfigurator)
	{
		final Locale locale = pContext.getSession().getLocale();
		pConfigurator.setTitle(DemoReset.t(locale, "Réinitialiser la démo", "Reset the demo"));
		pConfigurator.setDetectionOfLostModificationDisabled(true);
		final StringBuilder html = new StringBuilder("<div style=\"font:13px/1.5 inherit;padding:8px 4px;max-width:980px\">");
		boolean anything = false;
		if (this.report != null)
		{
			html.append("<div style=\"padding:10px 12px;border-radius:6px;background:#e8f5e9;margin-bottom:12px\"><b>")
				.append(DemoReset.t(locale, "Fait :", "Done:")).append("</b><ul style=\"margin:4px 0 0\">");
			for (final String line : this.report)
				html.append("<li>").append(esc(line)).append("</li>");
			html.append("</ul></div>");
		}
		try
		{
			final List<DemoReset.Group> groups = new DemoReset(Repository.getDefault(), pContext.getSession(), locale).plan();
			html.append("<p style=\"color:#555;margin:0 0 10px\">").append(DemoReset.t(locale,
				"Ce que la démo a laissé, groupe par groupe. Cochez ce qu'il faut supprimer : les demandes avec leurs workflows, contrôles d'identité et "
				+ "exécutions, les personnes du registre avec leurs consentements, gels et références, et les fiches des domaines (clients B2C, dossiers KYC).",
				"What the demo left, group by group. Tick what to remove: the requests with their workflows, identity checks and executions, the persons "
				+ "of the register with their consents, holds and references, and the domain records (B2C customers, KYC files).")).append("</p>");
			for (final DemoReset.Group g : groups)
			{
				anything |= !g.isEmpty();
				html.append("<label style=\"display:block;border:1px solid #e2e8f0;border-radius:8px;padding:10px 12px;margin:0 0 8px;")
					.append(g.isEmpty() ? "color:#94a3b8" : "cursor:pointer").append("\"><input type=\"checkbox\" name=\"demo_").append(g.code).append("\"")
					.append(g.isEmpty() ? " disabled" : " checked").append(" style=\"margin-right:8px\"><b>").append(esc(g.label)).append("</b> — ")
					.append(esc(g.counts(locale)));
				if (!g.examples.isEmpty())
					html.append("<div style=\"color:#555;margin:4px 0 0 24px\">").append(esc(String.join(" · ", g.examples))).append("</div>");
				if (g.recreate != null)
					html.append("<div style=\"color:#64748b;margin:2px 0 0 24px;font-size:12px\">").append(DemoReset.t(locale, "Recréé par ", "Recreated by "))
						.append("<code>").append(esc(g.recreate)).append("</code></div>");
				html.append("</label>");
			}
			if (!anything)
				html.append("<p style=\"padding:10px 12px;border-radius:6px;background:#f1f5f9\">").append(DemoReset.t(locale, "Rien à réinitialiser.",
					"Nothing to reset.")).append("</p>");
			html.append("<p style=\"color:#555;margin-top:12px\">").append(DemoReset.t(locale,
				"Pour recréer tous les jeux de démo (chaque script commence par retirer le sien) : ", "To recreate every demo data set (each script first removes its own): "))
				.append("<code>").append(PREPARE).append("</code>").append(DemoReset.t(locale,
					". Les messages déjà publiés sur Kafka restent sur leurs topics.", ". Messages already published on Kafka stay on their topics.")).append("</p>");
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
		if (anything && isAdmin(pContext.getSession()))
		{
			final UIButtonSpecSubmit reset = pConfigurator.newSubmitButton(DemoReset.t(locale, "Supprimer la sélection", "Delete the selection"), this::reset);
			reset.setConfirmationMessage(text("Supprimer les données de démo cochées ? Cette opération est irréversible.",
				"Delete the ticked demo data? This cannot be undone."));
			pConfigurator.setRightButtons(pConfigurator.newCloseButton(), reset);
		}
		else
			pConfigurator.setRightButtons(pConfigurator.newCloseButton());
	}

	private UserServiceEventOutcome reset(final UserServiceEventContext pEvent)
	{
		final Locale locale = pEvent.getSession().getLocale();
		if (!isAdmin(pEvent.getSession()))
		{
			this.report = java.util.Collections.singletonList(DemoReset.t(locale, "Réservé aux administrateurs.", "Administrators only."));
			return null;
		}
		try
		{
			final DemoReset reset = new DemoReset(Repository.getDefault(), pEvent.getSession(), locale);
			final List<DemoReset.Group> chosen = new ArrayList<>();
			for (final DemoReset.Group g : reset.plan())
				if (!g.isEmpty() && pEvent.getParameter("demo_" + g.code) != null)
					chosen.add(g);
			this.report = chosen.isEmpty() ? java.util.Collections.singletonList(DemoReset.t(locale, "Rien de coché.", "Nothing ticked.")) : reset.run(chosen);
		}
		catch (final RuntimeException e)
		{
			this.report = java.util.Collections.singletonList(e.getClass().getSimpleName() + ": " + e.getMessage());
		}
		return null;
	}

	@Override
	public void validate(final UserServiceValidateContext<TableViewEntitySelection> pContext)
	{
	}

	@Override
	public UserServiceEventOutcome processEventOutcome(final UserServiceProcessEventOutcomeContext<TableViewEntitySelection> pContext, final UserServiceEventOutcome pOutcome)
	{
		return pOutcome;
	}

	private static String esc(final Object pText)
	{
		return pText == null ? "" : String.valueOf(pText).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}

	private static UserMessage text(final String pFrench, final String pEnglish)
	{
		final UserMessageString message = new UserMessageString();
		message.setString(Locale.FRENCH, pFrench);
		message.setStringForDefault(pEnglish);
		return message;
	}

	/** Offered to administrators, on the requests of the Privacy dataset. */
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
			return new DemoResetService();
		}

		@Override
		public void defineActivation(final ActivationContextOnTableView pContext)
		{
			pContext.includeAllDatasets();
			pContext.includeSchemaNodesMatching(com.orchestranetworks.schema.Path.parse("/root/DataSubjectRequest"));
			pContext.setPermissionRule(pRule -> {
				final Adaptation dataset = pRule.getEntitySelection().getDataset();
				return isAdmin(pRule.getSession()) && DomainAnalyzer.PRIVACY_DATASET.equals(dataset.getAdaptationName().getStringName())
					&& DomainAnalyzer.PRIVACY_DATASPACE.equals(dataset.getHome().getKey().getName())
						? UserServicePermission.getEnabled() : UserServicePermission.getDisabled();
			});
		}

		@Override
		public void defineProperties(final UserServicePropertiesDefinitionContext pContext)
		{
			pContext.setGroup(com.on.ebx.privacy.PrivacyModuleRegistration.SERVICE_GROUP);
			pContext.setLabel(text("Réinitialiser la démo", "Reset the demo"));
			pContext.setDescription(text("Retire ce que la démo a laissé : demandes de la présentation et jeux de démo, avec leurs workflows.",
				"Removes what the demo left: the presentation's requests and the demo data sets, with their workflows."));
		}

		@Override
		public void declareWebComponent(final WebComponentDeclarationContext pContext)
		{
		}
	}
}
