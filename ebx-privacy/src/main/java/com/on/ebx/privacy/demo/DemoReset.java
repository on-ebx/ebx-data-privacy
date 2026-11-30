package com.on.ebx.privacy.demo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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
import com.orchestranetworks.service.ProcedureResult;
import com.orchestranetworks.service.ProgrammaticService;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.workflow.ProcessInstance;
import com.orchestranetworks.workflow.ProcessInstanceKey;
import com.orchestranetworks.workflow.PublishedProcessKey;
import com.orchestranetworks.workflow.WorkflowEngine;

/**
 * What the demo leaves behind, and its removal. Six groups, each found by the marker its script or path uses
 * (tools/test/*_test.py --keep, docs/DEMO.md): the requests sent during the presentation (channel {@value #PRESENTATION_CHANNEL}),
 * the international customers ({@value #INTL_MARK}), the KYC files (the whole Kyc dataset is demo data), the demo breach,
 * the external systems' test requests, the onboarding customers ({@value #ONBOARDING_NAME}). For each: the requests with their
 * identity checks, candidates, executions and running workflows, the persons of the register with their consents, holds,
 * references and presences, and the domain records (B2C customers, KYC files with their documents and alerts).
 * The data sets themselves are recreated by {@code tools/demo/prepare.sh}.
 */
public final class DemoReset
{
	public static final String PRESENTATION_CHANNEL = "portal";
	public static final String INTL_MARK = "intl-demo.example";
	public static final String ONBOARDING_NAME = "Lot5Demo";
	public static final String BREACH_TITLE = "Accès non autorisé à l'outil d'e-mailing";
	private static final String B2C = "BTOC_CUSTOMERS";
	private static final String KYC = "KYC_FILES";

	/** One group of demo data, and what removing it deletes. */
	public static final class Group
	{
		public final String code;
		public final String label;
		public final String recreate;
		public final Set<String> requests = new LinkedHashSet<>();
		public final Set<String> subjects = new LinkedHashSet<>();
		public final Set<String> customers = new LinkedHashSet<>();
		public final Set<String> kycFiles = new LinkedHashSet<>();
		public final Set<String> breaches = new LinkedHashSet<>();
		public final Set<String> systems = new LinkedHashSet<>();
		public final List<String> examples = new ArrayList<>();

		Group(final String pCode, final String pLabel, final String pRecreate)
		{
			this.code = pCode;
			this.label = pLabel;
			this.recreate = pRecreate;
		}

		public boolean isEmpty()
		{
			return this.requests.isEmpty() && this.subjects.isEmpty() && this.customers.isEmpty() && this.kycFiles.isEmpty()
				&& this.breaches.isEmpty() && this.systems.isEmpty();
		}

		public String counts(final Locale pLocale)
		{
			final List<String> parts = new ArrayList<>();
			count(parts, this.requests.size(), t(pLocale, "demande(s)", "request(s)"));
			count(parts, this.subjects.size(), t(pLocale, "personne(s) du registre", "person(s) in the register"));
			count(parts, this.customers.size(), t(pLocale, "client(s) B2C", "B2C customer(s)"));
			count(parts, this.kycFiles.size(), t(pLocale, "dossier(s) KYC", "KYC file(s)"));
			count(parts, this.breaches.size(), t(pLocale, "violation(s)", "breach(es)"));
			count(parts, this.systems.size(), t(pLocale, "système(s) externe(s)", "external system(s)"));
			return parts.isEmpty() ? t(pLocale, "rien", "nothing") : String.join(", ", parts);
		}

		private static void count(final List<String> pParts, final int pCount, final String pWhat)
		{
			if (pCount > 0)
				pParts.add(pCount + " " + pWhat);
		}
	}

	private final Repository repository;
	private final Session session;
	private final Locale locale;
	private final Adaptation privacy;

	public DemoReset(final Repository pRepository, final Session pSession, final Locale pLocale)
	{
		this.repository = pRepository;
		this.session = pSession;
		this.locale = pLocale == null ? Locale.FRENCH : pLocale;
		final AdaptationHome home = pRepository.lookupHome(HomeKey.forBranchName(DomainAnalyzer.PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(DomainAnalyzer.PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + DomainAnalyzer.PRIVACY_DATASPACE + "/" + DomainAnalyzer.PRIVACY_DATASET + " not found");
	}

	// ---------------------------------------------------------------- inventory

	/** The six groups as they stand now (empty ones included, so the screen says "nothing"). */
	public List<Group> plan()
	{
		final List<Group> out = new ArrayList<>();
		final Adaptation b2c = domainDataset(B2C);
		final Adaptation kyc = domainDataset(KYC);

		final Group presentation = new Group("presentation", t("Demandes envoyées pendant la présentation (canal « portal »)",
			"Requests sent during the presentation (channel \"portal\")"), null);
		for (final Adaptation r : select("/root/DataSubjectRequest", "./channel='" + PRESENTATION_CHANNEL + "'"))
			addRequest(presentation, r);
		out.add(presentation);

		final Group intl = new Group("international", t("Clients internationaux (e-mails @" + INTL_MARK + ")", "International customers (e-mails @" + INTL_MARK + ")"),
			"tools/test/international_test.py --keep");
		if (b2c != null)
			for (final Adaptation p : PersonFinder.select(b2c.getTable(Path.parse("/root/Person")),
				"osd:contains-case-insensitive(./identification/email,'" + INTL_MARK + "')"))
				addCustomer(intl, p);
		for (final Adaptation r : select("/root/DataSubjectRequest", "./channel='TEST-INTL'"))
			addRequest(intl, r);
		out.add(intl);

		final Group kycGroup = new Group("kyc", t("Dossiers KYC (Alice Kycdemo et l'homonyme du registre des gels)", "KYC files (Alice Kycdemo and the asset-freeze homonym)"), "tools/test/kyc_test.py --keep");
		if (kyc != null)
			for (final Adaptation f : PersonFinder.select(kyc.getTable(Path.parse("/root/KycFile")), null))
			{
				final String id = String.valueOf(f.get(Path.parse("./id")));
				kycGroup.kycFiles.add(id);
				example(kycGroup, (nz(f.getString(Path.parse("./firstName"))) + " " + nz(f.getString(Path.parse("./lastName")))).trim().replace("***", t("(anonymisé)", "(anonymized)")));
				for (final String subject : subjectsOf(KYC, id))
					addSubject(kycGroup, subject);
				final String customer = f.getString(Path.parse("./customerNumber"));
				if (customer != null && customer.matches("\\d+"))
					kycGroup.customers.add(customer);
			}
		out.add(kycGroup);

		final Group breach = new Group("breach", t("Violation « accès non autorisé à l'outil d'e-mailing »", "Breach \"unauthorised access to the e-mailing tool\""),
			"tools/test/breach_test.py --keep");
		for (final Adaptation b : select("/root/DataBreach", "./title='" + q(BREACH_TITLE) + "'"))
			breach.breaches.add(String.valueOf(b.get(Path.parse("./id"))));
		out.add(breach);

		final Group external = new Group("external", t("Systèmes externes (demandes d'effacement de test, LegacyERP)",
			"External systems (test erasure requests, LegacyERP)"), "tools/test/external_systems_test.py --keep");
		for (final Adaptation r : select("/root/DataSubjectRequest", "starts-with(./channel,'TEST-LOT6')"))
		{
			addRequest(external, r);
			final String subject = r.getString(Path.parse("./subject"));
			if (subject != null)
				addSubject(external, subject);
		}
		if (!select("/root/ExternalSystem", "./code='LegacyERP'").isEmpty())
			external.systems.add("LegacyERP");
		out.add(external);

		final Group onboarding = new Group("onboarding", t("Entrée en relation B2C (clients « " + ONBOARDING_NAME + " »)",
			"B2C onboarding (customers \"" + ONBOARDING_NAME + "\")"), "tools/test/b2c_onboarding_test.py --keep");
		if (b2c != null)
			for (final Adaptation p : PersonFinder.select(b2c.getTable(Path.parse("/root/Person")), "./identification/lastName='" + ONBOARDING_NAME + "'"))
				addCustomer(onboarding, p);
		out.add(onboarding);
		return out;
	}

	private void addCustomer(final Group pGroup, final Adaptation pPerson)
	{
		final String key = String.valueOf(pPerson.get(Path.parse("./identification/id")));
		pGroup.customers.add(key);
		example(pGroup, nz(pPerson.getString(Path.parse("./identification/firstName"))) + " " + nz(pPerson.getString(Path.parse("./identification/lastName"))));
		for (final String subject : subjectsOf(B2C, key))
			addSubject(pGroup, subject);
	}

	/** A person of the register, every domain record of it (B2C customers) and every request about it. */
	private void addSubject(final Group pGroup, final String pSubject)
	{
		if (!pGroup.subjects.add(pSubject))
			return;
		for (final Adaptation presence : select("/root/SubjectPresence", "./subject='" + q(pSubject) + "'"))
			if (B2C.equals(presence.getString(Path.parse("./domain"))))
				pGroup.customers.add(presence.getString(Path.parse("./recordKey")));
		for (final Adaptation r : select("/root/DataSubjectRequest", "./subject='" + q(pSubject) + "'"))
			addRequest(pGroup, r);
	}

	private void addRequest(final Group pGroup, final Adaptation pRequest)
	{
		if (pGroup.requests.add(String.valueOf(pRequest.get(Path.parse("./id")))) && "presentation".equals(pGroup.code))
			example(pGroup, pRequest.get(Path.parse("./id")) + " " + pRequest.getString(Path.parse("./requestType")) + " "
				+ nz(pRequest.getString(Path.parse("./requesterFirstName"))) + " " + nz(pRequest.getString(Path.parse("./requesterLastName"))));
	}

	private static void example(final Group pGroup, final String pText)
	{
		if (pGroup.examples.size() < 12 && pText != null && !pText.trim().isEmpty() && !pGroup.examples.contains(pText.trim()))
			pGroup.examples.add(pText.trim());
	}

	private List<String> subjectsOf(final String pDomain, final String pRecordKey)
	{
		final List<String> out = new ArrayList<>();
		for (final Adaptation presence : select("/root/SubjectPresence", "./domain='" + q(pDomain) + "' and ./recordKey='" + q(pRecordKey) + "'"))
			out.add(presence.getString(Path.parse("./subject")));
		return out;
	}

	// ---------------------------------------------------------------- removal

	/** Removes the chosen groups; answers one line per step (what was done, or what failed). */
	public List<String> run(final List<Group> pGroups)
	{
		final Group all = new Group("all", "", null);
		for (final Group g : pGroups)
		{
			all.requests.addAll(g.requests);
			all.subjects.addAll(g.subjects);
			all.customers.addAll(g.customers);
			all.kycFiles.addAll(g.kycFiles);
			all.breaches.addAll(g.breaches);
			all.systems.addAll(g.systems);
		}
		final List<String> out = new ArrayList<>();
		out.add(terminateWorkflows(all.requests));

		final Map<String, Integer> privacyCounts = new LinkedHashMap<>();
		final ProcedureResult privacyResult = ProgrammaticService.createForSession(this.session, this.privacy.getHome()).execute(pContext -> {
			pContext.setAllPrivileges(true);
			for (final String request : all.requests)
				for (final String child : new String[] { "IdentityCheck", "MatchCandidate", "RequestExecution" })
					for (final Adaptation row : select("/root/" + child, "./request='" + q(request) + "'"))
						delete(pContext, row, child, privacyCounts);
			for (final String request : all.requests)
				deleteByKey(pContext, "/root/DataSubjectRequest", request, privacyCounts);
			for (final String subject : all.subjects)
			{
				for (final String child : new String[] { "Consent", "LegalHold", "SystemReference", "SubjectPresence" })
					for (final Adaptation row : select("/root/" + child, "./subject='" + q(subject) + "'"))
						delete(pContext, row, child, privacyCounts);
				deleteByKey(pContext, "/root/DataSubject", subject, privacyCounts);
			}
			for (final String breach : all.breaches)
			{
				for (final String child : new String[] { "BreachNotification", "BreachScope" })
					for (final Adaptation row : select("/root/" + child, "./breach='" + q(breach) + "'"))
						delete(pContext, row, child, privacyCounts);
				deleteByKey(pContext, "/root/DataBreach", breach, privacyCounts);
			}
			for (final String system : all.systems)
				deleteByKey(pContext, "/root/ExternalSystem", system, privacyCounts);
		});
		out.add(result(t("Registre de protection des données", "Data protection register"), privacyResult, privacyCounts));

		final Adaptation kyc = domainDataset(KYC);
		if (kyc != null && !all.kycFiles.isEmpty())
		{
			final Map<String, Integer> counts = new LinkedHashMap<>();
			final ProcedureResult r = ProgrammaticService.createForSession(this.session, kyc.getHome()).execute(pContext -> {
				pContext.setAllPrivileges(true);
				for (final String file : all.kycFiles)
				{
					for (final String child : new String[] { "ScreeningAlert", "IdentityDocument" })
						for (final Adaptation row : PersonFinder.select(kyc.getTable(Path.parse("/root/" + child)), "./kycFile='" + q(file) + "'"))
							delete(pContext, row, child, counts);
					final Adaptation row = kyc.getTable(Path.parse("/root/KycFile")).lookupAdaptationByPrimaryKey(PrimaryKey.parseString(file));
					if (row != null)
						delete(pContext, row, "KycFile", counts);
				}
			});
			out.add(result(t("Domaine KYC", "KYC domain"), r, counts));
		}

		final Adaptation b2c = domainDataset(B2C);
		if (b2c != null && !all.customers.isEmpty())
		{
			final Map<String, Integer> counts = new LinkedHashMap<>();
			final ProcedureResult r = ProgrammaticService.createForSession(this.session, b2c.getHome()).execute(pContext -> {
				pContext.setAllPrivileges(true);
				final AdaptationTable people = b2c.getTable(Path.parse("/root/Person"));
				for (final String customer : all.customers)
				{
					final Adaptation row = people.lookupAdaptationByPrimaryKey(PrimaryKey.parseString(customer));
					if (row != null)
						delete(pContext, row, "Person", counts);
				}
			});
			out.add(result(t("Domaine clients B2C", "B2C customer domain"), r, counts));
		}
		return out;
	}

	/** Ends the running PrivacyRequest instances of these requests (a deleted request would leave them pointing at nothing). */
	private String terminateWorkflows(final Set<String> pRequests)
	{
		if (pRequests.isEmpty())
			return t("Aucun workflow à terminer.", "No workflow to terminate.");
		int ended = 0;
		final List<String> failed = new ArrayList<>();
		final Thread thread = Thread.currentThread();
		final ClassLoader previous = thread.getContextClassLoader();
		try
		{
			// the engine's pools keep the loader of the thread that feeds them (CLAUDE.md §10): never this module's
			thread.setContextClassLoader(WorkflowEngine.class.getClassLoader());
			final WorkflowEngine engine = WorkflowEngine.getFromRepository(this.repository, this.session);
			final PublishedProcessKey publication = PublishedProcessKey.forName(com.on.ebx.privacy.identification.Identification.WORKFLOW);
			for (final String request : pRequests)
				try
				{
					for (final ProcessInstanceKey key : engine.getProcessInstanceKeysForDataContextVariable(publication, "requestId", request))
					{
						final ProcessInstance instance = engine.getProcessInstance(key);
						if (instance != null && !instance.isCompleted())
						{
							engine.terminateProcessInstance(key);
							ended++;
						}
					}
				}
				catch (final Exception e)
				{
					failed.add(request + " (" + e.getMessage() + ")");
				}
		}
		finally
		{
			thread.setContextClassLoader(previous);
		}
		return ended + t(" workflow(s) terminé(s)", " workflow(s) terminated") + (failed.isEmpty() ? "." : t(" ; échec pour ", "; failed for ") + String.join(", ", failed));
	}

	private static void delete(final com.orchestranetworks.service.ProcedureContext pContext, final Adaptation pRow, final String pTable,
		final Map<String, Integer> pCounts) throws Exception
	{
		pContext.doDelete(pRow.getAdaptationName(), false);
		pCounts.merge(pTable, 1, Integer::sum);
	}

	private void deleteByKey(final com.orchestranetworks.service.ProcedureContext pContext, final String pTable, final String pKey,
		final Map<String, Integer> pCounts) throws Exception
	{
		final Adaptation row = table(pTable).lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pKey));
		if (row != null)
			delete(pContext, row, pTable.substring(pTable.lastIndexOf('/') + 1), pCounts);
	}

	private String result(final String pWhere, final ProcedureResult pResult, final Map<String, Integer> pCounts)
	{
		if (pResult.hasFailed())
			return pWhere + t(" : ÉCHEC, rien n'a été supprimé — ", ": FAILED, nothing was deleted — ") + pResult.getException();
		if (pCounts.isEmpty())
			return pWhere + t(" : rien à supprimer.", ": nothing to delete.");
		final List<String> parts = new ArrayList<>();
		for (final Map.Entry<String, Integer> e : pCounts.entrySet())
			parts.add(e.getValue() + " " + e.getKey());
		return pWhere + " : " + String.join(", ", parts) + t(" supprimé(s).", " deleted.");
	}

	// ---------------------------------------------------------------- helpers

	private Adaptation domainDataset(final String pDomain)
	{
		for (final Adaptation domain : select("/root/RegisteredDomain", "./code='" + q(pDomain) + "'"))
		{
			final AdaptationHome home = this.repository.lookupHome(HomeKey.forBranchName(domain.getString(Path.parse("./dataspace"))));
			return home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(domain.getString(Path.parse("./dataset"))));
		}
		return null;
	}

	private List<Adaptation> select(final String pTable, final String pPredicate)
	{
		return PersonFinder.select(table(pTable), pPredicate);
	}

	private AdaptationTable table(final String pPath)
	{
		return this.privacy.getTable(Path.parse(pPath));
	}

	private String t(final String pFrench, final String pEnglish)
	{
		return t(this.locale, pFrench, pEnglish);
	}

	static String t(final Locale pLocale, final String pFrench, final String pEnglish)
	{
		return pLocale != null && "fr".equals(pLocale.getLanguage()) ? pFrench : pEnglish;
	}

	private static String q(final String pText)
	{
		return pText.replace("'", "''");
	}

	private static String nz(final String pText)
	{
		return pText == null ? "" : pText;
	}
}
