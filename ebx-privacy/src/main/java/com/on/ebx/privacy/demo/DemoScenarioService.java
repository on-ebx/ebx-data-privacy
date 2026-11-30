package com.on.ebx.privacy.demo;

import java.util.List;
import java.util.Locale;

import com.on.ebx.privacy.PrivacyRoles;
import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.base.text.UserMessage;
import com.onwbp.base.text.UserMessageString;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.service.ServiceKey;
import com.orchestranetworks.ui.selection.TableViewEntitySelection;
import com.orchestranetworks.userservice.UserService;
import com.orchestranetworks.userservice.UserServiceDisplayConfigurator;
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
 * "Demo scenarios": the links to the step-by-step pages of the demo (French and English, published as Claude artifacts:
 * a perspective item can only open an EBX service, not a web address), and whether the demo data sets are in place.
 * The addresses can be changed with -Debx.privacy.demo.scenarioFr / -Debx.privacy.demo.scenarioEn.
 */
public final class DemoScenarioService implements UserService<TableViewEntitySelection>
{
	public static final String NAME = "PrivacyDemoScenarios";
	static final String SCENARIO_FR = System.getProperty("ebx.privacy.demo.scenarioFr", "https://claude.ai/artifact/GRGwB14kxvYvBbbzG5iCKs");
	static final String SCENARIO_EN = System.getProperty("ebx.privacy.demo.scenarioEn", "https://claude.ai/artifact/WuwFzGmTK1KcYJaV3LBtKA");

	@Override
	public void setupObjectContext(final UserServiceSetupObjectContext<TableViewEntitySelection> pContext, final UserServiceObjectContextBuilder pBuilder)
	{
	}

	@Override
	public void setupDisplay(final UserServiceSetupDisplayContext<TableViewEntitySelection> pContext, final UserServiceDisplayConfigurator pConfigurator)
	{
		final Locale l = pContext.getSession().getLocale();
		pConfigurator.setTitle(DemoReset.t(l, "Scénarios de démo", "Demo scenarios"));
		final StringBuilder html = new StringBuilder("<div style=\"font:13px/1.5 inherit;padding:8px 4px;max-width:980px\">");
		html.append("<p style=\"color:#555;margin:0 0 12px\">").append(DemoReset.t(l,
			"Le pas à pas de la démo : qui joue chaque étape, quoi faire, quoi saisir, ce qu'on doit voir et ce qu'il faut dire. Pages privées : elles s'ouvrent "
			+ "pour leur propriétaire et les personnes avec qui il les a partagées.",
			"The demo step by step: who plays each step, what to do, what to type, what you should see and what to say. Private pages: they open for their "
			+ "owner and the people it was shared with.")).append("</p><div style=\"display:flex;flex-wrap:wrap;gap:12px;margin-bottom:18px\">");
		link(html, SCENARIO_FR, "Scénario de démo (français)", "Demander, vérifier, répondre · consentements · effacement · violation · pilotage");
		link(html, SCENARIO_EN, "Demo scenario (English)", "Request, verify, answer · consents · erasure · breach · oversight");
		html.append("</div>");

		html.append("<h3 style=\"margin:8px 0 6px;font-size:15px;color:#9d174d\">").append(DemoReset.t(l, "État des données de démo", "State of the demo data"))
			.append("</h3>");
		try
		{
			final List<DemoReset.Group> groups = new DemoReset(Repository.getDefault(), pContext.getSession(), l).plan();
			html.append("<table style=\"border-collapse:collapse;width:100%\">");
			for (final DemoReset.Group g : groups)
			{
				final boolean presentation = "presentation".equals(g.code);
				final boolean ready = presentation ? g.isEmpty() : !g.isEmpty();
				html.append("<tr><td style=\"padding:5px 8px;border-bottom:1px solid #eee;width:22px\">")
					.append(ready ? "<span style=\"color:#1b5e20\">●</span>" : "<span style=\"color:#b45309\">●</span>")
					.append("</td><td style=\"padding:5px 8px;border-bottom:1px solid #eee\">").append(esc(g.label)).append("</td><td style=\"padding:5px 8px;border-bottom:1px solid #eee;color:#555\">")
					.append(presentation ? (g.isEmpty() ? DemoReset.t(l, "aucune : prêt", "none: ready")
						: esc(g.counts(l)) + DemoReset.t(l, " : à retirer avant la démo (Réinitialiser la démo)", ": to remove before the demo (Reset the demo)"))
						: (g.isEmpty() ? DemoReset.t(l, "absent : lancer ", "missing: run ") + "<code>" + esc(g.recreate) + "</code>" : esc(g.counts(l))))
					.append("</td></tr>");
			}
			html.append("</table>");
		}
		catch (final RuntimeException e)
		{
			html.append("<p style=\"padding:10px 12px;border-radius:6px;background:#fdecea\">").append(esc(e.getMessage())).append("</p>");
		}
		html.append("<p style=\"color:#555;margin-top:12px\">").append(DemoReset.t(l, "Préparer toute la démo : ", "Prepare the whole demo: "))
			.append("<code>tools/demo/prepare.sh</code>").append(DemoReset.t(l, " ; les appels du portail : ", "; the portal's calls: "))
			.append("<code>tools/demo/portal.py</code>").append(DemoReset.t(l, " (dépôt ebx-privacy, ", " (ebx-privacy repository, "))
			.append("<code>EBX_AUTHORIZATION</code>").append(DemoReset.t(l, " d'un administrateur).", " of an administrator).")).append("</p></div>");
		final String body = html.toString();
		pConfigurator.setContent(new UserServicePane()
		{
			@Override
			public void writePane(final UserServicePaneContext pPane, final UserServicePaneWriter pWriter)
			{
				pWriter.add(body);
			}
		});
		pConfigurator.setRightButtons(pConfigurator.newCloseButton());
	}

	private static void link(final StringBuilder pOut, final String pUrl, final String pTitle, final String pSub)
	{
		pOut.append("<a href=\"").append(esc(pUrl)).append("\" target=\"_blank\" rel=\"noopener\" style=\"display:block;min-width:260px;flex:1;padding:14px 16px;")
			.append("border:1px solid #f9a8d4;border-radius:10px;text-decoration:none;color:#1e293b;background:#fdf2f8\"><b style=\"font-size:15px;color:#9d174d\">")
			.append(esc(pTitle)).append(" ↗</b><div style=\"color:#555;margin-top:4px\">").append(esc(pSub)).append("</div></a>");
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

	/** Offered to the DPO's office and administrators, on the requests of the Privacy dataset. */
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
			return new DemoScenarioService();
		}

		@Override
		public void defineActivation(final ActivationContextOnTableView pContext)
		{
			pContext.includeAllDatasets();
			pContext.includeSchemaNodesMatching(com.orchestranetworks.schema.Path.parse("/root/DataSubjectRequest"));
			pContext.setPermissionRule(pRule -> {
				final Adaptation dataset = pRule.getEntitySelection().getDataset();
				return PrivacyRoles.can(pRule.getSession(), PrivacyRoles.Capability.MAINTENANCE)
					&& DomainAnalyzer.PRIVACY_DATASET.equals(dataset.getAdaptationName().getStringName())
					&& DomainAnalyzer.PRIVACY_DATASPACE.equals(dataset.getHome().getKey().getName())
						? UserServicePermission.getEnabled() : UserServicePermission.getDisabled();
			});
		}

		@Override
		public void defineProperties(final UserServicePropertiesDefinitionContext pContext)
		{
			pContext.setGroup(com.on.ebx.privacy.PrivacyModuleRegistration.SERVICE_GROUP);
			pContext.setLabel(text("Scénarios de démo", "Demo scenarios"));
			pContext.setDescription(text("Le pas à pas de la démo (français, anglais) et l'état des données de démo.",
				"The demo step by step (French, English) and the state of the demo data."));
		}

		@Override
		public void declareWebComponent(final WebComponentDeclarationContext pContext)
		{
		}
	}
}
