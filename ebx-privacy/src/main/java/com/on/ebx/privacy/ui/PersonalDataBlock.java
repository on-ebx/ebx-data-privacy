package com.on.ebx.privacy.ui;

import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;
import com.on.ebx.layout.runtime.LayoutComponent;
import com.on.ebx.privacy.requests.AccessDossier;
import com.onwbp.adaptation.Adaptation;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.ui.form.UIFormContext;
import com.orchestranetworks.ui.form.UIFormPaneWriter;

/**
 * Layout Designer block {@code privacy.personalData}, on a DataSubject record: the personal data held on the person in
 * their domain, read live, one card per record of each registered table, each value with its category. The same reading
 * as the access dossier ({@link AccessDossier#personalData}): classified fields only.
 */
public final class PersonalDataBlock implements LayoutComponent
{
	public static final String NAME = "privacy.personalData";

	@Override
	public String getLabel(final Locale pLocale)
	{
		return Html.t(pLocale, "Protection des données : où sont ses données", "Data privacy: where their data is");
	}

	@Override
	public void write(final UIFormPaneWriter pWriter, final UIFormContext pContext, final JsonNode pBlock, final Locale pLocale)
	{
		final Adaptation subject = pContext.isCreatingRecord() ? null : pContext.getCurrentRecord();
		if (subject == null)
		{
			pWriter.add(Html.muted(Html.t(pLocale, "Les données se lisent une fois la personne enregistrée.", "The data is read once the person is saved.")));
			return;
		}
		try
		{
			final AccessDossier.Section section = new AccessDossier(Repository.getDefault(), pContext.getSession(), pLocale).personalData(subject);
			final StringBuilder html = new StringBuilder(Html.STYLE).append("<div class=\"pvb\">");
			int values = 0;
			int cards = 0;
			for (final AccessDossier.Block block : section.blocks)
				values += block.lines.size();
			html.append("<div class=\"pvb-head\">").append(Html.chip("info", values + Html.t(pLocale, " valeurs personnelles", " personal values")))
				.append(Html.chip("muted", Html.t(pLocale, "lues en direct dans ", "read live in ") + Html.esc(subject.getString(com.orchestranetworks.schema.Path.parse("./domain")))))
				.append("</div><div class=\"pvb-cards\">");
			for (final AccessDossier.Block block : section.blocks)
			{
				cards++;
				html.append("<div class=\"pvb-card\"><div class=\"pvb-title\">").append(Html.esc(block.title == null ? "" : block.title)).append("</div><table>");
				for (final String[] line : block.lines)
				{
					// the dossier writes "Field (Category)": the category becomes a chip
					String label = line[0];
					String category = null;
					// the field label has no parenthesis, the category may ("Identité (nom, prénom…)"): cut at the first one
					final int open = label.indexOf(" (");
					if (open > 0 && label.endsWith(")"))
					{
						category = label.substring(open + 2, label.length() - 1);
						label = label.substring(0, open);
					}
					html.append("<tr><td class=\"pvb-l\">").append(Html.esc(label)).append("</td><td class=\"pvb-v\">").append(Html.esc(line[1]))
						.append("</td><td class=\"pvb-c\">").append(category == null ? "" : Html.chipTitled(Html.toneOf(category), Html.esc(Html.shortCategory(category)), Html.esc(category))).append("</td></tr>");
				}
				html.append("</table></div>");
			}
			if (cards == 0)
				html.append(Html.muted(Html.t(pLocale, "Aucune donnée trouvée pour cette personne.", "No data found for this person.")));
			html.append("</div></div>");
			pWriter.add(html.toString());
		}
		catch (final RuntimeException e)
		{
			pWriter.add(Html.muted(Html.esc(e.getMessage())));
		}
	}
}
