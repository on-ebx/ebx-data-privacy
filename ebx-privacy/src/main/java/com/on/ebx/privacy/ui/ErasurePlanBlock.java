package com.on.ebx.privacy.ui;

import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;
import com.on.ebx.layout.runtime.LayoutComponent;
import com.on.ebx.privacy.erasure.ErasureEngine;
import com.onwbp.adaptation.Adaptation;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.ui.form.UIFormContext;
import com.orchestranetworks.ui.form.UIFormPaneWriter;

/**
 * Layout Designer block {@code privacy.erasurePlan}, on a DataSubject record: what an erasure of the person would do
 * today ({@link ErasureEngine#planFor}), before anyone asks: per table, each field with its rule, the fields a legal hold
 * keeps (orange), the systems to notify and the snapshots that would keep old values. Reads only.
 */
public final class ErasurePlanBlock implements LayoutComponent
{
	public static final String NAME = "privacy.erasurePlan";

	@Override
	public String getLabel(final Locale pLocale)
	{
		return Html.t(pLocale, "Protection des données : plan d'effacement", "Data privacy: erasure plan");
	}

	@Override
	public void write(final UIFormPaneWriter pWriter, final UIFormContext pContext, final JsonNode pBlock, final Locale pLocale)
	{
		final Adaptation subject = pContext.isCreatingRecord() ? null : pContext.getCurrentRecord();
		if (subject == null)
		{
			pWriter.add(Html.muted(Html.t(pLocale, "Le plan se calcule une fois la personne enregistrée.", "The plan is computed once the person is saved.")));
			return;
		}
		try
		{
			final ErasureEngine.Plan plan = new ErasureEngine(Repository.getDefault(), pContext.getSession(), pLocale).planFor(subject);
			final StringBuilder html = new StringBuilder(Html.STYLE).append("<div class=\"pvb\"><div class=\"pvb-head\">");
			if (plan.blocked())
				html.append(Html.chip("bad", Html.t(pLocale, "Effacement bloqué : un gel légal conserve tout", "Erasure blocked: a legal hold keeps everything")));
			else if (plan.partial())
				html.append(Html.chip("warn", Html.t(pLocale, "Effacement partiel : un gel légal conserve une partie", "Partial erasure: a legal hold keeps part of it")));
			else
				html.append(Html.chip("ok", Html.t(pLocale, "Effacement complet possible", "Full erasure possible")));
			int history = 0;
			for (final ErasureEngine.TableStep step : plan.tables)
				if (step.historized && !"NONE".equals(step.action))
					history++;
			if (history > 0)
				html.append(Html.chip("accent", Html.t(pLocale, "historique compris (", "history included (") + history + Html.t(pLocale, " table(s))", " table(s))")));
			if (plan.snapshots > 0)
				html.append(Html.chip("muted", plan.snapshots + Html.t(pLocale, " instantané(s) non réécrit(s)", " snapshot(s) not rewritten")));
			html.append("</div>");
			for (final String hold : plan.holds)
				html.append("<div class=\"pvb-hold\">").append(Html.t(pLocale, "Gel légal : ", "Legal hold: ")).append(Html.esc(hold)).append("</div>");
			html.append("<div class=\"pvb-cards\">");
			for (final ErasureEngine.TableStep step : plan.tables)
			{
				html.append("<div class=\"pvb-card\"><div class=\"pvb-title\">").append(Html.esc(step.label))
					.append(" <span class=\"pvb-sub\">").append(step.recordKeys.size()).append(Html.t(pLocale, " enr. · ", " rec. · "))
					.append(action(pLocale, step.action)).append("</span></div>");
				if (step.fields.isEmpty())
					html.append(Html.muted(Html.t(pLocale, "Aucun champ classé : rien à modifier.", "No classified field: nothing to change.")));
				else
				{
					html.append("<table>");
					for (final ErasureEngine.FieldStep field : step.fields)
						html.append("<tr><td class=\"pvb-l\">").append(Html.esc(field.label)).append("</td><td class=\"pvb-c\">")
							.append(field.held ? Html.chip("warn", Html.t(pLocale, "conservé", "kept"))
								: Html.chip("DELETE".equals(step.action) ? "bad" : "info", "DELETE".equals(step.action) ? Html.t(pLocale, "supprimé", "deleted") : rule(pLocale, field.rule)))
							.append("</td></tr>");
					html.append("</table>");
				}
				html.append("</div>");
			}
			html.append("</div>");
			if (!plan.systems.isEmpty())
			{
				html.append("<div class=\"pvb-foot\">").append(Html.t(pLocale, "Systèmes à prévenir : ", "Systems to notify: "));
				html.append(Html.esc(String.join(" ; ", plan.systems))).append("</div>");
			}
			html.append("</div>");
			pWriter.add(html.toString());
		}
		catch (final RuntimeException e)
		{
			pWriter.add(Html.muted(Html.esc(e.getMessage())));
		}
	}

	private static String action(final Locale pLocale, final String pAction)
	{
		switch (pAction)
		{
		case "DELETE":
			return Html.t(pLocale, "suppression", "deletion");
		case "ANONYMIZE":
			return Html.t(pLocale, "anonymisation", "anonymization");
		default:
			return Html.t(pLocale, "aucune modification", "no change");
		}
	}

	private static String rule(final Locale pLocale, final String pRule)
	{
		switch (pRule == null ? "" : pRule)
		{
		case "EMPTY":
			return Html.t(pLocale, "vidé", "emptied");
		case "MASK":
			return Html.t(pLocale, "masqué", "masked");
		case "YEAR_ONLY":
			return Html.t(pLocale, "année seule", "year only");
		case "FIXED":
			return Html.t(pLocale, "valeur fixe", "fixed value");
		case "UNIQUE_TOKEN":
			return Html.t(pLocale, "jeton unique", "unique token");
		default:
			return Html.esc(pRule);
		}
	}
}
