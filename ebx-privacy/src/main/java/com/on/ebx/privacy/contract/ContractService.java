package com.on.ebx.privacy.contract;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import com.on.ebx.privacy.Localized;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.on.ebx.privacy.PrivacyRoles;
import com.on.ebx.privacy.breach.BreachPlanner;
import com.on.ebx.privacy.erasure.SystemOrders;
import com.on.ebx.privacy.identification.PersonFinder;
import com.on.ebx.privacy.requests.Transfers;
import com.on.ebx.privacy.registration.DomainAnalyzer;
import com.on.ebx.privacy.rest.IntakeEndpoint;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationHome;
import com.onwbp.adaptation.AdaptationName;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.PrimaryKey;
import com.orchestranetworks.instance.HomeKey;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.service.ProcedureContext;
import com.orchestranetworks.service.ProcedureResult;
import com.orchestranetworks.service.ProgrammaticService;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.service.ValueContextForUpdate;

/**
 * The operations of {@link Contract}. Reads go through the caller's session; writes run with all privileges once the
 * caller's role has been checked (a business domain has no right on the register's tables, only on this contract).
 */
final class ContractService
{
	private static final List<String> CONSENT_STATUSES = Arrays.asList("GRANTED", "REFUSED", "WITHDRAWN");
	private static final List<String> HOLD_REASONS = Arrays.asList("AML_KYC", "LITIGATION", "TAX", "ACCOUNTING");
	/** Statuses of a person that forbid any new processing. */
	private static final List<String> BLOCKING = Arrays.asList("RESTRICTED", "PARTIALLY_ANONYMIZED", "ANONYMIZED", "ERASED");

	private final Repository repository;
	private final Session session;
	private final Locale locale;
	private Adaptation privacy;

	ContractService(final Repository pRepository, final Session pSession, final Locale pLocale)
	{
		this.repository = pRepository;
		this.session = pSession;
		this.locale = pLocale;
	}

	ObjectNode call(final String pMethod, final JsonNode pParams) throws ContractException
	{
		final PrivacyRoles.Capability needed = capability(pMethod);
		if (!PrivacyRoles.can(this.session, needed))
			throw new ContractException(ContractException.Type.FORBIDDEN, PrivacyRoles.required(needed));
		final AdaptationHome home = this.repository.lookupHome(HomeKey.forBranchName(DomainAnalyzer.PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(DomainAnalyzer.PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + DomainAnalyzer.PRIVACY_DATASPACE + "/" + DomainAnalyzer.PRIVACY_DATASET + " not found");
		switch (pMethod)
		{
		case "subject.register":
			return register(pParams);
		case "subject.resolve":
			return resolve(pParams);
		case "subject.status":
			return status(pParams);
		case "consent.record":
			return recordConsent(pParams);
		case "consent.check":
			return checkConsent(pParams);
		case "consent.audience":
			return audience(pParams);
		case "consent.publishAudience":
			return publishAudience(pParams);
		case "consent.optOutOfSale":
			return refusePurposes(pParams, "./saleOrSharing='true'", "opt-out request");
		case "consent.limitSensitive":
			return refusePurposes(pParams, "./usesSensitiveData='true'", "limit-sensitive request");
		case "transfers.check":
			return Contract.JSON.valueToTree(java.util.Collections.singletonMap("transfers",
				new Transfers(this.repository).check(subject(pParams).getString(Path.parse("./id")))));
		case "transfers.gaps":
			return Contract.JSON.valueToTree(java.util.Collections.singletonMap("gaps", new Transfers(this.repository).gaps(required(pParams, "domain"))));
		case "reports.register":
			return Contract.JSON.valueToTree(java.util.Collections.singletonMap("activities",
				new com.on.ebx.privacy.reports.Reports(this.repository).register(text(pParams, "domain"))));
		case "reports.dashboard":
			return Contract.JSON.valueToTree(new com.on.ebx.privacy.reports.Reports(this.repository).dashboard());
		case "maintenance.run":
		{
			final List<String> steps = new ArrayList<>();
			for (final JsonNode step : pParams.path("steps"))
				steps.add(step.asText());
			return Contract.JSON.valueToTree(new com.on.ebx.privacy.scheduler.Maintenance(this.repository, this.session)
				.run(steps, pParams.path("retentionMonths").asInt(60)));
		}
		case "breach.plan":
		case "breach.calendar":
		case "breach.notified":
		case "breach.subjectsInformed":
			return breach(pMethod, pParams);
		case "erasure.acknowledge":
			return acknowledge(pParams);
		case "erasure.sync":
			return syncOrders(pParams);
		case "erasure.orders":
			return Contract.JSON.valueToTree(java.util.Collections.singletonMap("orders",
				new SystemOrders(this.repository, this.session, this.locale).ofRequest(required(pParams, "request"))));
		case "legalHold.put":
			return putHold(pParams);
		case "legalHold.end":
			return endRelation(pParams);
		case "legalHold.release":
			return releaseHold(pParams);
		case "request.open":
			return openRequest(pParams);
		case "identity.challenge":
		case "identity.verify":
		case "identity.confirm":
			return identity(pMethod, pParams);
		default:
			throw new ContractException(ContractException.Type.METHOD_NOT_FOUND, "unknown operation " + pMethod + " (see contract.describe)");
		}
	}

	/** The capability an operation needs (PrivacyRoles): the domains' operations, or the office's. */
	static PrivacyRoles.Capability capability(final String pMethod)
	{
		if (pMethod.startsWith("breach."))
			return "breach.calendar".equals(pMethod) ? PrivacyRoles.Capability.VIEW_BREACHES : PrivacyRoles.Capability.HANDLE_BREACHES;
		if (pMethod.startsWith("reports.") || "transfers.gaps".equals(pMethod))
			return PrivacyRoles.Capability.REPORTS;
		if (pMethod.startsWith("maintenance."))
			return PrivacyRoles.Capability.MAINTENANCE;
		if ("request.open".equals(pMethod))
			return PrivacyRoles.Capability.SUBMIT_REQUEST;
		if ("identity.confirm".equals(pMethod))
			return PrivacyRoles.Capability.IDENTIFY;
		if (pMethod.startsWith("identity."))
			return PrivacyRoles.Capability.VERIFY_IDENTITY;
		return PrivacyRoles.Capability.DOMAIN_CONTRACT;
	}

	// ---------------------------------------------------------------- persons

	private ObjectNode register(final JsonNode pParams) throws ContractException
	{
		final String domainCode = required(pParams, "domain");
		final String recordKey = required(pParams, "recordKey");
		final Adaptation domain = domain(domainCode);
		// the person may be named already (a KYC file opened for a customer the B2C domain registered): the record joins it
		final String named = text(pParams, "subject");
		final String ofRecord = subjectOfRecord(domainCode, recordKey);
		if (named != null && ofRecord != null && !named.equals(ofRecord))
			throw new ContractException(ContractException.Type.INVALID_PARAMS, domainCode + " " + recordKey + " already belongs to person " + ofRecord);
		if (named != null && table("/root/DataSubject").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(named)) == null)
			throw new ContractException(ContractException.Type.NOT_FOUND, "no person " + named);
		final String known = named != null ? named : ofRecord;
		final String country = text(pParams, "residenceCountry");
		final String category = text(pParams, "category");
		final Date lastContact = date(pParams, "lastContact");
		final String language = text(pParams, "language");
		final String id = known != null ? known : UUID.randomUUID().toString();
		final boolean hasPresence = !PersonFinder.select(table("/root/SubjectPresence"),
			"./domain='" + q(domainCode) + "' and ./recordKey='" + q(recordKey) + "'").isEmpty();
		write(pContext -> {
			final AdaptationTable subjects = table("/root/DataSubject");
			if (known == null)
			{
				final ValueContextForUpdate person = pContext.getContextForNewOccurrence(subjects);
				person.setValue(id, Path.parse("./id"));
				person.setValue(domainCode, Path.parse("./domain"));
				person.setValue(recordKey, Path.parse("./goldenKey"));
				person.setValue(country, Path.parse("./residenceCountry"));
				person.setValue(category != null ? category : domain.getString(Path.parse("./defaultCategory")), Path.parse("./category"));
				person.setValue(lastContact, Path.parse("./lastContact"));
				person.setValue(cut(language, 5), Path.parse("./language"));
				pContext.doCreateOccurrence(person, subjects);
			}
			else if (country != null || lastContact != null || language != null)
			{
				final Adaptation existing = subjects.lookupAdaptationByPrimaryKey(PrimaryKey.parseString(id));
				final ValueContextForUpdate person = pContext.getContext(existing.getAdaptationName());
				if (country != null)
					person.setValue(country, Path.parse("./residenceCountry"));
				if (lastContact != null)
					person.setValue(lastContact, Path.parse("./lastContact"));
				if (language != null)
					person.setValue(cut(language, 5), Path.parse("./language"));
				pContext.doModifyContent(existing, person);
			}
			if (!hasPresence)
			{
				final AdaptationTable presences = table("/root/SubjectPresence");
				final ValueContextForUpdate presence = pContext.getContextForNewOccurrence(presences);
				presence.setValue(id, Path.parse("./subject"));
				presence.setValue(domainCode, Path.parse("./domain"));
				presence.setValue(recordKey, Path.parse("./recordKey"));
				presence.setValue("CERTAIN", Path.parse("./confidence"));
				presence.setValue("registered by the domain (" + this.session.getUserReference().getUserId() + ")", Path.parse("./evidence"));
				presence.setValue(new Date(), Path.parse("./linkedAt"));
				pContext.doCreateOccurrence(presence, presences);
			}
		});
		final ObjectNode out = Contract.JSON.createObjectNode();
		out.put("subject", id);
		out.put("created", known == null);
		return out;
	}

	private ObjectNode resolve(final JsonNode pParams) throws ContractException
	{
		final String domainCode = required(pParams, "domain");
		final String recordKey = required(pParams, "recordKey");
		domain(domainCode);
		final ObjectNode out = Contract.JSON.createObjectNode();
		final String id = subjectOfRecord(domainCode, recordKey);
		if (id == null)
			out.putNull("subject");
		else
			out.put("subject", id);
		return out;
	}

	private ObjectNode status(final JsonNode pParams) throws ContractException
	{
		final Adaptation subject = subject(pParams);
		final String id = subject.getString(Path.parse("./id"));
		final ObjectNode out = Contract.JSON.createObjectNode();
		out.put("subject", id);
		final String status = subject.getString(Path.parse("./status"));
		out.put("status", status);
		out.put("restricted", status != null && BLOCKING.contains(status));
		out.put("relationEnd", day(subject.getDate(Path.parse("./relationEnd"))));
		out.put("lastContact", day(subject.getDate(Path.parse("./lastContact"))));
		final ArrayNode presences = out.putArray("presences");
		for (final Adaptation p : PersonFinder.select(table("/root/SubjectPresence"), "./subject='" + q(id) + "'"))
			presences.addObject().put("domain", p.getString(Path.parse("./domain"))).put("recordKey", p.getString(Path.parse("./recordKey")));
		final ArrayNode holds = out.putArray("legalHolds");
		for (final Adaptation hold : PersonFinder.select(table("/root/LegalHold"), "./subject='" + q(id) + "' and ./status='ACTIVE'"))
			holds.add(hold(hold));
		final ArrayNode consents = out.putArray("consents");
		for (final Adaptation consent : PersonFinder.select(table("/root/Consent"), "./subject='" + q(id) + "' and not(./status='SUPERSEDED')"))
			consents.add(consent(consent));
		int open = 0;
		for (final Adaptation request : PersonFinder.select(table("/root/DataSubjectRequest"), "./subject='" + q(id) + "'"))
		{
			final String s = request.getString(Path.parse("./status"));
			if (!"ANSWERED".equals(s) && !"CLOSED".equals(s) && !"REJECTED".equals(s))
				open++;
		}
		out.put("openRequests", open);
		return out;
	}

	// ---------------------------------------------------------------- consents

	private ObjectNode recordConsent(final JsonNode pParams) throws ContractException
	{
		final Adaptation subject = subject(pParams);
		final String id = subject.getString(Path.parse("./id"));
		final Adaptation purpose = purpose(required(pParams, "purpose"));
		final String purposeId = String.valueOf(purpose.get(Path.parse("./id")));
		final String status = required(pParams, "status").toUpperCase(Locale.ROOT);
		if (!CONSENT_STATUSES.contains(status))
			throw new ContractException(ContractException.Type.INVALID_PARAMS, "status must be one of " + CONSENT_STATUSES);
		final Date at = dateTime(pParams, "at");
		final String textId = consentText(pParams, purposeId);
		// the domain's own key travels with the decision: the systems that read it know their customer, not our person id
		final String domainCode = text(pParams, "domain") != null ? text(pParams, "domain") : subject.getString(Path.parse("./domain"));
		final String recordKey = text(pParams, "recordKey") != null ? text(pParams, "recordKey") : subject.getString(Path.parse("./goldenKey"));
		final AdaptationTable consents = table("/root/Consent");
		final List<Adaptation> current = PersonFinder.select(consents,
			"./subject='" + q(id) + "' and ./purpose='" + purposeId + "' and (./status='GRANTED' or ./status='REFUSED')");
		final ObjectNode out = Contract.JSON.createObjectNode();
		out.put("subject", id);
		out.put("purpose", purposeId);
		final ArrayNode previous = out.putArray("previous");
		for (final Adaptation c : current)
			previous.add(consent(c));
		if ("WITHDRAWN".equals(status))
		{
			final List<Adaptation> granted = new ArrayList<>();
			for (final Adaptation c : current)
				if ("GRANTED".equals(c.getString(Path.parse("./status"))))
					granted.add(c);
			if (granted.isEmpty())
			{
				out.putNull("consent");
				out.put("status", current.isEmpty() ? null : current.get(0).getString(Path.parse("./status")));
				out.put("changed", false);
				return out;
			}
			write(pContext -> {
				for (final Adaptation c : granted)
				{
					final ValueContextForUpdate row = pContext.getContext(c.getAdaptationName());
					row.setValue("WITHDRAWN", Path.parse("./status"));
					row.setValue(at, Path.parse("./withdrawnAt"));
					if (c.getString(Path.parse("./recordKey")) == null)
					{
						row.setValue(domainCode, Path.parse("./domain"));
						row.setValue(cut(recordKey, 200), Path.parse("./recordKey"));
					}
					pContext.doModifyContent(c, row);
				}
			});
			final String consentId = String.valueOf(granted.get(0).get(Path.parse("./id")));
			out.put("consent", consentId);
			out.put("status", "WITHDRAWN");
			out.put("changed", true);
			out.set("publication", ConsentPublisher.publish(this.repository, consentId));
			return out;
		}
		// the same decision on the same text: nothing to record
		for (final Adaptation c : current)
			if (status.equals(c.getString(Path.parse("./status"))) && (textId == null || textId.equals(c.getString(Path.parse("./consentText")))))
			{
				out.put("consent", String.valueOf(c.get(Path.parse("./id"))));
				out.put("status", status);
				out.put("changed", false);
				return out;
			}
		final Adaptation[] created = new Adaptation[1];
		write(pContext -> {
			for (final Adaptation c : current)
			{
				final ValueContextForUpdate row = pContext.getContext(c.getAdaptationName());
				// a refusal after a grant withdraws the grant; any other new decision supersedes the previous one
				final boolean withdraws = "REFUSED".equals(status) && "GRANTED".equals(c.getString(Path.parse("./status")));
				row.setValue(withdraws ? "WITHDRAWN" : "SUPERSEDED", Path.parse("./status"));
				if (withdraws)
					row.setValue(at, Path.parse("./withdrawnAt"));
				pContext.doModifyContent(c, row);
			}
			final ValueContextForUpdate row = pContext.getContextForNewOccurrence(consents);
			row.setValue(id, Path.parse("./subject"));
			row.setValue(purposeId, Path.parse("./purpose"));
			row.setValue(textId, Path.parse("./consentText"));
			row.setValue(status, Path.parse("./status"));
			row.setValue(domainCode, Path.parse("./domain"));
			row.setValue(cut(recordKey, 200), Path.parse("./recordKey"));
			row.setValue(at, Path.parse("./givenAt"));
			row.setValue(cut(text(pParams, "channel"), 50), Path.parse("./channel"));
			row.setValue(cut(text(pParams, "proof"), 300), Path.parse("./proofReference"));
			final String parent = text(pParams, "parentReference");
			row.setValue(parent == null ? null : Boolean.TRUE, Path.parse("./parentalConsent"));
			row.setValue(cut(parent, 200), Path.parse("./parentReference"));
			created[0] = pContext.doCreateOccurrence(row, consents);
		});
		final String consentId = String.valueOf(created[0].get(Path.parse("./id")));
		out.put("consent", consentId);
		out.put("status", status);
		out.put("changed", true);
		// the superseded or withdrawn rows are not sent: the new decision carries the person's current choice
		out.set("publication", ConsentPublisher.publish(this.repository, consentId));
		return out;
	}

	private ObjectNode checkConsent(final JsonNode pParams) throws ContractException
	{
		final Adaptation subject = subject(pParams);
		final String id = subject.getString(Path.parse("./id"));
		final List<String> asked = new ArrayList<>();
		if (pParams.path("purposes").isArray())
			for (final JsonNode p : pParams.path("purposes"))
				asked.add(p.asText());
		else
			asked.add(required(pParams, "purpose"));
		final String personStatus = subject.getString(Path.parse("./status"));
		final ObjectNode out = Contract.JSON.createObjectNode();
		out.put("subject", id);
		final ArrayNode results = out.putArray("results");
		boolean all = true;
		for (final String purposeKey : asked)
		{
			final Adaptation purpose = purpose(purposeKey);
			final String purposeId = String.valueOf(purpose.get(Path.parse("./id")));
			final ObjectNode r = results.addObject();
			r.put("purpose", purposeId);
			r.put("label", Localized.text(purpose, "./label", this.locale));
			final List<Adaptation> decisions = PersonFinder.select(table("/root/Consent"),
				"./subject='" + q(id) + "' and ./purpose='" + purposeId + "' and not(./status='SUPERSEDED')");
			Adaptation latest = null;
			for (final Adaptation c : decisions)
				if (latest == null || after(c, latest))
					latest = c;
			final String decision = latest == null ? null : latest.getString(Path.parse("./status"));
			final String reason = decide(personStatus, decision, Boolean.TRUE.equals(purpose.get(Path.parse("./consentRequired"))),
				optOutRegime(subject.getList(Path.parse("./applicableRegulations"))));
			final boolean allowed = allowed(reason);
			r.put("allowed", allowed);
			r.put("reason", reason);
			if (latest != null)
				r.put("consent", String.valueOf(latest.get(Path.parse("./id"))));
			all &= allowed;
		}
		out.put("allowed", all);
		return out;
	}

	/**
	 * Why a person may or may not be processed for a purpose: PERSON_&lt;status&gt; (restricted, anonymized…), CONSENT_WITHDRAWN,
	 * CONSENT_REFUSED (also an objection to a legitimate interest), NO_CONSENT (the purpose requires one), else
	 * CONSENT_GRANTED or NO_CONSENT_REQUIRED, the two that allow.
	 */
	static String decide(final String pPersonStatus, final String pDecision, final boolean pConsentRequired, final boolean pOptOutRegime)
	{
		if (pPersonStatus != null && BLOCKING.contains(pPersonStatus))
			return "PERSON_" + pPersonStatus;
		if ("WITHDRAWN".equals(pDecision) || "REFUSED".equals(pDecision))
			return "CONSENT_" + pDecision;
		if (pConsentRequired && !"GRANTED".equals(pDecision))
			// under an opt-out regime only (the CCPA), what needs consent elsewhere is allowed until the person opts out
			return pOptOutRegime ? "OPT_OUT_REGIME" : "NO_CONSENT";
		return "GRANTED".equals(pDecision) ? "CONSENT_GRANTED" : "NO_CONSENT_REQUIRED";
	}

	static boolean allowed(final String pReason)
	{
		return "CONSENT_GRANTED".equals(pReason) || "NO_CONSENT_REQUIRED".equals(pReason) || "OPT_OUT_REGIME".equals(pReason);
	}

	/** True when the person has applicable regulations and every one of them follows the opt-out model. */
	private boolean optOutRegime(final List<?> pRegulations)
	{
		if (pRegulations == null || pRegulations.isEmpty())
			return false;
		for (final Object code : pRegulations)
		{
			final Adaptation regulation = table("/root/Regulation").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(String.valueOf(code)));
			if (regulation == null || !"OPT_OUT".equals(regulation.getString(Path.parse("./consentModel"))))
				return false;
		}
		return true;
	}

	/** The audience of a purpose in a domain: every record of the domain's person table, allowed or excluded with its reason. */
	private static final class Audience
	{
		String keyPath;
		final List<String> allowed = new ArrayList<>();
		final Map<String, String> excluded = new LinkedHashMap<>();
		final Map<String, Integer> reasons = new TreeMap<>();
	}

	private Audience computeAudience(final String pDomain, final Adaptation pPurpose) throws ContractException
	{
		final Adaptation domain = domain(pDomain);
		final AdaptationHome home = this.repository.lookupHome(HomeKey.forBranchName(domain.getString(Path.parse("./dataspace"))));
		final Adaptation dataset = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(domain.getString(Path.parse("./dataset"))));
		if (dataset == null)
			throw new ContractException(ContractException.Type.NOT_FOUND, "the dataset of domain " + pDomain + " is not found");
		final AdaptationTable persons = dataset.getTable(Path.parse(domain.getString(Path.parse("./subjectTable"))));
		final String purposeId = String.valueOf(pPurpose.get(Path.parse("./id")));
		final boolean required = Boolean.TRUE.equals(pPurpose.get(Path.parse("./consentRequired")));
		// record -> person, person -> status, person -> latest decision on the purpose: three reads, then a join in memory
		final Map<String, String> subjectOfKey = new HashMap<>();
		for (final Adaptation p : PersonFinder.select(table("/root/SubjectPresence"), "./domain='" + q(pDomain) + "'"))
			subjectOfKey.put(p.getString(Path.parse("./recordKey")), p.getString(Path.parse("./subject")));
		final Map<String, String> statusOf = new HashMap<>();
		final Map<String, Boolean> optOutOf = new HashMap<>();
		for (final Adaptation p : PersonFinder.select(table("/root/DataSubject"), null))
		{
			statusOf.put(p.getString(Path.parse("./id")), p.getString(Path.parse("./status")));
			optOutOf.put(p.getString(Path.parse("./id")), Boolean.valueOf(optOutRegime(p.getList(Path.parse("./applicableRegulations")))));
			if (pDomain.equals(p.getString(Path.parse("./domain"))) && p.getString(Path.parse("./goldenKey")) != null)
				subjectOfKey.putIfAbsent(p.getString(Path.parse("./goldenKey")), p.getString(Path.parse("./id")));
		}
		final Map<String, Adaptation> latest = new HashMap<>();
		for (final Adaptation c : PersonFinder.select(table("/root/Consent"), "./purpose='" + purposeId + "' and not(./status='SUPERSEDED')"))
		{
			final String subject = c.getString(Path.parse("./subject"));
			final Adaptation known = latest.get(subject);
			if (known == null || after(c, known))
				latest.put(subject, c);
		}
		final Audience out = new Audience();
		final Path[] keys = persons.getPrimaryKeySpec();
		out.keyPath = keys.length == 1 ? (keys[0].format().startsWith("/") ? "." + keys[0].format() : keys[0].format()) : null;
		for (final Adaptation record : PersonFinder.select(persons, null))
		{
			final String key = record.getOccurrencePrimaryKey().format();
			final String subject = subjectOfKey.get(key);
			final Adaptation decision = subject == null ? null : latest.get(subject);
			final String reason = decide(subject == null ? null : statusOf.get(subject), decision == null ? null : decision.getString(Path.parse("./status")), required,
				subject != null && Boolean.TRUE.equals(optOutOf.get(subject)));
			if (allowed(reason))
				out.allowed.add(key);
			else
				out.excluded.put(key, reason);
			out.reasons.merge(reason, 1, Integer::sum);
		}
		return out;
	}

	private ObjectNode audience(final JsonNode pParams) throws ContractException
	{
		final Adaptation purpose = purpose(required(pParams, "purpose"));
		final Audience audience = computeAudience(required(pParams, "domain"), purpose);
		final ObjectNode out = Contract.JSON.createObjectNode();
		out.put("domain", text(pParams, "domain"));
		out.put("purpose", String.valueOf(purpose.get(Path.parse("./id"))));
		out.put("label", Localized.text(purpose, "./label", this.locale));
		out.put("total", audience.allowed.size() + audience.excluded.size());
		out.put("allowedCount", audience.allowed.size());
		out.set("reasons", Contract.JSON.valueToTree(audience.reasons));
		if (pParams.path("includeKeys").asBoolean(true))
		{
			out.set("allowed", Contract.JSON.valueToTree(audience.allowed));
			final ArrayNode excluded = out.putArray("excluded");
			for (final Map.Entry<String, String> e : audience.excluded.entrySet())
				excluded.addObject().put("recordKey", e.getKey()).put("reason", e.getValue());
		}
		return out;
	}

	/**
	 * Runs a domain's outbound flow (a Connectors mapping on the domain's person table: a campaign list, a marketing topic)
	 * on the allowed records only: ebx-privacy is the gate, the flow itself knows nothing of consent.
	 */
	private ObjectNode publishAudience(final JsonNode pParams) throws ContractException
	{
		final Adaptation purpose = purpose(required(pParams, "purpose"));
		final String flow = required(pParams, "flow");
		final Audience audience = computeAudience(required(pParams, "domain"), purpose);
		final ObjectNode out = Contract.JSON.createObjectNode();
		out.put("flow", flow);
		out.put("purpose", String.valueOf(purpose.get(Path.parse("./id"))));
		out.put("allowedCount", audience.allowed.size());
		out.put("excludedCount", audience.excluded.size());
		out.set("reasons", Contract.JSON.valueToTree(audience.reasons));
		if (audience.allowed.isEmpty())
			return out.put("sent", false).put("reason", "nobody may be reached for this purpose");
		if (audience.keyPath == null)
			throw new ContractException(ContractException.Type.INVALID_PARAMS, "the person table of this domain has a composite key: not supported yet");
		// the smaller side makes the predicate: the allowed keys, or everyone but the excluded ones
		final boolean byAllowed = audience.allowed.size() <= audience.excluded.size();
		final List<String> clauses = new ArrayList<>();
		for (final String key : byAllowed ? audience.allowed : new ArrayList<>(audience.excluded.keySet()))
			clauses.add(audience.keyPath + "='" + q(key) + "'");
		final String predicate = clauses.isEmpty() ? null : byAllowed ? String.join(" or ", clauses) : "not(" + String.join(" or ", clauses) + ")";
		final ObjectNode params = Contract.JSON.createObjectNode().put("key", flow).put("scope", pParams.path("scope").asText("all"))
			.put("max", audience.allowed.size()).put("dryRun", pParams.path("dryRun").asBoolean(false));
		if (predicate != null)
			params.put("predicate", predicate);
		try
		{
			final JsonNode answer = Connectors.call(this.repository, "flows.run", params);
			if (answer == null)
				return out.put("sent", false).put("reason", "ebx-connectors is not running on this instance");
			if (answer.has("error"))
				return out.put("sent", false).put("reason", answer.path("error").path("message").asText());
			final JsonNode result = answer.path("result");
			out.put("sent", !params.path("dryRun").asBoolean());
			out.put("status", result.path("status").asText(null));
			out.put("runId", result.path("runId").asText(null));
			out.put("ok", result.path("ok").asInt(0));
			out.put("errors", result.path("errors").asInt(0));
			out.put("dryRun", params.path("dryRun").asBoolean());
			out.put("truncated", result.path("truncated").asBoolean(false));
			if (result.has("message"))
				out.put("message", result.get("message").asText());
			return out;
		}
		catch (final Exception e)
		{
			throw new IllegalStateException("flows.run failed: " + e.getMessage(), e);
		}
	}

	/**
	 * A refusal on every purpose a CCPA right covers, each published like any consent change: "Do not sell or share my
	 * personal information" (purposes marked sale or sharing; from a request or the Global Privacy Control signal, which
	 * the CCPA regulations require to be honoured as a request), "Limit the use of my sensitive personal information"
	 * (purposes marked as using sensitive data).
	 */
	private ObjectNode refusePurposes(final JsonNode pParams, final String pPurposes, final String pDefaultChannel) throws ContractException
	{
		final Adaptation subject = subject(pParams);
		final String signal = text(pParams, "signal") == null ? "REQUEST" : text(pParams, "signal").toUpperCase(Locale.ROOT);
		final ObjectNode out = Contract.JSON.createObjectNode();
		out.put("subject", subject.getString(Path.parse("./id")));
		out.put("signal", signal);
		final ArrayNode purposes = out.putArray("purposes");
		for (final Adaptation purpose : PersonFinder.select(table("/root/Purpose"), pPurposes))
		{
			final ObjectNode params = Contract.JSON.createObjectNode();
			params.put("subject", subject.getString(Path.parse("./id")));
			params.put("purpose", String.valueOf(purpose.get(Path.parse("./id"))));
			params.put("status", "REFUSED");
			params.put("channel", cut("GPC".equals(signal) ? "Global Privacy Control" : text(pParams, "channel") == null ? pDefaultChannel : text(pParams, "channel"), 50));
			if (text(pParams, "proof") != null)
				params.put("proof", text(pParams, "proof"));
			final ObjectNode recorded = recordConsent(params);
			recorded.put("label", Localized.text(purpose, "./label", this.locale));
			purposes.add(recorded);
		}
		return out;
	}

	// ---------------------------------------------------------------- breaches (lot 7)

	private ObjectNode breach(final String pMethod, final JsonNode pParams) throws ContractException
	{
		final BreachPlanner planner = new BreachPlanner(this.repository, this.session);
		final ObjectNode out = Contract.JSON.createObjectNode();
		try
		{
			switch (pMethod)
			{
			case "breach.plan":
				out.set("calendar", Contract.JSON.valueToTree(planner.plan(required(pParams, "breach"))));
				break;
			case "breach.calendar":
				planner.breach(required(pParams, "breach"));
				out.set("calendar", Contract.JSON.valueToTree(planner.calendar(required(pParams, "breach"))));
				break;
			case "breach.notified":
				out.set("notification", Contract.JSON.valueToTree(planner.notified(required(pParams, "notification"), dateTimeOrNull(pParams, "at"),
					text(pParams, "reference"), text(pParams, "lateReason"))));
				break;
			default:
				out.set("notification", Contract.JSON.valueToTree(planner.subjectsInformed(required(pParams, "notification"), dateTimeOrNull(pParams, "at"))));
			}
			return out;
		}
		catch (final IllegalArgumentException e)
		{
			throw new ContractException(ContractException.Type.NOT_FOUND, e.getMessage());
		}
		catch (final IllegalStateException e)
		{
			if (e.getMessage() != null && e.getMessage().startsWith("late notification"))
				throw new ContractException(ContractException.Type.INVALID_PARAMS, e.getMessage());
			throw e;
		}
	}

	private static Date dateTimeOrNull(final JsonNode pParams, final String pField) throws ContractException
	{
		return text(pParams, pField) == null ? null : dateTime(pParams, pField);
	}

	// ---------------------------------------------------------------- external systems (lot 6)

	/** A system's report on an erasure order it received: DONE (with the number of records it changed) or FAILED. */
	private ObjectNode acknowledge(final JsonNode pParams) throws ContractException
	{
		final String status = required(pParams, "status").toUpperCase(Locale.ROOT);
		final Integer records = pParams.hasNonNull("recordsTouched") ? Integer.valueOf(pParams.get("recordsTouched").asInt()) : null;
		try
		{
			return Contract.JSON.valueToTree(new SystemOrders(this.repository, this.session, this.locale)
				.acknowledge(required(pParams, "execution"), status, text(pParams, "message"), records));
		}
		catch (final IllegalArgumentException e)
		{
			throw new ContractException(e.getMessage().startsWith("no order") ? ContractException.Type.NOT_FOUND : ContractException.Type.INVALID_PARAMS, e.getMessage());
		}
	}

	/** Sends the orders waiting (and the failed ones when retryFailed), then reads the acknowledgements waiting on Kafka. */
	private ObjectNode syncOrders(final JsonNode pParams)
	{
		final SystemOrders orders = new SystemOrders(this.repository, this.session, this.locale);
		final SystemOrders.Report report = orders.dispatch(text(pParams, "request"), pParams.path("retryFailed").asBoolean(false));
		report.acknowledgements = orders.importAcknowledgements();
		final ObjectNode out = Contract.JSON.valueToTree(report.toMap());
		if (text(pParams, "request") != null)
			out.set("state", Contract.JSON.valueToTree(orders.ofRequest(text(pParams, "request"))));
		return out;
	}

	// ---------------------------------------------------------------- legal holds

	private ObjectNode putHold(final JsonNode pParams) throws ContractException
	{
		final Adaptation subject = subject(pParams);
		final String id = subject.getString(Path.parse("./id"));
		final String reason = required(pParams, "reason").toUpperCase(Locale.ROOT);
		if (!HOLD_REASONS.contains(reason))
			throw new ContractException(ContractException.Type.INVALID_PARAMS, "reason must be one of " + HOLD_REASONS);
		final String origin = text(pParams, "domain") != null ? text(pParams, "domain") : subject.getString(Path.parse("./domain"));
		final AdaptationTable holds = table("/root/LegalHold");
		for (final Adaptation hold : PersonFinder.select(holds,
			"./subject='" + q(id) + "' and ./reason='" + reason + "' and ./status='ACTIVE' and ./originDomain='" + q(origin) + "'"))
		{
			final ObjectNode out = hold(hold);
			out.put("created", false);
			return out;
		}
		final List<String> categories = new ArrayList<>();
		for (final JsonNode c : pParams.path("categories"))
			categories.add(c.asText());
		final Integer duration = pParams.hasNonNull("durationMonths") ? Integer.valueOf(pParams.get("durationMonths").asInt()) : null;
		final Date start = date(pParams, "startDate");
		final String appliesTo = text(pParams, "appliesTo") == null ? "ALL_DOMAINS" : text(pParams, "appliesTo").toUpperCase(Locale.ROOT);
		if (!"ALL_DOMAINS".equals(appliesTo) && !"ORIGIN_DOMAIN".equals(appliesTo))
			throw new ContractException(ContractException.Type.INVALID_PARAMS, "appliesTo must be ALL_DOMAINS or ORIGIN_DOMAIN");
		final Adaptation[] created = new Adaptation[1];
		write(pContext -> {
			final ValueContextForUpdate row = pContext.getContextForNewOccurrence(holds);
			row.setValue(id, Path.parse("./subject"));
			row.setValue(reason, Path.parse("./reason"));
			row.setValue(text(pParams, "country"), Path.parse("./country"));
			row.setValue(cut(text(pParams, "legalReference"), 300), Path.parse("./legalReference"));
			row.setValue(categories.isEmpty() ? null : categories, Path.parse("./categories"));
			row.setValue(start == null ? today() : start, Path.parse("./startDate"));
			row.setValue(duration, Path.parse("./durationMonths"));
			row.setValue("ACTIVE", Path.parse("./status"));
			row.setValue(origin, Path.parse("./originDomain"));
			row.setValue(appliesTo, Path.parse("./appliesTo"));
			created[0] = pContext.doCreateOccurrence(row, holds);
		});
		final ObjectNode out = hold(created[0]);
		out.put("created", true);
		return out;
	}

	private ObjectNode endRelation(final JsonNode pParams) throws ContractException
	{
		final Adaptation subject = subject(pParams);
		final String id = subject.getString(Path.parse("./id"));
		final Date end = date(pParams, "relationEnd") == null ? today() : date(pParams, "relationEnd");
		final String origin = text(pParams, "domain") != null ? text(pParams, "domain") : subject.getString(Path.parse("./domain"));
		final List<Adaptation> holds = PersonFinder.select(table("/root/LegalHold"),
			"./subject='" + q(id) + "' and ./status='ACTIVE' and ./originDomain='" + q(origin) + "' and osd:is-not-null(./durationMonths)");
		write(pContext -> {
			final ValueContextForUpdate person = pContext.getContext(subject.getAdaptationName());
			person.setValue(end, Path.parse("./relationEnd"));
			pContext.doModifyContent(subject, person);
			for (final Adaptation hold : holds)
			{
				final Calendar until = Calendar.getInstance();
				until.setTime(end);
				until.add(Calendar.MONTH, ((Number) hold.get(Path.parse("./durationMonths"))).intValue());
				final ValueContextForUpdate row = pContext.getContext(hold.getAdaptationName());
				row.setValue(until.getTime(), Path.parse("./endDate"));
				pContext.doModifyContent(hold, row);
			}
		});
		final ObjectNode out = Contract.JSON.createObjectNode();
		out.put("subject", id);
		out.put("relationEnd", day(end));
		final ArrayNode list = out.putArray("legalHolds");
		for (final Adaptation hold : holds)
			list.add(hold(table("/root/LegalHold").lookupAdaptationByPrimaryKey(hold.getOccurrencePrimaryKey())));
		return out;
	}

	private ObjectNode releaseHold(final JsonNode pParams) throws ContractException
	{
		final String key = required(pParams, "hold");
		final Adaptation hold = table("/root/LegalHold").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(key));
		if (hold == null)
			throw new ContractException(ContractException.Type.NOT_FOUND, "no legal hold " + key);
		write(pContext -> {
			final ValueContextForUpdate row = pContext.getContext(hold.getAdaptationName());
			row.setValue("RELEASED", Path.parse("./status"));
			row.setValue(today(), Path.parse("./endDate"));
			pContext.doModifyContent(hold, row);
		});
		return hold(table("/root/LegalHold").lookupAdaptationByPrimaryKey(hold.getOccurrencePrimaryKey()));
	}

	// ---------------------------------------------------------------- requests

	private ObjectNode openRequest(final JsonNode pParams) throws ContractException
	{
		final Map<String, Object> answer;
		try
		{
			answer = IntakeEndpoint.open(this.session, IntakeEndpoint.submission(pParams), this.locale);
		}
		catch (final IllegalArgumentException e)
		{
			throw new ContractException(ContractException.Type.INVALID_PARAMS, e.getMessage());
		}
		return Contract.JSON.valueToTree(answer);
	}

	private ObjectNode identity(final String pMethod, final JsonNode pParams) throws ContractException
	{
		final com.on.ebx.privacy.identity.IdentityChecks checks = new com.on.ebx.privacy.identity.IdentityChecks(this.repository, this.session, this.locale);
		final String request = required(pParams, "request");
		try
		{
			switch (pMethod)
			{
			case "identity.challenge":
				return Contract.JSON.valueToTree(checks.challenge(request));
			case "identity.verify":
				return Contract.JSON.valueToTree(checks.verify(request, required(pParams, "code")));
			default:
				return Contract.JSON.valueToTree(checks.confirm(request, required(pParams, "how")));
			}
		}
		catch (final IllegalArgumentException e)
		{
			throw new ContractException(e.getMessage() != null && e.getMessage().startsWith("unknown request")
				? ContractException.Type.NOT_FOUND : ContractException.Type.INVALID_PARAMS, e.getMessage());
		}
	}

	// ---------------------------------------------------------------- helpers

	/** The person named by {subject} or by {domain, recordKey}; NOT_FOUND when nobody is registered for it. */
	private Adaptation subject(final JsonNode pParams) throws ContractException
	{
		String id = text(pParams, "subject");
		if (id == null)
		{
			final String domainCode = text(pParams, "domain");
			final String recordKey = text(pParams, "recordKey");
			if (domainCode == null || recordKey == null)
				throw new ContractException(ContractException.Type.INVALID_PARAMS, "give subject, or domain and recordKey");
			domain(domainCode);
			id = subjectOfRecord(domainCode, recordKey);
			if (id == null)
				throw new ContractException(ContractException.Type.NOT_FOUND, "no person registered for " + domainCode + " " + recordKey + " (subject.register first)");
		}
		final Adaptation subject = table("/root/DataSubject").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(id));
		if (subject == null)
			throw new ContractException(ContractException.Type.NOT_FOUND, "no person " + id);
		return subject;
	}

	/** The person already known for a record: its presence, else an older person whose golden key is that record. */
	private String subjectOfRecord(final String pDomain, final String pRecordKey)
	{
		for (final Adaptation presence : PersonFinder.select(table("/root/SubjectPresence"),
			"./domain='" + q(pDomain) + "' and ./recordKey='" + q(pRecordKey) + "'"))
			return presence.getString(Path.parse("./subject"));
		for (final Adaptation subject : PersonFinder.select(table("/root/DataSubject"),
			"./domain='" + q(pDomain) + "' and ./goldenKey='" + q(pRecordKey) + "'"))
			return subject.getString(Path.parse("./id"));
		return null;
	}

	private Adaptation domain(final String pCode) throws ContractException
	{
		final Adaptation domain = table("/root/RegisteredDomain").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pCode));
		if (domain == null)
			throw new ContractException(ContractException.Type.NOT_FOUND, "no registered domain " + pCode);
		return domain;
	}

	private Adaptation purpose(final String pId) throws ContractException
	{
		final Adaptation purpose = pId.matches("\\d+") ? table("/root/Purpose").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pId)) : null;
		if (purpose == null)
			throw new ContractException(ContractException.Type.NOT_FOUND, "no purpose " + pId + " (the id of a Purpose of the register)");
		return purpose;
	}

	/** The consent text named by its id, or by its version for this purpose; null when none is given. */
	private String consentText(final JsonNode pParams, final String pPurposeId) throws ContractException
	{
		final String id = text(pParams, "consentText");
		final String version = text(pParams, "textVersion");
		if (id != null)
		{
			final Adaptation text = table("/root/ConsentText").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(id));
			if (text == null || !pPurposeId.equals(text.getString(Path.parse("./purpose"))))
				throw new ContractException(ContractException.Type.NOT_FOUND, "no consent text " + id + " for purpose " + pPurposeId);
			return id;
		}
		if (version == null)
			return null;
		for (final Adaptation text : PersonFinder.select(table("/root/ConsentText"), "./purpose='" + pPurposeId + "' and ./version='" + q(version) + "'"))
			return String.valueOf(text.get(Path.parse("./id")));
		throw new ContractException(ContractException.Type.NOT_FOUND, "no consent text version " + version + " for purpose " + pPurposeId);
	}

	private static boolean after(final Adaptation pA, final Adaptation pB)
	{
		final Date a = pA.getDate(Path.parse("./givenAt"));
		final Date b = pB.getDate(Path.parse("./givenAt"));
		if (a != null && b != null && !a.equals(b))
			return a.after(b);
		return ((Number) pA.get(Path.parse("./id"))).intValue() > ((Number) pB.get(Path.parse("./id"))).intValue();
	}

	private ObjectNode consent(final Adaptation pConsent)
	{
		final ObjectNode out = Contract.JSON.createObjectNode();
		out.put("consent", String.valueOf(pConsent.get(Path.parse("./id"))));
		out.put("purpose", pConsent.getString(Path.parse("./purpose")));
		out.put("status", pConsent.getString(Path.parse("./status")));
		out.put("consentText", pConsent.getString(Path.parse("./consentText")));
		out.put("givenAt", instant(pConsent.getDate(Path.parse("./givenAt"))));
		out.put("withdrawnAt", instant(pConsent.getDate(Path.parse("./withdrawnAt"))));
		out.put("channel", pConsent.getString(Path.parse("./channel")));
		return out;
	}

	private ObjectNode hold(final Adaptation pHold)
	{
		final ObjectNode out = Contract.JSON.createObjectNode();
		out.put("hold", String.valueOf(pHold.get(Path.parse("./id"))));
		out.put("subject", pHold.getString(Path.parse("./subject")));
		out.put("reason", pHold.getString(Path.parse("./reason")));
		out.put("status", pHold.getString(Path.parse("./status")));
		out.put("originDomain", pHold.getString(Path.parse("./originDomain")));
		out.put("appliesTo", pHold.getString(Path.parse("./appliesTo")) == null ? "ALL_DOMAINS" : pHold.getString(Path.parse("./appliesTo")));
		out.put("startDate", day(pHold.getDate(Path.parse("./startDate"))));
		final Object duration = pHold.get(Path.parse("./durationMonths"));
		if (duration == null)
			out.putNull("durationMonths");
		else
			out.put("durationMonths", ((Number) duration).intValue());
		out.put("endDate", day(pHold.getDate(Path.parse("./endDate"))));
		return out;
	}

	/** A unit of work inside the Procedure (EBX's writes throw checked exceptions). */
	private interface Work
	{
		void run(ProcedureContext pContext) throws Exception;
	}

	private void write(final Work pWork)
	{
		final ProcedureResult result = ProgrammaticService.createForSession(this.session, this.privacy.getHome()).execute(pContext -> {
			// the caller's role was checked by call(): a domain writes the register only through this contract
			pContext.setAllPrivileges(true);
			pWork.run(pContext);
		});
		if (result.hasFailed())
			throw new IllegalStateException(String.valueOf(result.getException()));
	}

	private AdaptationTable table(final String pPath)
	{
		return this.privacy.getTable(Path.parse(pPath));
	}

	private static String required(final JsonNode pParams, final String pField) throws ContractException
	{
		final String value = text(pParams, pField);
		if (value == null)
			throw new ContractException(ContractException.Type.INVALID_PARAMS, pField + " is required");
		return value;
	}

	private static String text(final JsonNode pNode, final String pField)
	{
		final JsonNode value = pNode == null ? null : pNode.get(pField);
		return value == null || value.isNull() || value.asText().trim().isEmpty() ? null : value.asText().trim();
	}

	private static Date date(final JsonNode pParams, final String pField) throws ContractException
	{
		final String text = text(pParams, pField);
		if (text == null)
			return null;
		try
		{
			return new SimpleDateFormat("yyyy-MM-dd").parse(text);
		}
		catch (final ParseException e)
		{
			throw new ContractException(ContractException.Type.INVALID_PARAMS, pField + " must be yyyy-MM-dd");
		}
	}

	/** A date and time (yyyy-MM-ddTHH:mm:ss), now when absent. */
	private static Date dateTime(final JsonNode pParams, final String pField) throws ContractException
	{
		final String text = text(pParams, pField);
		if (text == null)
			return new Date();
		try
		{
			return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").parse(text);
		}
		catch (final ParseException e)
		{
			throw new ContractException(ContractException.Type.INVALID_PARAMS, pField + " must be yyyy-MM-ddTHH:mm:ss");
		}
	}

	private static Date today()
	{
		final Calendar c = Calendar.getInstance();
		c.set(Calendar.HOUR_OF_DAY, 0);
		c.set(Calendar.MINUTE, 0);
		c.set(Calendar.SECOND, 0);
		c.set(Calendar.MILLISECOND, 0);
		return c.getTime();
	}

	private static String day(final Date pDate)
	{
		return pDate == null ? null : new SimpleDateFormat("yyyy-MM-dd").format(pDate);
	}

	private static String instant(final Date pDate)
	{
		return pDate == null ? null : new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(pDate);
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
