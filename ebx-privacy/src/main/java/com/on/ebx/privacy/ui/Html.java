package com.on.ebx.privacy.ui;

import java.util.Locale;

/** Small HTML helpers and the shared style of the module's Layout Designer blocks. */
final class Html
{
	/** Scoped to .pvb; colours follow the Layout Designer's tones (ok, warn, bad, info, accent, muted). */
	static final String STYLE = "<style>"
		+ ".pvb{font:13px/1.45 inherit}.pvb-head{display:flex;flex-wrap:wrap;gap:6px;margin:0 0 10px}"
		+ ".pvb-cards{display:grid;grid-template-columns:repeat(auto-fill,minmax(320px,1fr));gap:10px}"
		+ ".pvb-card{border:1px solid #e5e7eb;border-radius:8px;padding:10px 12px;background:#fff}"
		+ ".pvb-title{font-weight:600;margin:0 0 6px}.pvb-sub{font-weight:400;color:#6b7280;font-size:12px}"
		+ ".pvb table{border-collapse:collapse;width:100%;table-layout:fixed}.pvb td{padding:3px 4px;border-top:1px solid #f1f5f9;vertical-align:top}"
		+ ".pvb-l{color:#4b5563;width:38%}.pvb-v{overflow-wrap:anywhere;width:38%}.pvb-c{text-align:right;width:24%}"
		+ ".pvb-chip{display:inline-block;padding:1px 8px;border-radius:10px;font-size:11px;font-weight:600}"
		+ ".pvb-ok{background:#dcfce7;color:#166534}.pvb-warn{background:#ffedd5;color:#9a3412}.pvb-bad{background:#fee2e2;color:#991b1b}"
		+ ".pvb-info{background:#dbeafe;color:#1e40af}.pvb-accent{background:#ede9fe;color:#5b21b6}.pvb-muted{background:#f1f5f9;color:#475569}"
		+ ".pvb-hold{background:#fff7ed;border:1px solid #fed7aa;border-radius:6px;padding:6px 10px;margin:0 0 8px;color:#9a3412}"
		+ ".pvb-foot{margin:10px 0 0;color:#4b5563}.pvb-muted-p{color:#6b7280;margin:4px 0}"
		+ "</style>";

	private Html()
	{
	}

	static String chip(final String pTone, final String pHtml)
	{
		return "<span class=\"pvb-chip pvb-" + pTone + "\">" + pHtml + "</span>";
	}

	/** A chip showing a short text, the full text on hover. */
	static String chipTitled(final String pTone, final String pHtml, final String pTitle)
	{
		return "<span class=\"pvb-chip pvb-" + pTone + "\" title=\"" + pTitle + "\">" + pHtml + "</span>";
	}

	/** "Identité (nom, prénom, date de naissance)" becomes "Identité": the detail goes to the chip's tooltip. */
	static String shortCategory(final String pCategory)
	{
		final int open = pCategory.indexOf(" (");
		return open > 0 ? pCategory.substring(0, open) : pCategory;
	}

	static String muted(final String pHtml)
	{
		return "<p class=\"pvb-muted-p\">" + pHtml + "</p>";
	}

	/** A stable tone per data category, so the same category always has the same colour. */
	static String toneOf(final String pCategory)
	{
		final String[] tones = { "info", "accent", "ok", "warn", "muted" };
		final String c = pCategory.toLowerCase(Locale.ROOT);
		if (c.contains("bancaire") || c.contains("financ") || c.contains("bank"))
			return "warn";
		if (c.contains("identit"))
			return "info";
		if (c.contains("coordonn") || c.contains("contact"))
			return "accent";
		return tones[Math.floorMod(pCategory.hashCode(), tones.length)];
	}

	static String t(final Locale pLocale, final String pFrench, final String pEnglish)
	{
		return pLocale != null && "fr".equals(pLocale.getLanguage()) ? pFrench : pEnglish;
	}

	static String esc(final String pText)
	{
		return pText == null ? "" : pText.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}
}
