package com.on.ebx.privacy.requests;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.on.ebx.privacy.Localized;
import com.on.ebx.privacy.identification.PersonFinder;
import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationHome;
import com.onwbp.adaptation.AdaptationName;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.PrimaryKey;
import com.orchestranetworks.instance.HomeKey;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;

/**
 * Is every transfer abroad of a person's data covered, under every regulation that applies to that person?
 * <p>
 * For each transfer (Transfer: recipient, country) of the active activities of the domains where the person is present,
 * and each applicable regulation that frames transfers (Regulation.restrictsTransfers), the transfer is covered when:
 * the destination lies in the regulation's own territory (CountryRegulation appliesOnResidence, the parent country
 * included); or the register names a safeguard for that regulation (TransferBasis; for the GDPR also the transfer's own
 * safeguard); or the regulation recognises the destination as adequate (CountryRegulation adequacy). Otherwise it is a
 * gap: the processing has no legal ground to send this person's data there.
 */
public final class Transfers
{
	private final Adaptation privacy;
	private final Map<String, Adaptation> regulations = new HashMap<>();
	private final Locale locale;

	/** Texts in English (the contract's language). */
	public Transfers(final Repository pRepository)
	{
		this(pRepository, Locale.ENGLISH);
	}

	public Transfers(final Repository pRepository, final Locale pLocale)
	{
		this.locale = pLocale == null ? Locale.ENGLISH : pLocale;
		final AdaptationHome home = pRepository.lookupHome(HomeKey.forBranchName(DomainAnalyzer.PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(DomainAnalyzer.PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + DomainAnalyzer.PRIVACY_DATASPACE + "/" + DomainAnalyzer.PRIVACY_DATASET + " not found");
	}

	/** One line per (transfer, applicable regulation that frames transfers): status COVERED or GAP, and why. */
	public List<Map<String, Object>> check(final String pSubjectId)
	{
		final Adaptation subject = table("/root/DataSubject").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pSubjectId));
		if (subject == null)
			throw new IllegalArgumentException("no person " + pSubjectId);
		final Set<String> domains = new LinkedHashSet<>();
		domains.add(subject.getString(Path.parse("./domain")));
		for (final Adaptation presence : select("/root/SubjectPresence", "./subject='" + q(pSubjectId) + "'"))
			domains.add(presence.getString(Path.parse("./domain")));
		final List<Map<String, Object>> out = new ArrayList<>();
		final List<?> applicable = subject.getList(Path.parse("./applicableRegulations"));
		for (final String domain : domains)
			for (final Adaptation activity : select("/root/ProcessingActivity", "./domain='" + q(domain) + "' and ./status='ACTIVE'"))
				for (final Adaptation transfer : select("/root/Transfer", "./activity='" + activity.get(Path.parse("./id")) + "'"))
					for (final Object code : applicable == null ? java.util.Collections.emptyList() : applicable)
					{
						final Adaptation regulation = regulation(String.valueOf(code));
						if (regulation == null || !Boolean.TRUE.equals(regulation.get(Path.parse("./restrictsTransfers"))))
							continue;
						out.add(judge(activity, transfer, regulation));
					}
		return out;
	}

	/** The gaps of a domain: per (transfer, regulation), how many persons present in the domain lack a safeguard. */
	public List<Map<String, Object>> gaps(final String pDomain)
	{
		final Set<String> subjects = new LinkedHashSet<>();
		for (final Adaptation p : select("/root/SubjectPresence", "./domain='" + q(pDomain) + "'"))
			subjects.add(p.getString(Path.parse("./subject")));
		for (final Adaptation s : select("/root/DataSubject", "./domain='" + q(pDomain) + "'"))
			subjects.add(s.getString(Path.parse("./id")));
		final Map<String, Map<String, Object>> byGap = new LinkedHashMap<>();
		for (final String subject : subjects)
			for (final Map<String, Object> line : check(subject))
				if ("GAP".equals(line.get("status")))
				{
					final Map<String, Object> gap = byGap.computeIfAbsent(line.get("transfer") + "|" + line.get("regulation"), k -> {
						final Map<String, Object> g = new LinkedHashMap<>(line);
						g.remove("status");
						g.remove("why");
						g.put("persons", new ArrayList<String>());
						return g;
					});
					@SuppressWarnings("unchecked")
					final List<String> persons = (List<String>) gap.get("persons");
					persons.add(subject);
				}
		for (final Map<String, Object> gap : byGap.values())
			gap.put("count", ((List<?>) gap.get("persons")).size());
		return new ArrayList<>(byGap.values());
	}

	private Map<String, Object> judge(final Adaptation pActivity, final Adaptation pTransfer, final Adaptation pRegulation)
	{
		final String code = pRegulation.getString(Path.parse("./code"));
		final String country = pTransfer.getString(Path.parse("./country"));
		final String transferId = String.valueOf(pTransfer.get(Path.parse("./id")));
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("activity", Localized.text(pActivity, "./name", this.locale));
		out.put("transfer", transferId);
		out.put("recipient", Localized.text(pTransfer, "./recipient", this.locale));
		out.put("country", country);
		out.put("regulation", code);
		String why = null;
		String kind = null;
		final List<String> territory = new ArrayList<>();
		territory.add(country);
		final Adaptation destination = country == null ? null : table("/root/Country").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(country));
		if (destination != null && destination.getString(Path.parse("./parent")) != null)
			territory.add(destination.getString(Path.parse("./parent")));
		for (final String c : territory)
			if (why == null && !select("/root/CountryRegulation", "./country='" + q(c) + "' and ./regulation='" + q(code) + "' and ./appliesOnResidence='true'").isEmpty())
			{
				why = Localized.t(this.locale, "dans le territoire couvert par ", "within the territory of ") + code;
				kind = "TERRITORY";
			}
		if (why == null)
			for (final Adaptation basis : select("/root/TransferBasis", "./transfer='" + transferId + "' and ./regulation='" + q(code) + "'"))
			{
				why = join(label(basis.getString(Path.parse("./safeguard"))), Localized.text(basis, "./note", this.locale));
				kind = "SAFEGUARD";
			}
		if (why == null && "GDPR".equals(code) && pTransfer.getString(Path.parse("./safeguard")) != null)
		{
			why = join(label(pTransfer.getString(Path.parse("./safeguard"))), Localized.text(pTransfer, "./note", this.locale));
			kind = "SAFEGUARD";
		}
		for (final String c : territory)
			if (why == null)
				for (final Adaptation adequacy : select("/root/CountryRegulation", "./country='" + q(c) + "' and ./regulation='" + q(code) + "' and ./adequacy='true'"))
				{
					why = join(Localized.t(this.locale, "adéquation", "adequacy"), Localized.text(adequacy, "./transferNote", this.locale));
					kind = "ADEQUACY";
					out.put("detail", Localized.text(adequacy, "./transferNote", this.locale));
				}
		out.put("status", why == null ? "GAP" : "COVERED");
		out.put("kind", kind == null ? "GAP" : kind);
		out.put("why", why == null ? Localized.t(this.locale, "aucune garantie au registre pour ", "no safeguard in the register for ") + code
			+ Localized.t(this.locale, " vers ", " towards ") + country : why);
		return out;
	}

	private Adaptation regulation(final String pCode)
	{
		return this.regulations.computeIfAbsent(pCode, k -> table("/root/Regulation").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(k)));
	}

	private String label(final String pSafeguardId)
	{
		if (pSafeguardId == null)
			return null;
		final Adaptation safeguard = table("/root/TransferSafeguard").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pSafeguardId));
		return safeguard == null ? null : Localized.text(safeguard, "./label", this.locale);
	}

	private static String join(final String pA, final String pB)
	{
		return pA == null ? pB : pB == null ? pA : pA + " — " + pB;
	}

	private List<Adaptation> select(final String pTable, final String pPredicate)
	{
		return PersonFinder.select(table(pTable), pPredicate);
	}

	private AdaptationTable table(final String pPath)
	{
		return this.privacy.getTable(Path.parse(pPath));
	}

	private static String q(final String pText)
	{
		return pText == null ? "" : pText.replace("'", "''");
	}
}
