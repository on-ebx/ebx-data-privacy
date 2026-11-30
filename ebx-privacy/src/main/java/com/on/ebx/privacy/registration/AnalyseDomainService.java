package com.on.ebx.privacy.registration;

import com.on.ebx.privacy.PrivacyRoles;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.onwbp.adaptation.Adaptation;
import com.onwbp.base.text.UserMessage;
import com.onwbp.base.text.UserMessageString;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.service.ServiceKey;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.instance.Repository;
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
 * "Analyse the domain", on a RegisteredDomain record: shows what {@link DomainAnalyzer} proposes (tables linked to the
 * person, personal fields with category and anonymization rule, unclassified fields highlighted), and writes it on
 * "Apply". Runs with the user's session: EBX checks every write.
 */
public final class AnalyseDomainService implements UserService<RecordEntitySelection>
{
	public static final String NAME = "AnalyseDomain";

	private String result;
	private boolean failed;
	/** The domain's code, read at display (an event context carries no entity selection). */
	private String code;

	@Override
	public void setupObjectContext(final UserServiceSetupObjectContext<RecordEntitySelection> pContext, final UserServiceObjectContextBuilder pBuilder)
	{
	}

	@Override
	public void setupDisplay(final UserServiceSetupDisplayContext<RecordEntitySelection> pContext, final UserServiceDisplayConfigurator pConfigurator)
	{
		final Locale locale = pContext.getSession().getLocale();
		final Adaptation record = pContext.getEntitySelection().getRecord();
		final String code = record.getString(Path.parse("./code"));
		this.code = code;
		pConfigurator.setTitle(t(locale, "Analyser le domaine ", "Analyse the domain ") + code);
		final StringBuilder html = new StringBuilder("<div style=\"font:13px/1.5 inherit;padding:8px 4px;max-width:1100px\">");
		boolean canApply = false;
		if (this.result != null)
			html.append("<p style=\"padding:10px 12px;border-radius:6px;background:").append(this.failed ? "#fdecea" : "#e8f5e9")
				.append("\">").append(this.result).append("</p>");
		try
		{
			final List<DomainAnalyzer.TableProposal> proposals = new DomainAnalyzer(Repository.getDefault(), pContext.getSession()).analyse(code);
			canApply = !proposals.isEmpty();
			html.append(t(locale, "<p>Tables liées à la personne et champs proposés. Les champs <b>non classés</b> ne portent aucune "
				+ "étiquette personnelle dans le catalogue : ils sont gardés tels quels tant que vous ne les avez pas classés. "
				+ "« Appliquer » écrit les propositions ; un champ déjà <b>validé</b> n'est jamais modifié.</p>",
				"<p>Tables linked to the person and proposed fields. <b>Unclassified</b> fields carry no personal tag in the catalog: "
				+ "they are kept as they are until you classify them. \"Apply\" writes the proposals; a field already <b>validated</b> "
				+ "is never changed.</p>"));
			for (final DomainAnalyzer.TableProposal table : proposals)
			{
				html.append("<h3 style=\"margin:18px 0 6px\">").append(esc(table.tablePath)).append("</h3><p style=\"margin:0 0 6px;color:#555\">")
					.append(table.pathToSubject == null ? t(locale, "Table de la personne", "Table of the person")
						: t(locale, "Liée par ", "Linked through ") + "<code>" + esc(table.pathToSubject) + "</code>")
					.append(" · ").append(table.historized ? t(locale, "historisée", "historized") : t(locale, "non historisée", "not historized"))
					.append("</p><table style=\"border-collapse:collapse;width:100%\"><tr style=\"background:#eef2ff;text-align:left\">")
					.append(th(t(locale, "Champ", "Field"))).append(th(t(locale, "Catégorie", "Category")))
					.append(th(t(locale, "Règle", "Rule"))).append(th(t(locale, "Statut", "Status")))
					.append(th(t(locale, "Étiquettes du catalogue", "Catalog tags"))).append("</tr>");
				for (final DomainAnalyzer.FieldProposal field : table.fields)
				{
					final boolean unclassified = "UNCLASSIFIED".equals(field.status);
					html.append("<tr style=\"").append(unclassified ? "background:#fff7ed" : "").append("\">")
						.append(td("<code>" + esc(field.fieldPath) + "</code>")).append(td(field.category == null ? "—" : esc(field.category)))
						.append(td(esc(field.rule))).append(td(unclassified ? "<b style=\"color:#c2410c\">" + t(locale, "non classé", "unclassified") + "</b>"
							: "VALIDATED".equals(field.status) ? "<b style=\"color:#15803d\">" + t(locale, "validé", "validated") + "</b>"
							: t(locale, "proposé", "proposed")))
						.append(td(esc(String.join(", ", field.tags)))).append("</tr>");
				}
				html.append("</table>");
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
		if (canApply)
			pConfigurator.setRightButtons(pConfigurator.newCloseButton(),
				pConfigurator.newSubmitButton(t(locale, "Appliquer les propositions", "Apply the proposals"), this::apply));
		else
			pConfigurator.setRightButtons(pConfigurator.newCloseButton());
	}

	private UserServiceEventOutcome apply(final UserServiceEventContext pEvent)
	{
		final Session session = pEvent.getSession();
		final Locale locale = session.getLocale();
		final String code = this.code;
		try
		{
			final DomainAnalyzer analyzer = new DomainAnalyzer(Repository.getDefault(), session);
			final Map<String, Object> counts = analyzer.apply(code, analyzer.analyse(code));
			this.failed = false;
			this.result = t(locale, "Propositions appliquées : ", "Proposals applied: ") + counts.get("tablesCreated") + t(locale, " tables créées, ", " tables created, ")
				+ counts.get("fieldsCreated") + t(locale, " champs créés, ", " fields created, ") + counts.get("fieldsUpdated")
				+ t(locale, " mis à jour, ", " updated, ") + counts.get("validatedKept") + t(locale, " validés laissés tels quels.", " validated left as they were.")
				+ (((List<?>) counts.get("fieldsNoLongerInModel")).isEmpty() ? ""
					: t(locale, " Champs qui ne sont plus dans le modèle : ", " Fields no longer in the model: ") + esc(String.valueOf(counts.get("fieldsNoLongerInModel"))));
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

	private static String th(final String pText)
	{
		return "<th style=\"padding:4px 8px;border-bottom:1px solid #c7d2fe\">" + pText + "</th>";
	}

	private static String td(final String pHtml)
	{
		return "<td style=\"padding:4px 8px;border-bottom:1px solid #eee\">" + pHtml + "</td>";
	}

	static String t(final Locale pLocale, final String pFrench, final String pEnglish)
	{
		return pLocale != null && "fr".equals(pLocale.getLanguage()) ? pFrench : pEnglish;
	}

	static String esc(final String pText)
	{
		return pText == null ? "" : pText.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}

	static UserMessage text(final String pFrench, final String pEnglish)
	{
		final UserMessageString message = new UserMessageString();
		message.setString(Locale.FRENCH, pFrench);
		message.setStringForDefault(pEnglish);
		return message;
	}

	/** Offered on the records of RegisteredDomain in the Privacy dataset only. */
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
			return new AnalyseDomainService();
		}

		@Override
		public void defineActivation(final ActivationContextOnRecord pContext)
		{
			pContext.includeAllDatasets();
			pContext.includeSchemaNodesMatching(Path.parse("/root/RegisteredDomain"));
			pContext.setPermissionRule(pRule -> {
				final Adaptation dataset = pRule.getEntitySelection().getDataset();
				// getStringName, never toString (CLAUDE.md §9): the rule would never match
				return PrivacyRoles.can(pRule.getSession(), PrivacyRoles.Capability.ANALYSE_DOMAIN)
					&& DomainAnalyzer.PRIVACY_DATASET.equals(dataset.getAdaptationName().getStringName())
					&& DomainAnalyzer.PRIVACY_DATASPACE.equals(dataset.getHome().getKey().getName())
						? UserServicePermission.getEnabled() : UserServicePermission.getDisabled();
			});
		}

		@Override
		public void defineProperties(final UserServicePropertiesDefinitionContext pContext)
		{
			pContext.setGroup(com.on.ebx.privacy.PrivacyModuleRegistration.SERVICE_GROUP);
			pContext.setLabel(text("Analyser le domaine", "Analyse the domain"));
			pContext.setDescription(text("Propose les tables liées à la personne et ses champs personnels, à partir du modèle et du catalogue.",
				"Proposes the tables linked to the person and its personal fields, from the model and the data catalog."));
		}

		@Override
		public void declareWebComponent(final WebComponentDeclarationContext pContext)
		{
		}
	}
}
