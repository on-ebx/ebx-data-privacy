package com.on.ebx.privacy.requests;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.on.ebx.privacy.Localized;
import com.on.ebx.privacy.registration.DomainAnalyzer;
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
import com.orchestranetworks.service.ProcedureResult;
import com.orchestranetworks.service.ProgrammaticService;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.service.ValueContextForUpdate;

/**
 * The answer to a right of access (GDPR art. 15 and its equivalents): for the person of a DataSubjectRequest, the
 * personal data held in the registered domain (every registered table, every classified field, read live), the
 * purposes with their legal basis and retention, the recipients and transfers, the consents, the systems holding the
 * person, and the regulations with the authority to complain to. Built from the register, never from code per domain.
 * {@link #save} writes the text into the request's "Answer to the person".
 */
public final class AccessDossier
{
	/** One part of the dossier: a title, then either lines (label, value) or blocks of lines (one per record). */
	public static final class Section
	{
		public final String title;
		public final String note;
		public final List<Block> blocks = new ArrayList<>();

		Section(final String pTitle, final String pNote)
		{
			this.title = pTitle;
			this.note = pNote;
		}

		Block block(final String pTitle)
		{
			final Block block = new Block(pTitle);
			this.blocks.add(block);
			return block;
		}
	}

	public static final class Block
	{
		public final String title;
		public final List<String[]> lines = new ArrayList<>();

		Block(final String pTitle)
		{
			this.title = pTitle;
		}

		void line(final String pLabel, final String pValue)
		{
			if (pValue != null && !pValue.isEmpty())
				this.lines.add(new String[] { pLabel, pValue });
		}
	}

	private final Repository repository;
	private final Session session;
	private Locale locale;
	/** False when the caller chose the language (REST ?lang=): the person's language is then not followed. */
	private boolean followPerson = true;
	private final Adaptation privacy;

	public AccessDossier(final Repository pRepository, final Session pSession, final Locale pLocale)
	{
		this.repository = pRepository;
		this.session = pSession;
		this.locale = pLocale == null ? Locale.FRENCH : pLocale;
		final AdaptationHome home = pRepository.lookupHome(HomeKey.forBranchName(DomainAnalyzer.PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(DomainAnalyzer.PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + DomainAnalyzer.PRIVACY_DATASPACE + "/" + DomainAnalyzer.PRIVACY_DATASET + " not found");
	}

	/** The caller chose the language: keep it whatever the person's. */
	public AccessDossier fixedLanguage()
	{
		this.followPerson = false;
		return this;
	}

	/** The person's language: the request's, else the person's, else the one of their country of residence. */
	private void followLanguage(final Adaptation pRequest, final Adaptation pSubject)
	{
		if (!this.followPerson)
			return;
		String language = pRequest.getString(Path.parse("./language"));
		if (language == null && pSubject != null)
			language = pSubject.getString(Path.parse("./language"));
		if (language == null)
			language = Translations.ofCountry(pSubject != null ? pSubject.getString(Path.parse("./residenceCountry")) : pRequest.getString(Path.parse("./requesterCountry")));
		if (language != null)
			this.locale = Locale.forLanguageTag(language);
	}

	/** The request record, or IllegalArgumentException. */
	public Adaptation request(final String pRequestId)
	{
		final Adaptation request = byKey("/root/DataSubjectRequest", pRequestId);
		if (request == null)
			throw new IllegalArgumentException("unknown request " + pRequestId);
		return request;
	}

	/** The dossier of a request; IllegalArgumentException when the request names no known person or domain. */
	public List<Section> build(final Adaptation pRequest)
	{
		final String subjectId = pRequest.getString(Path.parse("./subject"));
		followLanguage(pRequest, subjectId == null ? null : byKey("/root/DataSubject", subjectId));
		if (subjectId == null && "CONFIRMED".equals(pRequest.getString(Path.parse("./identificationStatus"))))
			return nothingHeld(pRequest);
		if (subjectId == null)
			throw new IllegalArgumentException(t("La demande ne désigne aucune personne.", "The request names no person."));
		final Adaptation subject = byKey("/root/DataSubject", subjectId);
		if (subject == null)
			throw new IllegalArgumentException(t("Personne inconnue : ", "Unknown person: ") + subjectId);
		final List<Section> out = new ArrayList<>();

		final Section header = new Section(t("Votre demande", "Your request"), null);
		final Block request = header.block(null);
		request.line(t("Référence", "Reference"), String.valueOf(pRequest.get(Path.parse("./id"))));
		request.line(t("Reçue le", "Received on"), date(pRequest.get(Path.parse("./receivedAt"))));
		request.line(t("Réglementations", "Regulations"), labels("/root/Regulation", pRequest.getList(Path.parse("./regulations")), "./name"));
		request.line(t("Personne", "Person"), subjectId);
		request.line(t("Pays de résidence", "Country of residence"), label("/root/Country", subject.getString(Path.parse("./residenceCountry")), "./name"));
		out.add(header);

		out.add(personalData(subject));
		final Section purposes = new Section(t("Pourquoi nous les traitons", "Why we process them"), null);
		final Section recipients = new Section(t("Qui les reçoit", "Who receives them"), null);
		final List<java.util.Map<String, Object>> transfers = new Transfers(this.repository, this.locale).check(subjectId);
		for (final String domainCode : domains(subject))
		{
			purposes.blocks.addAll(purposes(domainCode).blocks);
			recipients.blocks.addAll(recipients(domainCode, transfers).blocks);
		}
		out.add(purposes);
		out.add(recipients);
		out.add(consents(subjectId));
		out.add(systems(subjectId));
		out.add(rights(pRequest, subject));
		return out;
	}

	/** The personal data held on a DataSubject record, live (the "your data" section of the dossier). */
	public Section personalData(final Adaptation pSubject)
	{
		final List<String[]> presences = presences(pSubject);
		if (presences.size() == 1)
			return data(byKey("/root/RegisteredDomain", presences.get(0)[0]), presences.get(0)[1]);
		// several domains: one card per record and domain, the domain's label in the title
		final Section all = new Section(t("Les données que nous détenons sur vous", "The data we hold about you"),
			t("Valeurs lues au moment de la constitution du dossier.", "Values read when this file was put together."));
		for (final String[] presence : presences)
		{
			final Adaptation domain = byKey("/root/RegisteredDomain", presence[0]);
			final String prefix = domain == null ? presence[0] : Localized.text(domain, "./label", this.locale);
			for (final Block block : data(domain, presence[1]).blocks)
			{
				final Block copy = all.block(prefix + (block.title == null ? "" : " · " + block.title));
				copy.lines.addAll(block.lines);
			}
		}
		return all;
	}

	/** The domains and record keys of a person: SubjectPresence rows, else the person record's own domain and key. */
	private List<String[]> presences(final Adaptation pSubject)
	{
		final List<String[]> out = new ArrayList<>();
		for (final Adaptation presence : select("/root/SubjectPresence", "./subject='" + q(pSubject.getString(Path.parse("./id"))) + "'"))
			out.add(new String[] { presence.getString(Path.parse("./domain")), presence.getString(Path.parse("./recordKey")) });
		if (out.isEmpty())
			out.add(new String[] { pSubject.getString(Path.parse("./domain")), pSubject.getString(Path.parse("./goldenKey")) });
		return out;
	}

	private List<String> domains(final Adaptation pSubject)
	{
		final List<String> out = new ArrayList<>();
		for (final String[] presence : presences(pSubject))
			if (!out.contains(presence[0]))
				out.add(presence[0]);
		return out;
	}

	/** The answer when a person confirmed that nothing is held on the requester. */
	private List<Section> nothingHeld(final Adaptation pRequest)
	{
		final List<Section> out = new ArrayList<>();
		final Section header = new Section(t("Votre demande", "Your request"), null);
		final Block request = header.block(null);
		request.line(t("Référence", "Reference"), String.valueOf(pRequest.get(Path.parse("./id"))));
		request.line(t("Reçue le", "Received on"), date(pRequest.get(Path.parse("./receivedAt"))));
		out.add(header);
		final Section data = new Section(t("Les données que nous détenons sur vous", "The data we hold about you"), null);
		data.block(null).line(t("Résultat", "Result"), t("Après recherche dans nos systèmes, nous ne détenons aucune donnée vous concernant.",
			"Having searched our systems, we hold no data about you."));
		out.add(data);
		out.add(rights(pRequest, null));
		return out;
	}

	/** Section "your data": every registered table of the domain, the records that belong to the person, classified fields only. */
	private Section data(final Adaptation pDomain, final String pGoldenKey)
	{
		if (pDomain == null)
		{
			final Section none = new Section(t("Les données que nous détenons sur vous", "The data we hold about you"), null);
			none.block(null).line(t("Remarque", "Note"), t("Domaine inconnu.", "Unknown domain."));
			return none;
		}
		final Section section = new Section(t("Les données que nous détenons sur vous", "The data we hold about you"),
			t("Valeurs lues au moment de la constitution du dossier.", "Values read when this file was put together."));
		final AdaptationHome home = this.repository.lookupHome(HomeKey.forBranchName(pDomain.getString(Path.parse("./dataspace"))));
		final Adaptation dataset = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(pDomain.getString(Path.parse("./dataset"))));
		if (dataset == null || pGoldenKey == null)
		{
			section.block(null).line(t("Remarque", "Note"), t("Le domaine n'est pas joignable : à compléter à la main.", "The domain cannot be reached: complete by hand."));
			return section;
		}
		final Map<String, String> categories = new HashMap<>();
		for (final Adaptation row : select("/root/PersonalDataCategory", null))
			categories.put(row.getString(Path.parse("./code")), Localized.text(row, "./label", this.locale));
		final String domainCode = pDomain.getString(Path.parse("./code"));
		final List<Adaptation> tables = select("/root/RegisteredTable", "./domain='" + q(domainCode) + "'");
		tables.sort((a, b) -> (a.getString(Path.parse("./pathToSubject")) == null ? 0 : 1) - (b.getString(Path.parse("./pathToSubject")) == null ? 0 : 1));
		for (final Adaptation registered : tables)
		{
			final AdaptationTable table = dataset.getTable(Path.parse(registered.getString(Path.parse("./tablePath"))));
			final List<Adaptation> fields = new ArrayList<>();
			for (final Adaptation field : select("/root/PersonalDataField", "./registeredTable='" + registered.get(Path.parse("./id")) + "'"))
				if (field.getString(Path.parse("./category")) != null && !"UNCLASSIFIED".equals(field.getString(Path.parse("./status"))))
					fields.add(field);
			if (fields.isEmpty())
				continue;
			final String toSubject = registered.getString(Path.parse("./pathToSubject"));
			final List<Adaptation> records = new ArrayList<>();
			if (toSubject == null)
			{
				final Adaptation person = table.lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pGoldenKey));
				if (person != null)
					records.add(person);
			}
			else
				records.addAll(select(table, toSubject + "='" + q(pGoldenKey) + "'"));
			final String tableLabel = table.getTableNode().getLabel(this.locale);
			int n = 0;
			for (final Adaptation record : records)
			{
				final Block block = section.block(records.size() > 1 ? tableLabel + " " + ++n : tableLabel);
				for (final Adaptation field : fields)
				{
					final Path path = Path.parse(field.getString(Path.parse("./fieldPath")));
					final SchemaNode node = table.getTableOccurrenceRootNode().getNode(path);
					if (node == null)
						continue;   // the field left the model: the domain analysis reports it
					final String value = value(node, record.get(path));
					if (value != null)
						block.line(fieldLabel(node, table.getTableOccurrenceRootNode()) + " (" + categories.getOrDefault(field.getString(Path.parse("./category")), field.getString(Path.parse("./category"))) + ")", value);
				}
				if (block.lines.isEmpty())
					section.blocks.remove(block);
			}
		}
		if (section.blocks.isEmpty())
			section.block(null).line(t("Remarque", "Note"), t("Aucune donnée trouvée pour cette personne.", "No data found for this person."));
		return section;
	}

	/** Purposes of the domain's active processing activities, with legal basis and retention. */
	private Section purposes(final String pDomainCode)
	{
		final Section section = new Section(t("Pourquoi nous les traitons", "Why we process them"), null);
		for (final Adaptation activity : activities(pDomainCode))
		{
			final Block block = section.block(Localized.text(activity, "./name", this.locale));
			for (final Adaptation purpose : select("/root/Purpose", "./activity='" + activity.get(Path.parse("./id")) + "'"))
			{
				final String basis = label("/root/LegalBasis", purpose.getString(Path.parse("./legalBasis")), "./label");
				final Object months = purpose.get(Path.parse("./retentionMonths"));
				final String retention = months == null ? null
					: months + t(" mois", " months") + retentionStart(purpose.getString(Path.parse("./retentionStart")));
				block.line(Localized.text(purpose, "./label", this.locale),
					join(" · ", basis == null ? null : t("base légale : ", "legal basis: ") + basis, retention == null ? null : t("conservation : ", "kept: ") + retention));
			}
			block.line(t("Catégories de données", "Data categories"), labels("/root/PersonalDataCategory", activity.getList(Path.parse("./dataCategories")), "./label"));
		}
		return section;
	}

	/** Why a transfer is lawful under one regulation, in the person's language (the safeguard's own label is register data). */
	private String basis(final java.util.Map<String, Object> pLine)
	{
		switch (String.valueOf(pLine.get("kind")))
		{
		case "TERRITORY":
			return t("dans le même espace juridique", "within the same legal area");
		case "ADEQUACY":
			return join(" — ", t("décision d'adéquation", "adequacy decision"), (String) pLine.get("detail"));
		case "GAP":
			return t("aucune garantie enregistrée : ce transfert est en cours d'examen", "no safeguard registered: this transfer is being reviewed");
		default:
			return String.valueOf(pLine.get("why"));
		}
	}

	/** Recipients and transfers of the same activities. */
	private Section recipients(final String pDomainCode, final List<java.util.Map<String, Object>> pTransfers)
	{
		final Section section = new Section(t("Qui les reçoit", "Who receives them"), null);
		final Block block = section.block(null);
		for (final Adaptation activity : activities(pDomainCode))
			for (final Adaptation transfer : select("/root/Transfer", "./activity='" + activity.get(Path.parse("./id")) + "'"))
			{
				final String id = String.valueOf(transfer.get(Path.parse("./id")));
				// the safeguard under each regulation that applies to this person (lot 5 ter); the GDPR one alone otherwise
				final List<String> bases = new ArrayList<>();
				for (final java.util.Map<String, Object> line : pTransfers)
					if (id.equals(line.get("transfer")))
						bases.add(line.get("regulation") + " : " + basis(line));
				block.line(Localized.text(transfer, "./recipient", this.locale), join(" · ",
					label("/root/Country", transfer.getString(Path.parse("./country")), "./name"),
					bases.isEmpty() ? note(label("/root/TransferSafeguard", transfer.getString(Path.parse("./safeguard")), "./label"), Localized.text(transfer, "./note", this.locale)) : null));
				if (!bases.isEmpty())
					block.line(t("Garanties du transfert", "Transfer safeguards"), String.join(" ; ", bases));
			}
		if (block.lines.isEmpty())
			block.line(t("Destinataires", "Recipients"), t("aucun destinataire extérieur enregistré", "no external recipient registered"));
		return section;
	}

	private Section consents(final String pSubjectId)
	{
		final Section section = new Section(t("Vos consentements", "Your consents"), null);
		final Block block = section.block(null);
		for (final Adaptation consent : select("/root/Consent", "./subject='" + q(pSubjectId) + "'"))
			block.line(label("/root/Purpose", consent.getString(Path.parse("./purpose")), "./label"), join(" · ",
				consentStatus(consent.getString(Path.parse("./status"))),
				consent.get(Path.parse("./givenAt")) == null ? null : t("donné le ", "given on ") + date(consent.get(Path.parse("./givenAt"))),
				consent.get(Path.parse("./withdrawnAt")) == null ? null : t("retiré le ", "withdrawn on ") + date(consent.get(Path.parse("./withdrawnAt"))),
				consent.getString(Path.parse("./channel"))));
		if (block.lines.isEmpty())
			block.line(t("Consentements", "Consents"), t("aucun consentement enregistré", "no consent recorded"));
		return section;
	}

	private Section systems(final String pSubjectId)
	{
		final Section section = new Section(t("Les systèmes qui vous connaissent", "The systems that know you"), null);
		final Block block = section.block(null);
		for (final Adaptation reference : select("/root/SystemReference", "./subject='" + q(pSubjectId) + "'"))
			block.line(join(" · ", reference.getString(Path.parse("./system")), reference.getString(Path.parse("./objectName"))),
				join(" · ", reference.getString(Path.parse("./externalKey")), referenceStatus(reference.getString(Path.parse("./status")))));
		if (block.lines.isEmpty())
			block.line(t("Systèmes", "Systems"), t("aucune référence enregistrée hors de ce référentiel", "no reference registered outside this repository"));
		return section;
	}

	/** The regulations of the request (else the person's) and the authority of each. */
	private Section rights(final Adaptation pRequest, final Adaptation pSubject)
	{
		final Section section = new Section(t("Vos droits et vos recours", "Your rights and remedies"),
			t("Vous pouvez demander la rectification ou l'effacement de vos données, la limitation ou vous opposer à leur traitement, "
				+ "et introduire une réclamation auprès de l'autorité de contrôle.",
				"You may ask for your data to be rectified or erased, restrict or object to its processing, and lodge a complaint "
				+ "with the supervisory authority."));
		final Block block = section.block(null);
		List<?> regulations = pRequest.getList(Path.parse("./regulations"));
		if (regulations == null || regulations.isEmpty())
			regulations = pSubject == null ? null : pSubject.getList(Path.parse("./applicableRegulations"));
		final List<Adaptation> main = new ArrayList<>();
		for (final Object code : regulations == null ? java.util.Collections.emptyList() : regulations)
		{
			final Adaptation regulation = byKey("/root/Regulation", String.valueOf(code));
			if (regulation == null)
				continue;
			block.line(t("Réglementation", "Regulation"), Localized.text(regulation, "./name", this.locale));
			final Adaptation authority = byKey("/root/SupervisoryAuthority", regulation.getString(Path.parse("./authority")));
			if (authority != null)
				main.add(authority);
		}
		// the authority of the country (and parent country) of residence first: a GDPR resident complains to their own
		// national authority; a regulation's main authority only when the country has none registered
		final List<Adaptation> authorities = new ArrayList<>();
		final Adaptation country = byKey("/root/Country", pSubject != null ? pSubject.getString(Path.parse("./residenceCountry"))
			: pRequest.getString(Path.parse("./requesterCountry")));
		if (country != null)
		{
			authorities.addAll(select("/root/SupervisoryAuthority", "./country='" + q(country.getString(Path.parse("./code"))) + "'"));
			if (country.getString(Path.parse("./parent")) != null)
				authorities.addAll(select("/root/SupervisoryAuthority", "./country='" + q(country.getString(Path.parse("./parent"))) + "'"));
		}
		if (authorities.isEmpty())
			authorities.addAll(main);
		final Set<String> seen = new LinkedHashSet<>();
		for (final Adaptation authority : authorities)
			if (seen.add(authority.getString(Path.parse("./code"))))
				block.line(t("Autorité de contrôle", "Supervisory authority"), join(" · ", Localized.text(authority, "./name", this.locale),
					authority.get(Path.parse("./website")) == null ? null : String.valueOf(authority.get(Path.parse("./website")))));
		return section;
	}

	/** Plain text of the dossier, as stored in the request's "Answer to the person". */
	public String text(final List<Section> pSections)
	{
		final StringBuilder out = new StringBuilder();
		for (final Section section : pSections)
		{
			out.append(section.title.toUpperCase(this.locale)).append('\n');
			if (section.note != null)
				out.append(section.note).append('\n');
			for (final Block block : section.blocks)
			{
				if (block.title != null)
					out.append('\n').append(block.title).append('\n');
				for (final String[] line : block.lines)
					out.append("  ").append(line[0]).append(t(" : ", ": ")).append(line[1]).append('\n');
			}
			out.append('\n');
		}
		return out.toString().trim() + "\n";
	}

	/** Writes the text into the request (answer, and decision FULL when none was taken); answers the saved record. */
	public Adaptation save(final Adaptation pRequest, final String pText)
	{
		com.on.ebx.privacy.identity.IdentityChecks.requireVerified(pRequest, this.locale);
		final Adaptation[] saved = new Adaptation[1];
		final ProcedureResult result = ProgrammaticService.createForSession(this.session, this.privacy.getHome()).execute(pContext -> {
			final ValueContextForUpdate values = pContext.getContext(pRequest.getAdaptationName());
			values.setValue(pText, Path.parse("./responseToSubject"));
			if (pRequest.get(Path.parse("./decision")) == null)
				values.setValue("FULL", Path.parse("./decision"));
			saved[0] = pContext.doModifyContent(pRequest, values);
		});
		if (result.hasFailed())
			throw new IllegalStateException(String.valueOf(result.getException()));
		return saved[0];
	}

	private List<Adaptation> activities(final String pDomainCode)
	{
		return select("/root/ProcessingActivity", "./domain='" + q(pDomainCode) + "' and ./status='ACTIVE'");
	}

	/** "Group › Field" label of a node, from the table's record root down. */
	private String fieldLabel(final SchemaNode pNode, final SchemaNode pRecordRoot)
	{
		final List<String> parts = new ArrayList<>();
		for (SchemaNode node = pNode; node != null && !node.equals(pRecordRoot); node = node.getParent())
			parts.add(0, node.getLabel(this.locale));
		return String.join(" › ", parts);
	}

	private String value(final SchemaNode pNode, final Object pValue)
	{
		if (pValue == null)
			return null;
		if (pValue instanceof Collection)
		{
			final Set<String> parts = new LinkedHashSet<>();
			for (final Object item : (Collection<?>) pValue)
			{
				final String part = value(pNode, item);
				if (part != null)
					parts.add(part);
			}
			return parts.isEmpty() ? null : String.join(", ", parts);
		}
		if (pValue instanceof Date)
			return Date.class.equals(pNode.getOccurrencesJavaClass()) && pNode.getXsTypeName() != null
				&& "date".equals(pNode.getXsTypeName().getNameWithoutPrefix()) ? date(pValue) : dateTime(pValue);
		final String text = String.valueOf(pValue).trim();
		return text.isEmpty() ? null : text;
	}

	private String retentionStart(final String pCode)
	{
		if (pCode == null)
			return "";
		switch (pCode)
		{
		case "END_OF_RELATION":
			return t(" après la fin de la relation", " after the end of the relation");
		case "LAST_CONTACT":
			return t(" après le dernier contact", " after the last contact");
		case "COLLECTION":
			return t(" après la collecte", " after collection");
		case "END_OF_CONTRACT":
			return t(" après la fin du contrat", " after the end of the contract");
		default:
			return "";
		}
	}

	/** The safeguard, then the note unless the note already starts with the safeguard's label. */
	private static String note(final String pSafeguard, final String pNote)
	{
		if (pSafeguard != null && pNote != null && pNote.startsWith(pSafeguard))
			return pNote;
		return join(" · ", pSafeguard, pNote);
	}

	private String referenceStatus(final String pCode)
	{
		if (pCode == null)
			return null;
		switch (pCode)
		{
		case "AVAILABLE":
			return t("données présentes", "data present");
		case "RESTRICTED":
			return t("traitement limité", "processing restricted");
		case "ANONYMIZED":
			return t("anonymisées", "anonymized");
		case "DELETED":
			return t("supprimées", "deleted");
		case "UNREACHABLE":
			return t("système injoignable", "system unreachable");
		default:
			return pCode;
		}
	}

	private String consentStatus(final String pCode)
	{
		if (pCode == null)
			return null;
		switch (pCode)
		{
		case "GRANTED":
			return t("donné", "given");
		case "REFUSED":
			return t("refusé", "refused");
		case "WITHDRAWN":
			return t("retiré", "withdrawn");
		case "SUPERSEDED":
			return t("remplacé", "superseded");
		default:
			return pCode;
		}
	}

	private String labels(final String pTable, final List<?> pKeys, final String pLabelPath)
	{
		if (pKeys == null || pKeys.isEmpty())
			return null;
		final List<String> out = new ArrayList<>();
		for (final Object key : pKeys)
			out.add(label(pTable, String.valueOf(key), pLabelPath));
		return String.join(", ", out);
	}

	private String label(final String pTable, final String pKey, final String pLabelPath)
	{
		if (pKey == null)
			return null;
		final Adaptation row = byKey(pTable, pKey);
		final String label = row == null ? null : Localized.text(row, pLabelPath, this.locale);
		return label == null ? pKey : label;
	}

	private Adaptation byKey(final String pTable, final String pKey)
	{
		if (pKey == null)
			return null;
		// a formatted key (escaping included), as a foreign-key field holds it (CLAUDE.md §9)
		return this.privacy.getTable(Path.parse(pTable)).lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pKey));
	}

	private List<Adaptation> select(final String pTable, final String pPredicate)
	{
		return select(this.privacy.getTable(Path.parse(pTable)), pPredicate);
	}

	private static List<Adaptation> select(final AdaptationTable pTable, final String pPredicate)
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

	private String t(final String pFrench, final String pEnglish)
	{
		final String language = this.locale.getLanguage();
		return "fr".equals(language) ? pFrench : "de".equals(language) || "pt".equals(language) ? Translations.of(pEnglish, language) : pEnglish;
	}

	private String date(final Object pValue)
	{
		return pValue instanceof Date ? new SimpleDateFormat("fr".equals(this.locale.getLanguage()) || "pt".equals(this.locale.getLanguage()) ? "dd/MM/yyyy"
			: "de".equals(this.locale.getLanguage()) ? "dd.MM.yyyy" : "yyyy-MM-dd").format((Date) pValue)
			: pValue == null ? null : String.valueOf(pValue);
	}

	private String dateTime(final Object pValue)
	{
		return new SimpleDateFormat("fr".equals(this.locale.getLanguage()) ? "dd/MM/yyyy HH:mm" : "yyyy-MM-dd HH:mm").format((Date) pValue);
	}

	private static String join(final String pSeparator, final String... pParts)
	{
		final List<String> out = new ArrayList<>();
		for (final String part : pParts)
			if (part != null && !part.isEmpty())
				out.add(part);
		return out.isEmpty() ? null : String.join(pSeparator, out);
	}

	private static String q(final String pValue)
	{
		return pValue.replace("'", "''");
	}

	/** The dossier as a JSON-ready map (REST). */
	public static Map<String, Object> toMap(final List<Section> pSections)
	{
		final List<Object> sections = new ArrayList<>();
		for (final Section section : pSections)
		{
			final Map<String, Object> s = new LinkedHashMap<>();
			s.put("title", section.title);
			s.put("note", section.note);
			final List<Object> blocks = new ArrayList<>();
			for (final Block block : section.blocks)
			{
				final Map<String, Object> b = new LinkedHashMap<>();
				b.put("title", block.title);
				final List<Object> lines = new ArrayList<>();
				for (final String[] line : block.lines)
				{
					final Map<String, Object> l = new LinkedHashMap<>();
					l.put("label", line[0]);
					l.put("value", line[1]);
					lines.add(l);
				}
				b.put("lines", lines);
				blocks.add(b);
			}
			s.put("blocks", blocks);
			sections.add(s);
		}
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("sections", sections);
		return out;
	}
}
