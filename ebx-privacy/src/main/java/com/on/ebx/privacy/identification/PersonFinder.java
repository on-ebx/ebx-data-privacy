package com.on.ebx.privacy.identification;

import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationHome;
import com.onwbp.adaptation.AdaptationName;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.PrimaryKey;
import com.onwbp.adaptation.Request;
import com.onwbp.adaptation.RequestResult;
import com.orchestranetworks.instance.HomeKey;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.schema.SchemaNode;
import com.orchestranetworks.service.Session;

/**
 * Finds who an incoming request is about, in every ACTIVE registered domain, from what the requester gave (name, first
 * name, e-mail, phone, birth date, customer number). The register says which field of each domain's person table holds
 * what (PersonalDataField.identifierRole); a customer number is compared with the person's primary key.
 *
 * <p>Candidates are pre-selected with EBX's own XPath (one request per criterion, 50 rows at most), then compared on
 * normalised values: names without accents or case, e-mail without case, phone on its last nine digits, the date as a
 * day. A candidate is CERTAIN on a customer number, an e-mail or a phone, or on last name + first name + birth date,
 * with nothing that contradicts it (another birth date, another last name); PROBABLE on last name + first name, or on a
 * strong criterion that is contradicted (except a customer number alone, contradicted: each domain numbers its own
 * records, so the same number elsewhere is a coincidence); WEAK otherwise.</p>
 */
public final class PersonFinder
{
	public enum Role
	{
		LAST_NAME, FIRST_NAME, FULL_NAME, EMAIL, PHONE, BIRTH_DATE, CUSTOMER_ID, COUNTRY
	}

	/** What the requester gave. */
	public static final class Given
	{
		public String lastName;
		public String firstName;
		public String email;
		public String phone;
		public Date birthDate;
		public String customerId;

		public boolean isEmpty()
		{
			return blank(this.lastName) && blank(this.email) && blank(this.phone) && blank(this.customerId);
		}

		public static Given of(final Adaptation pRequest)
		{
			final Given given = new Given();
			given.lastName = pRequest.getString(Path.parse("./requesterLastName"));
			given.firstName = pRequest.getString(Path.parse("./requesterFirstName"));
			given.email = pRequest.getString(Path.parse("./requesterEmail"));
			given.phone = pRequest.getString(Path.parse("./requesterPhone"));
			given.birthDate = pRequest.getDate(Path.parse("./requesterBirthDate"));
			given.customerId = pRequest.getString(Path.parse("./requesterCustomerId"));
			return given;
		}
	}

	/** One record of a domain that may be the person. */
	public static final class Candidate
	{
		public final String domain;
		public final String recordKey;
		public final String label;
		public final List<String> matched = new ArrayList<>();
		public final List<String> conflicts = new ArrayList<>();
		public String confidence;

		Candidate(final String pDomain, final String pRecordKey, final String pLabel)
		{
			this.domain = pDomain;
			this.recordKey = pRecordKey;
			this.label = pLabel;
		}
	}

	private static final int LIMIT = 50;

	private final Repository repository;
	private final Adaptation privacy;
	private final Locale locale;
	private final Session session;

	public PersonFinder(final Repository pRepository, final Adaptation pPrivacy, final Locale pLocale, final Session pSession)
	{
		this.session = pSession;
		this.repository = pRepository;
		this.privacy = pPrivacy;
		this.locale = pLocale;
	}

	/** Candidates of every active domain, strongest first; WEAK ones are kept (at most five per domain) for a person to look at. */
	public List<Candidate> find(final Given pGiven)
	{
		final List<Candidate> out = new ArrayList<>();
		for (final Adaptation domain : select(this.privacy.getTable(Path.parse("/root/RegisteredDomain")), "./active = 'true'"))
			out.addAll(findIn(domain, pGiven));
		out.sort((a, b) -> rank(b.confidence) - rank(a.confidence));
		return out;
	}

	private List<Candidate> findIn(final Adaptation pDomain, final Given pGiven)
	{
		final String code = pDomain.getString(Path.parse("./code"));
		final AdaptationHome home = this.repository.lookupHome(HomeKey.forBranchName(pDomain.getString(Path.parse("./dataspace"))));
		final Adaptation dataset = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(pDomain.getString(Path.parse("./dataset"))));
		if (dataset == null)
			return Collections.emptyList();
		final AdaptationTable people = dataset.getTable(Path.parse(pDomain.getString(Path.parse("./subjectTable"))));
		final Map<Role, List<Path>> roles = roles(code);
		final Map<String, Adaptation> found = new LinkedHashMap<>();
		if (!blank(pGiven.customerId))
		{
			try
			{
				final Adaptation record = people.lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pGiven.customerId.trim()));
				if (record != null)
					found.put(record.getOccurrencePrimaryKey().format(), record);
			}
			catch (final RuntimeException e)
			{
				// a customer number that is not a key of this table: nothing to find by it here
			}
		}
		if (!blank(pGiven.email))
			for (final Path path : roles.getOrDefault(Role.EMAIL, Collections.emptyList()))
				collect(found, people, "osd:contains-case-insensitive(" + rel(path) + ", '" + q(pGiven.email.trim()) + "')");
		final String digits = digits(pGiven.phone);
		if (digits.length() >= 6)
			for (final Path path : roles.getOrDefault(Role.PHONE, Collections.emptyList()))
				collect(found, people, "osd:contains-case-insensitive(" + rel(path) + ", '" + digits.substring(digits.length() - 4) + "')");
		if (!blank(pGiven.lastName))
		{
			for (final Path path : roles.getOrDefault(Role.LAST_NAME, Collections.emptyList()))
				collect(found, people, "osd:contains-case-insensitive(" + rel(path) + ", '" + q(pGiven.lastName.trim()) + "')");
			for (final Path path : roles.getOrDefault(Role.FULL_NAME, Collections.emptyList()))
				collect(found, people, "osd:contains-case-insensitive(" + rel(path) + ", '" + q(pGiven.lastName.trim()) + "')");
		}

		// a merged record stands for its golden record: the person is the golden one
		final Map<String, Adaptation> goldens = new LinkedHashMap<>();
		final Map<String, String> mergedFrom = new LinkedHashMap<>();
		for (final Map.Entry<String, Adaptation> entry : found.entrySet())
		{
			final Adaptation golden = golden(entry.getValue());
			final String key = golden.getOccurrencePrimaryKey().format();
			goldens.putIfAbsent(key, golden);
			if (!key.equals(entry.getKey()))
				mergedFrom.put(key, entry.getKey());
		}
		final Map<String, Candidate> byKey = new LinkedHashMap<>();
		for (final Map.Entry<String, Adaptation> entry : goldens.entrySet())
			byKey.put(entry.getKey(), compare(code, entry.getKey(), entry.getValue(), roles, pGiven));

		// the domain's own Match and Merge policy, when it has one, judges before the rules
		final List<Object[]> verdicts = mame(people, roles, pGiven);
		if (verdicts != null)
		{
			final java.util.Set<String> judged = new java.util.HashSet<>();
			for (final Object[] verdict : verdicts)
			{
				final String key = (String) verdict[0];
				judged.add(key);
				Candidate candidate = byKey.get(key);
				if (candidate == null)
				{
					final Adaptation record = people.lookupAdaptationByPrimaryKey(PrimaryKey.parseString(key));
					if (record == null)
						continue;
					candidate = compare(code, key, record, roles, pGiven);
					byKey.put(key, candidate);
				}
				final boolean matched = "MATCHED".equals(verdict[1]);
				candidate.confidence = matched ? "CERTAIN" : "PROBABLE";
				candidate.matched.add(0, matched ? t("Match and Merge : rapproché", "Match and Merge: matched")
					: t("Match and Merge : suspect", "Match and Merge: suspected"));
				if (verdict[2] != null)
					mergedFrom.put(key, (String) verdict[2]);
			}
			// what the rules found but the policy did not recognise is never certain, except the record's own key
			for (final Candidate candidate : byKey.values())
				if (!judged.contains(candidate.recordKey) && "CERTAIN".equals(candidate.confidence) && !candidate.recordKey.equals(trim(pGiven.customerId)))
				{
					candidate.confidence = "PROBABLE";
					candidate.conflicts.add(t("non reconnu par la politique Match and Merge du domaine", "not recognised by the domain's Match and Merge policy"));
				}
		}
		for (final Map.Entry<String, String> merged : mergedFrom.entrySet())
			if (byKey.containsKey(merged.getKey()))
				byKey.get(merged.getKey()).matched.add(t("golden de l'enregistrement fusionné #", "golden of merged record #") + merged.getValue());

		final List<Candidate> out = new ArrayList<>();
		int weak = 0;
		for (final Candidate candidate : byKey.values())
		{
			if (candidate.matched.isEmpty())
				continue;
			if ("WEAK".equals(candidate.confidence) && ++weak > 5)
				continue;
			out.add(candidate);
		}
		return out;
	}

	/** The verdicts of the table's Match and Merge policy as {key, MATCHED|SUSPECTED, merged key}; null without one. */
	private List<Object[]> mame(final AdaptationTable pTable, final Map<Role, List<Path>> pRoles, final Given pGiven)
	{
		final Map<SchemaNode, Object> values = new LinkedHashMap<>();
		put(values, pTable, pRoles.get(Role.LAST_NAME), pGiven.lastName);
		put(values, pTable, pRoles.get(Role.FIRST_NAME), pGiven.firstName);
		put(values, pTable, pRoles.get(Role.EMAIL), pGiven.email);
		put(values, pTable, pRoles.get(Role.PHONE), pGiven.phone);
		put(values, pTable, pRoles.get(Role.BIRTH_DATE), pGiven.birthDate);
		if (!blank(pGiven.lastName) && !blank(pGiven.firstName))
			put(values, pTable, pRoles.get(Role.FULL_NAME), pGiven.firstName.trim() + " " + pGiven.lastName.trim());
		try
		{
			final List<MameSearch.Hit> hits = MameSearch.search(this.session, pTable, values);
			if (hits == null)
				return null;
			final List<Object[]> out = new ArrayList<>();
			for (final MameSearch.Hit hit : hits)
				out.add(new Object[] { hit.key, hit.result, hit.mergedFrom });
			return out;
		}
		catch (final LinkageError e)
		{
			return null;   // no Match and Merge add-on on this instance
		}
		catch (final Exception e)
		{
			// the policy could not be run (paused, invalid): the rules decide, and nothing is certain without it
			return new ArrayList<>();
		}
	}

	private static void put(final Map<SchemaNode, Object> pValues, final AdaptationTable pTable, final List<Path> pPaths, final Object pValue)
	{
		if (pPaths == null || pValue == null || pValue instanceof String && blank((String) pValue))
			return;
		for (final Path path : pPaths)
		{
			final SchemaNode node = pTable.getTableOccurrenceRootNode().getNode(path);
			if (node == null)
				continue;
			final Object value = pValue instanceof String ? ((String) pValue).trim() : pValue;
			pValues.put(node, node.getMaxOccurs() > 1 ? Collections.singletonList(value) : value);
		}
	}

	private static Adaptation golden(final Adaptation pRecord)
	{
		try
		{
			return MameSearch.golden(pRecord);
		}
		catch (final LinkageError e)
		{
			return pRecord;
		}
	}

	private static String trim(final String pText)
	{
		return pText == null ? null : pText.trim();
	}

	private Candidate compare(final String pDomain, final String pKey, final Adaptation pRecord, final Map<Role, List<Path>> pRoles, final Given pGiven)
	{
		final Candidate c = new Candidate(pDomain, pKey, label(pRecord, pRoles));
		boolean customer = false;
		boolean email = false;
		boolean phone = false;
		boolean last = false;
		boolean first = false;
		boolean birth = false;
		if (!blank(pGiven.customerId) && pKey.equals(pGiven.customerId.trim()))
		{
			customer = true;
			c.matched.add(t("numéro client", "customer number"));
		}
		if (!blank(pGiven.email))
		{
			if (anyValue(pRecord, pRoles.get(Role.EMAIL), v -> v.trim().equalsIgnoreCase(pGiven.email.trim())))
			{
				email = true;
				c.matched.add(t("e-mail", "e-mail"));
			}
		}
		final String given = digits(pGiven.phone);
		if (given.length() >= 6 && anyValue(pRecord, pRoles.get(Role.PHONE), v -> sameNumber(digits(v), given)))
		{
			phone = true;
			c.matched.add(t("téléphone", "phone"));
		}
		if (!blank(pGiven.lastName))
		{
			final List<String> lasts = values(pRecord, pRoles.get(Role.LAST_NAME));
			if (lasts.stream().anyMatch(v -> norm(v).equals(norm(pGiven.lastName))))
			{
				last = true;
				c.matched.add(t("nom", "last name"));
			}
			else if (values(pRecord, pRoles.get(Role.FULL_NAME)).stream().anyMatch(v -> norm(v).contains(norm(pGiven.lastName))))
			{
				last = true;
				c.matched.add(t("nom (dans le nom complet)", "last name (in the full name)"));
			}
			else if (!lasts.isEmpty())
				c.conflicts.add(t("nom", "last name"));
		}
		if (!blank(pGiven.firstName))
		{
			final List<String> firsts = values(pRecord, pRoles.get(Role.FIRST_NAME));
			if (firsts.stream().anyMatch(v -> norm(v).equals(norm(pGiven.firstName)))
				|| values(pRecord, pRoles.get(Role.FULL_NAME)).stream().anyMatch(v -> norm(v).contains(norm(pGiven.firstName))))
			{
				first = true;
				c.matched.add(t("prénom", "first name"));
			}
			else if (!firsts.isEmpty())
				c.conflicts.add(t("prénom", "first name"));
		}
		if (pGiven.birthDate != null)
		{
			final List<String> dates = values(pRecord, pRoles.get(Role.BIRTH_DATE));
			final String expected = day(pGiven.birthDate);
			if (dates.contains(expected))
			{
				birth = true;
				c.matched.add(t("date de naissance", "birth date"));
			}
			else if (!dates.isEmpty())
				c.conflicts.add(t("date de naissance", "birth date"));
		}
		final boolean strong = customer || email || phone || last && first && birth;
		// customer numbers are each domain's own keys (often sequential): one that names someone else is a coincidence
		final boolean keyOnly = customer && !email && !phone && !(last && first && birth);
		c.confidence = strong && c.conflicts.isEmpty() ? "CERTAIN" : keyOnly && !c.conflicts.isEmpty() && !(last && first) ? "WEAK"
			: strong || last && first ? "PROBABLE" : "WEAK";
		return c;
	}

	/** The identifying values of one record of a domain, by role, read live (for a person to compare); null when unreachable. */
	public Map<Role, String> valuesOf(final String pDomain, final String pRecordKey)
	{
		final List<Adaptation> domains = select(this.privacy.getTable(Path.parse("/root/RegisteredDomain")), "./code='" + q(pDomain) + "'");
		if (domains.isEmpty())
			return null;
		final Adaptation domain = domains.get(0);
		final AdaptationHome home = this.repository.lookupHome(HomeKey.forBranchName(domain.getString(Path.parse("./dataspace"))));
		final Adaptation dataset = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(domain.getString(Path.parse("./dataset"))));
		if (dataset == null)
			return null;
		final Adaptation record = dataset.getTable(Path.parse(domain.getString(Path.parse("./subjectTable"))))
			.lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pRecordKey));
		if (record == null)
			return null;
		final Map<Role, String> out = new EnumMap<>(Role.class);
		for (final Map.Entry<Role, List<Path>> entry : roles(pDomain).entrySet())
		{
			final List<String> values = values(record, entry.getValue());
			if (!values.isEmpty())
				out.put(entry.getKey(), String.join(", ", values));
		}
		out.put(Role.CUSTOMER_ID, pRecordKey);
		return out;
	}

	/** Whether a value read in a domain agrees with what was given, compared as the search compares it. */
	public static Boolean agrees(final Role pRole, final String pGiven, final String pRead)
	{
		if (pGiven == null || pGiven.trim().isEmpty() || pRead == null)
			return null;
		for (final String value : pRead.split(", "))
			switch (pRole)
			{
			case EMAIL:
				if (value.trim().equalsIgnoreCase(pGiven.trim()))
					return Boolean.TRUE;
				break;
			case PHONE:
				if (sameNumber(digits(value), digits(pGiven)))
					return Boolean.TRUE;
				break;
			case FULL_NAME:
				if (norm(value).contains(norm(pGiven)))
					return Boolean.TRUE;
				break;
			default:
				if (norm(value).equals(norm(pGiven)))
					return Boolean.TRUE;
			}
		return Boolean.FALSE;
	}

	/** Paths of the person table by identification role, read in the register. */
	private Map<Role, List<Path>> roles(final String pDomain)
	{
		final Map<Role, List<Path>> out = new EnumMap<>(Role.class);
		for (final Adaptation table : select(this.privacy.getTable(Path.parse("/root/RegisteredTable")),
			"./domain='" + q(pDomain) + "' and osd:is-null(./pathToSubject)"))
			for (final Adaptation field : select(this.privacy.getTable(Path.parse("/root/PersonalDataField")),
				"./registeredTable='" + table.get(Path.parse("./id")) + "' and osd:is-not-null(./identifierRole)"))
				out.computeIfAbsent(Role.valueOf(field.getString(Path.parse("./identifierRole"))), k -> new ArrayList<>())
					.add(Path.parse(field.getString(Path.parse("./fieldPath"))));
		return out;
	}

	/** The record's own label, else its first and last names: a person must recognise the candidate at a glance. */
	private String label(final Adaptation pRecord, final Map<Role, List<Path>> pRoles)
	{
		// names first: getLabelOrName answers a technical name ("oBtoCCustomers:2:12:V") when the table has no record label
		final String names = (String.join(" ", values(pRecord, pRoles.get(Role.FIRST_NAME))) + " " + String.join(" ", values(pRecord, pRoles.get(Role.LAST_NAME)))).trim();
		if (!names.isEmpty())
			return names;
		final String full = String.join(" ", values(pRecord, pRoles.get(Role.FULL_NAME))).trim();
		if (!full.isEmpty())
			return full;
		final String label = pRecord.getLabel(this.locale);
		return label == null || label.trim().isEmpty() ? pRecord.getOccurrencePrimaryKey().format() : label;
	}

	private static void collect(final Map<String, Adaptation> pFound, final AdaptationTable pTable, final String pPredicate)
	{
		final Request request = pTable.createRequest();
		request.setXPathFilter(pPredicate);
		final RequestResult result = request.execute();
		try
		{
			int n = 0;
			for (Adaptation row; (row = result.nextAdaptation()) != null && n++ < LIMIT;)
				pFound.putIfAbsent(row.getOccurrencePrimaryKey().format(), row);
		}
		finally
		{
			result.close();
		}
	}

	private static List<String> values(final Adaptation pRecord, final List<Path> pPaths)
	{
		final List<String> out = new ArrayList<>();
		if (pPaths == null)
			return out;
		for (final Path path : pPaths)
		{
			final Object value = pRecord.get(path);
			if (value instanceof Collection)
			{
				for (final Object item : (Collection<?>) value)
					if (item != null)
						out.add(item instanceof Date ? day((Date) item) : String.valueOf(item));
			}
			else if (value != null)
				out.add(value instanceof Date ? day((Date) value) : String.valueOf(value));
		}
		return out;
	}

	private static boolean anyValue(final Adaptation pRecord, final List<Path> pPaths, final java.util.function.Predicate<String> pTest)
	{
		return values(pRecord, pPaths).stream().anyMatch(pTest);
	}

	/** Same number when the last nine digits agree (a national number and its +33 form), or all digits for a short one. */
	static boolean sameNumber(final String pA, final String pB)
	{
		if (pA.isEmpty() || pB.isEmpty())
			return false;
		final int n = Math.min(9, Math.min(pA.length(), pB.length()));
		return n >= 6 && pA.substring(pA.length() - n).equals(pB.substring(pB.length() - n));
	}

	static String digits(final String pText)
	{
		return pText == null ? "" : pText.replaceAll("[^0-9]", "");
	}

	/** Lower case, no accents, letters and digits only: "Lefèvre-Dupont" and "lefevre dupont" agree. */
	static String norm(final String pText)
	{
		return pText == null ? "" : Normalizer.normalize(pText, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
	}

	private static String day(final Date pDate)
	{
		return new SimpleDateFormat("yyyy-MM-dd").format(pDate);
	}

	private static String rel(final Path pPath)
	{
		final String text = pPath.format();
		return text.startsWith("./") ? text : text.startsWith("/") ? "." + text : "./" + text;
	}

	private static int rank(final String pConfidence)
	{
		return "CERTAIN".equals(pConfidence) ? 3 : "PROBABLE".equals(pConfidence) ? 2 : 1;
	}

	private static boolean blank(final String pText)
	{
		return pText == null || pText.trim().isEmpty();
	}

	private static String q(final String pText)
	{
		return pText.replace("'", "''");
	}

	private String t(final String pFrench, final String pEnglish)
	{
		return this.locale != null && "fr".equals(this.locale.getLanguage()) ? pFrench : pEnglish;
	}

	public static List<Adaptation> select(final AdaptationTable pTable, final String pPredicate)
	{
		final Request request = pTable.createRequest();
		if (pPredicate != null)
			request.setXPathFilter(pPredicate);
		final List<Adaptation> out = new ArrayList<>();
		final RequestResult result = request.execute();
		try
		{
			for (Adaptation row; (row = result.nextAdaptation()) != null;)
				out.add(row);
		}
		finally
		{
			result.close();
		}
		return out;
	}
}
