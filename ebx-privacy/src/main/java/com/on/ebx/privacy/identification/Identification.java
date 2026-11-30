package com.on.ebx.privacy.identification;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationHome;
import com.onwbp.adaptation.AdaptationName;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.PrimaryKey;
import com.onwbp.adaptation.SessionImpl;
import com.orchestranetworks.instance.HomeKey;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.service.OperationException;
import com.orchestranetworks.service.ProcedureContext;
import com.orchestranetworks.service.ProcedureResult;
import com.orchestranetworks.service.ProgrammaticService;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.service.UserReference;
import com.orchestranetworks.service.ValueContextForUpdate;
import com.orchestranetworks.workflow.ProcessLauncher;
import com.orchestranetworks.workflow.PublishedProcessKey;
import com.orchestranetworks.workflow.WorkflowEngine;

/**
 * Identification of the person behind a request: runs {@link PersonFinder}, keeps the candidates on the request
 * (MatchCandidate), and links the person when there is no doubt — in each domain where something was found, exactly one
 * CERTAIN candidate and no PROBABLE one. Otherwise the request waits for a person (status AMBIGUOUS or NOT_FOUND), who
 * confirms one or several candidates ({@link #link}) or that nothing is held ({@link #confirmNotFound}).
 *
 * <p>Linking reuses the person already known for one of the records (SubjectPresence, or the record key of an older
 * DataSubject), else creates one, and adds one SubjectPresence per domain. Writes run with all privileges once the
 * caller has been checked: the intake channel only has the right to submit requests.</p>
 */
public final class Identification
{
	public static final String WORKFLOW = System.getProperty("ebx.privacy.requestWorkflow", "PrivacyRequest");

	/** The outcome of a run: status, candidates and, when linked, the person. */
	public static final class Outcome
	{
		public String status;
		public String subjectId;
		public String note;
		public final List<PersonFinder.Candidate> candidates = new ArrayList<>();
	}

	/** One record chosen to link. */
	public static final class Choice
	{
		public final String domain;
		public final String recordKey;
		public final String evidence;

		public Choice(final String pDomain, final String pRecordKey, final String pEvidence)
		{
			this.domain = pDomain;
			this.recordKey = pRecordKey;
			this.evidence = pEvidence;
		}
	}

	private final Repository repository;
	private final Session session;
	private final Locale locale;
	private final Adaptation privacy;

	public Identification(final Repository pRepository, final Session pSession, final Locale pLocale)
	{
		this.repository = pRepository;
		this.session = pSession;
		this.locale = pLocale == null ? Locale.FRENCH : pLocale;
		final AdaptationHome home = pRepository.lookupHome(HomeKey.forBranchName(DomainAnalyzer.PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(DomainAnalyzer.PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + DomainAnalyzer.PRIVACY_DATASPACE + "/" + DomainAnalyzer.PRIVACY_DATASET + " not found");
	}

	public Adaptation request(final String pId)
	{
		final Adaptation request = table("/root/DataSubjectRequest").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pId));
		if (request == null)
			throw new IllegalArgumentException("unknown request " + pId);
		return request;
	}

	/** A request received from a channel: what the requester gave, as the intake endpoint read it. */
	public static final class Submission
	{
		public String type;
		public String channel;
		public Date receivedAt;
		public boolean identityVerified;
		public String country;
		public final PersonFinder.Given person = new PersonFinder.Given();
		public String notes;
		/** Language of the answer (fr, en, de, pt…); else the person's, else the country's (AccessDossier). */
		public String language;
	}

	/** Creates the request (status RECEIVED, the due dates computed by its triggers) and answers it. */
	public Adaptation create(final Submission pSubmission, final String pSubmittedBy)
	{
		final AdaptationTable requests = table("/root/DataSubjectRequest");
		final Adaptation[] created = new Adaptation[1];
		write(pContext -> {
			final ValueContextForUpdate row = pContext.getContextForNewOccurrence(requests);
			final Date received = pSubmission.receivedAt == null ? new Date() : pSubmission.receivedAt;
			row.setValue(pSubmission.type, Path.parse("./requestType"));
			row.setValue(pSubmission.channel, Path.parse("./channel"));
			row.setValue(received, Path.parse("./receivedAt"));
			if (pSubmission.identityVerified)
				row.setValue(received, Path.parse("./identityVerifiedAt"));
			row.setValue(pSubmission.person.lastName, Path.parse("./requesterLastName"));
			row.setValue(pSubmission.person.firstName, Path.parse("./requesterFirstName"));
			row.setValue(pSubmission.person.email, Path.parse("./requesterEmail"));
			row.setValue(pSubmission.person.phone, Path.parse("./requesterPhone"));
			row.setValue(pSubmission.person.birthDate, Path.parse("./requesterBirthDate"));
			row.setValue(pSubmission.person.customerId, Path.parse("./requesterCustomerId"));
			row.setValue(pSubmission.country, Path.parse("./requesterCountry"));
			row.setValue(cut(pSubmittedBy, 100), Path.parse("./submittedBy"));
			row.setValue(pSubmission.notes, Path.parse("./internalNotes"));
			row.setValue(cut(pSubmission.language, 5), Path.parse("./language"));
			row.setValue("PENDING", Path.parse("./identificationStatus"));
			created[0] = pContext.doCreateOccurrence(row, requests);
		});
		return created[0];
	}

	/** Searches, records the candidates, links when sure. A request that already names a person is left as it is. */
	public Outcome run(final Adaptation pRequest)
	{
		final Outcome outcome = new Outcome();
		final String known = pRequest.getString(Path.parse("./subject"));
		if (known != null)
		{
			outcome.status = pRequest.getString(Path.parse("./identificationStatus")) == null ? "CONFIRMED" : pRequest.getString(Path.parse("./identificationStatus"));
			outcome.subjectId = known;
			return outcome;
		}
		final PersonFinder.Given given = PersonFinder.Given.of(pRequest);
		if (!given.isEmpty())
			outcome.candidates.addAll(new PersonFinder(this.repository, this.privacy, this.locale, this.session).find(given));

		// per domain: one CERTAIN and no PROBABLE links on its own; a PROBABLE, or several CERTAIN, is a doubt
		final Map<String, List<PersonFinder.Candidate>> byDomain = new LinkedHashMap<>();
		for (final PersonFinder.Candidate candidate : outcome.candidates)
			if (!"WEAK".equals(candidate.confidence))
				byDomain.computeIfAbsent(candidate.domain, k -> new ArrayList<>()).add(candidate);
		// a PROBABLE record the register already links to the person of a CERTAIN one (another domain) is that person:
		// a KYC file holds no e-mail, yet it belongs to the customer the e-mail found
		final Set<String> certainPersons = new HashSet<>();
		for (final PersonFinder.Candidate candidate : outcome.candidates)
			if ("CERTAIN".equals(candidate.confidence) && personOf(candidate) != null)
				certainPersons.add(personOf(candidate));
		for (final PersonFinder.Candidate candidate : outcome.candidates)
			if ("PROBABLE".equals(candidate.confidence) && candidate.conflicts.isEmpty() && certainPersons.contains(personOf(candidate)))
			{
				candidate.confidence = "CERTAIN";
				candidate.matched.add(t("déjà rattaché à la même personne", "already linked to the same person"));
			}
		final List<Choice> sure = new ArrayList<>();
		boolean doubt = false;
		for (final List<PersonFinder.Candidate> list : byDomain.values())
		{
			if (list.size() == 1 && "CERTAIN".equals(list.get(0).confidence))
				sure.add(new Choice(list.get(0).domain, list.get(0).recordKey, String.join(", ", list.get(0).matched)));
			else
				doubt = true;
		}
		if (given.isEmpty())
		{
			outcome.status = "AMBIGUOUS";
			outcome.note = t("La demande ne donne ni nom, ni e-mail, ni téléphone, ni numéro client.", "The request gives no name, e-mail, phone or customer number.");
		}
		else if (byDomain.isEmpty())
		{
			outcome.status = "NOT_FOUND";
			outcome.note = t("Personne trouvée dans aucun domaine enregistré : à confirmer avant de répondre.",
				"Nobody found in any registered domain: to be confirmed before answering.");
		}
		else if (doubt)
		{
			outcome.status = "AMBIGUOUS";
			outcome.note = t("Plusieurs candidats, ou un rapprochement incertain : à identifier par une personne.",
				"Several candidates, or an uncertain match: a person must identify them.");
		}
		else
		{
			outcome.status = "AUTO";
			outcome.note = t("Rattachée automatiquement : ", "Linked automatically: ") + describe(sure);
		}
		store(pRequest, outcome);
		if ("AUTO".equals(outcome.status))
			outcome.subjectId = link(pRequest, sure, "AUTO", outcome.note);
		return outcome;
	}

	/** Links the request to the person found in these records (a person confirmed them, or the run was sure). */
	public String link(final Adaptation pRequest, final List<Choice> pChoices, final String pStatus, final String pNote)
	{
		if (pChoices.isEmpty())
			throw new IllegalArgumentException(t("Aucun enregistrement choisi.", "No record chosen."));
		final AdaptationTable presences = table("/root/SubjectPresence");
		final AdaptationTable subjects = table("/root/DataSubject");
		// the person already known for one of these records, if any
		String subjectId = null;
		for (final Choice choice : pChoices)
		{
			for (final Adaptation presence : PersonFinder.select(presences, "./domain='" + q(choice.domain) + "' and ./recordKey='" + q(choice.recordKey) + "'"))
				subjectId = subjectId == null ? presence.getString(Path.parse("./subject")) : subjectId;
			for (final Adaptation subject : PersonFinder.select(subjects, "./domain='" + q(choice.domain) + "' and ./goldenKey='" + q(choice.recordKey) + "'"))
				subjectId = subjectId == null ? subject.getString(Path.parse("./id")) : subjectId;
		}
		final String existing = subjectId;
		final String id = existing != null ? existing : UUID.randomUUID().toString();
		final List<String> present = new ArrayList<>();
		if (existing != null)
			for (final Adaptation presence : PersonFinder.select(presences, "./subject='" + q(existing) + "'"))
				present.add(presence.getString(Path.parse("./domain")) + "|" + presence.getString(Path.parse("./recordKey")));
		final String confidence = "AUTO".equals(pStatus) ? "CERTAIN" : "CONFIRMED";
		write(pContext -> {
			if (existing == null)
			{
				final Choice primary = pChoices.get(0);
				final Adaptation domain = table("/root/RegisteredDomain").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(primary.domain));
				final ValueContextForUpdate person = pContext.getContextForNewOccurrence(subjects);
				person.setValue(id, Path.parse("./id"));
				person.setValue(primary.domain, Path.parse("./domain"));
				person.setValue(primary.recordKey, Path.parse("./goldenKey"));
				person.setValue(pRequest.getString(Path.parse("./requesterCountry")), Path.parse("./residenceCountry"));
				person.setValue(domain == null ? null : domain.getString(Path.parse("./defaultCategory")), Path.parse("./category"));
				pContext.doCreateOccurrence(person, subjects);
			}
			for (final Choice choice : pChoices)
			{
				if (present.contains(choice.domain + "|" + choice.recordKey))
					continue;
				final ValueContextForUpdate presence = pContext.getContextForNewOccurrence(presences);
				presence.setValue(id, Path.parse("./subject"));
				presence.setValue(choice.domain, Path.parse("./domain"));
				presence.setValue(choice.recordKey, Path.parse("./recordKey"));
				presence.setValue(confidence, Path.parse("./confidence"));
				presence.setValue(cut(choice.evidence, 500), Path.parse("./evidence"));
				presence.setValue(new Date(), Path.parse("./linkedAt"));
				pContext.doCreateOccurrence(presence, presences);
			}
			final AdaptationTable candidates = table("/root/MatchCandidate");
			for (final Adaptation candidate : PersonFinder.select(candidates, "./request='" + pRequest.get(Path.parse("./id")) + "'"))
				for (final Choice choice : pChoices)
					if (choice.domain.equals(candidate.getString(Path.parse("./domain"))) && choice.recordKey.equals(candidate.getString(Path.parse("./recordKey"))))
					{
						final ValueContextForUpdate chosen = pContext.getContext(candidate.getAdaptationName());
						chosen.setValue(Boolean.TRUE, Path.parse("./chosen"));
						pContext.doModifyContent(candidate, chosen);
					}
			final ValueContextForUpdate request = pContext.getContext(pRequest.getAdaptationName());
			request.setValue(id, Path.parse("./subject"));
			request.setValue(pStatus, Path.parse("./identificationStatus"));
			request.setValue(cut(pNote, 1000), Path.parse("./identificationNote"));
			pContext.doModifyContent(pRequest, request);
		});
		final String type = pRequest.getString(Path.parse("./requestType"));
		if ("OPT_OUT_SALE".equals(type))
			applyOptOut(pRequest, id, "consent.optOutOfSale");
		else if ("LIMIT_SENSITIVE".equals(type))
			applyOptOut(pRequest, id, "consent.limitSensitive");
		return id;
	}

	/**
	 * A "Do not sell or share" (or "Limit the use of my sensitive data") request is honoured as soon as the person is known (the CCPA gives 15 business days, and
	 * nothing needs a human decision): the contract records the refusals and publishes them; the request's internal notes
	 * say what was done, the answer is still checked by a person in the workflow.
	 */
	private void applyOptOut(final Adaptation pRequest, final String pSubjectId, final String pOperation)
	{
		final String requestId = String.valueOf(pRequest.get(Path.parse("./id")));
		final String message = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"" + pOperation + "\",\"params\":{\"subject\":\"" + pSubjectId
			+ "\",\"signal\":\"REQUEST\",\"channel\":\"request " + requestId + "\",\"proof\":\"request " + requestId + "\"}}";
		final com.fasterxml.jackson.databind.JsonNode answer = com.on.ebx.privacy.contract.Contract.respond(this.session, message);
		final StringBuilder note = new StringBuilder(t("Opt-out appliqué : ", "Opt-out applied: "));
		if (answer.has("error"))
			note.append(t("ÉCHEC — ", "FAILED — ")).append(answer.path("error").path("message").asText());
		else
		{
			final List<String> done = new ArrayList<>();
			for (final com.fasterxml.jackson.databind.JsonNode purpose : answer.path("result").path("purposes"))
				done.add(purpose.path("label").asText() + (purpose.path("changed").asBoolean() ? "" : t(" (déjà refusé)", " (already refused)")));
			note.append(done.isEmpty() ? t("aucune finalité concernée au registre", "no purpose concerned in the register") : String.join(" ; ", done));
		}
		final Adaptation fresh = request(requestId);
		final String previous = fresh.getString(Path.parse("./internalNotes"));
		write(pContext -> {
			final ValueContextForUpdate row = pContext.getContext(fresh.getAdaptationName());
			row.setValue((previous == null ? "" : previous + "\n") + note, Path.parse("./internalNotes"));
			pContext.doModifyContent(fresh, row);
		});
	}

	/** A person confirms that nothing is held on the requester: the request goes on without a person. */
	public void confirmNotFound(final Adaptation pRequest, final String pNote)
	{
		write(pContext -> {
			final ValueContextForUpdate request = pContext.getContext(pRequest.getAdaptationName());
			// CONFIRMED without a person: someone checked that nothing is held (NOT_FOUND is the search's own, unconfirmed, result)
			request.setValue("CONFIRMED", Path.parse("./identificationStatus"));
			request.setValue(cut(pNote == null ? t("Confirmé : aucune donnée détenue.", "Confirmed: no data held.") : pNote, 1000), Path.parse("./identificationNote"));
			request.setValue("FULL", Path.parse("./decision"));
			pContext.doModifyContent(pRequest, request);
		});
	}

	/** Launches the request workflow as the system user, the submitter recorded as its creator. */
	public String launchWorkflow(final Adaptation pRequest, final UserReference pCreator)
	{
		final Session system = SessionImpl.createSessionForSystem(this.repository);
		final ProcessLauncher launcher = WorkflowEngine.getFromRepository(this.repository, system).getProcessLauncher(PublishedProcessKey.forName(WORKFLOW));
		launcher.setInputParameter("requestId", String.valueOf(pRequest.get(Path.parse("./id"))));
		if (pCreator != null)
			launcher.setCreator(pCreator);
		// the engine's token threads are created on demand by the thread that submits work and keep its context class
		// loader: launched with this module's loader, a later reload of the module leaves them on a stopped loader and every
		// token they pick dies in log4j, silently, for every workflow of the instance until Tomcat restarts (seen 2026-10-22)
		final Thread thread = Thread.currentThread();
		final ClassLoader previous = thread.getContextClassLoader();
		thread.setContextClassLoader(WorkflowEngine.class.getClassLoader());
		try
		{
			return launcher.launchProcess().format();
		}
		catch (final OperationException e)
		{
			throw new IllegalStateException(t("Lancement du workflow impossible : ", "Cannot launch the workflow: ") + e.getMessage(), e);
		}
		finally
		{
			thread.setContextClassLoader(previous);
		}
	}

	private void store(final Adaptation pRequest, final Outcome pOutcome)
	{
		final AdaptationTable candidates = table("/root/MatchCandidate");
		final List<Adaptation> previous = PersonFinder.select(candidates, "./request='" + pRequest.get(Path.parse("./id")) + "'");
		write(pContext -> {
			for (final Adaptation old : previous)
				pContext.doDelete(old.getAdaptationName(), false);
			for (final PersonFinder.Candidate candidate : pOutcome.candidates)
			{
				final ValueContextForUpdate row = pContext.getContextForNewOccurrence(candidates);
				row.setValue(String.valueOf(pRequest.get(Path.parse("./id"))), Path.parse("./request"));
				row.setValue(candidate.domain, Path.parse("./domain"));
				row.setValue(candidate.recordKey, Path.parse("./recordKey"));
				row.setValue(cut(candidate.label, 300), Path.parse("./recordLabel"));
				row.setValue(candidate.confidence, Path.parse("./confidence"));
				row.setValue(cut(String.join(", ", candidate.matched), 500), Path.parse("./matched"));
				row.setValue(cut(String.join(", ", candidate.conflicts), 500), Path.parse("./conflicts"));
				row.setValue(Boolean.FALSE, Path.parse("./chosen"));
				pContext.doCreateOccurrence(row, candidates);
			}
			final ValueContextForUpdate request = pContext.getContext(pRequest.getAdaptationName());
			request.setValue(pOutcome.status, Path.parse("./identificationStatus"));
			request.setValue(cut(pOutcome.note, 1000), Path.parse("./identificationNote"));
			if (!"AUTO".equals(pOutcome.status))
				request.setValue("IDENTITY_PENDING", Path.parse("./status"));
			pContext.doModifyContent(pRequest, request);
		});
	}

	/** A unit of work inside the Procedure (EBX's writes throw checked exceptions). */
	private interface Work
	{
		void run(ProcedureContext pContext) throws Exception;
	}

	private void write(final Work pWork)
	{
		final ProcedureResult result = ProgrammaticService.createForSession(this.session, this.privacy.getHome()).execute(pContext -> {
			// the caller was checked by the endpoint (intake role, PrivacyOffice or administrator)
			pContext.setAllPrivileges(true);
			pWork.run(pContext);
		});
		if (result.hasFailed())
			throw new IllegalStateException(String.valueOf(result.getException()));
	}

	private String describe(final List<Choice> pChoices)
	{
		final List<String> parts = new ArrayList<>();
		for (final Choice choice : pChoices)
			parts.add(choice.domain + " " + choice.recordKey + " (" + choice.evidence + ")");
		return String.join(" ; ", parts);
	}

	/** The person the register already links to this record (SubjectPresence), or null. */
	private String personOf(final PersonFinder.Candidate pCandidate)
	{
		for (final Adaptation presence : PersonFinder.select(table("/root/SubjectPresence"),
			"./domain='" + q(pCandidate.domain) + "' and ./recordKey='" + q(pCandidate.recordKey) + "'"))
			return presence.getString(Path.parse("./subject"));
		return null;
	}

	private AdaptationTable table(final String pPath)
	{
		return this.privacy.getTable(Path.parse(pPath));
	}

	private String t(final String pFrench, final String pEnglish)
	{
		return "fr".equals(this.locale.getLanguage()) ? pFrench : pEnglish;
	}

	private static String cut(final String pText, final int pMax)
	{
		return pText == null || pText.length() <= pMax ? pText : pText.substring(0, pMax - 1) + "…";
	}

	private static String q(final String pText)
	{
		return pText.replace("'", "''");
	}
}
