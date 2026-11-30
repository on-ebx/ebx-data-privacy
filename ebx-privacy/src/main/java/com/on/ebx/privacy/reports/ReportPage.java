package com.on.ebx.privacy.reports;

import java.util.Locale;

import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.base.text.UserMessage;
import com.onwbp.base.text.UserMessageString;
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
import com.orchestranetworks.userservice.permission.UserServicePermission;

/** A read-only report page on a table view of the Privacy dataset: the subclass writes its HTML, the page shows it. */
abstract class ReportPage implements UserService<TableViewEntitySelection>
{
	/** The page's HTML, in the user's language. */
	abstract String html(Locale pLocale);

	abstract String title(Locale pLocale);

	@Override
	public final void setupObjectContext(final UserServiceSetupObjectContext<TableViewEntitySelection> pContext, final UserServiceObjectContextBuilder pBuilder)
	{
	}

	@Override
	public final void setupDisplay(final UserServiceSetupDisplayContext<TableViewEntitySelection> pContext, final UserServiceDisplayConfigurator pConfigurator)
	{
		final Locale locale = pContext.getSession().getLocale();
		pConfigurator.setTitle(title(locale));
		String body;
		try
		{
			body = html(locale);
		}
		catch (final RuntimeException e)
		{
			body = "<p style=\"padding:10px 12px;border-radius:6px;background:#fdecea\">" + esc(String.valueOf(e.getMessage())) + "</p>";
		}
		final String page = "<div style=\"font:13px/1.5 inherit;padding:8px 4px;max-width:1200px\">" + body + "</div>";
		pConfigurator.setContent(new UserServicePane()
		{
			@Override
			public void writePane(final UserServicePaneContext pPane, final UserServicePaneWriter pWriter)
			{
				pWriter.add(page);
			}
		});
		pConfigurator.setRightButtons(pConfigurator.newCloseButton(),
			new com.orchestranetworks.ui.UIButtonSpecJSAction(text("Imprimer", "Print"), "window.print()"));
	}

	@Override
	public final void validate(final UserServiceValidateContext<TableViewEntitySelection> pContext)
	{
	}

	@Override
	public final UserServiceEventOutcome processEventOutcome(final UserServiceProcessEventOutcomeContext<TableViewEntitySelection> pContext, final UserServiceEventOutcome pOutcome)
	{
		return pOutcome;
	}

	/** Offered on one table of the Privacy dataset only. */
	static void activate(final ActivationContextOnTableView pContext, final String pTablePath)
	{
		pContext.includeAllDatasets();
		pContext.includeSchemaNodesMatching(com.orchestranetworks.schema.Path.parse(pTablePath));
		pContext.setPermissionRule(pRule -> {
			final Adaptation dataset = pRule.getEntitySelection().getDataset();
			return com.on.ebx.privacy.PrivacyRoles.can(pRule.getSession(), com.on.ebx.privacy.PrivacyRoles.Capability.REPORTS)
				&& DomainAnalyzer.PRIVACY_DATASET.equals(dataset.getAdaptationName().getStringName())
				&& DomainAnalyzer.PRIVACY_DATASPACE.equals(dataset.getHome().getKey().getName())
					? UserServicePermission.getEnabled() : UserServicePermission.getDisabled();
		});
	}

	static String t(final Locale pLocale, final String pFrench, final String pEnglish)
	{
		return pLocale != null && "fr".equals(pLocale.getLanguage()) ? pFrench : pEnglish;
	}

	static String esc(final Object pText)
	{
		return pText == null ? "" : String.valueOf(pText).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}

	static String chip(final String pTone, final String pLabel)
	{
		final String colors = "ok".equals(pTone) ? "#e8f5e9;color:#1b5e20" : "bad".equals(pTone) ? "#fdecea;color:#b71c1c"
			: "warn".equals(pTone) ? "#fff7ed;color:#9a3412" : "#f1f5f9;color:#334155";
		return "<span style=\"display:inline-block;padding:1px 8px;border-radius:10px;font-size:12px;white-space:nowrap;background:" + colors + "\">" + pLabel + "</span>";
	}

	static String h2(final String pText)
	{
		return "<h2 style=\"margin:18px 0 6px;font-size:16px;color:#3730a3\">" + pText + "</h2>";
	}

	static UserMessage text(final String pFrench, final String pEnglish)
	{
		final UserMessageString message = new UserMessageString();
		message.setString(Locale.FRENCH, pFrench);
		message.setStringForDefault(pEnglish);
		return message;
	}
}
