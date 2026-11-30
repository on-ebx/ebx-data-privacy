package com.on.ebx.privacy.erasure;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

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
import com.orchestranetworks.service.OperationException;
import com.orchestranetworks.service.ProcedureResult;
import com.orchestranetworks.service.ProgrammaticService;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.service.ValueContextForUpdate;

/**
 * Erasure of a person (GDPR art. 17 and its equivalents), driven by the register: every registered table of the
 * person's domain, every classified field with its anonymization rule, the table's choice ANONYMIZE or DELETE.
 *
 * <p>Order of work, as measured in lot 0 (CLAUDE.md §9): current values first, triggers off (otherwise Match and Merge
 * pairs the anonymized records as suspects of each other), then the history of each historized table in every
 * dataspace — closed dataspaces below the domain's are reopened and closed again, since the anonymizer only sees open
 * ones. Snapshots are not history: they are counted and reported, never rewritten.</p>
 *
 * <p>A legal hold (LegalHold ACTIVE, not ended) keeps the categories it names, or the whole person when it names none;
 * those fields are left as they are, a table holding one is anonymized rather than deleted, and the answer says why.
 * Every table and every external system reference gets a RequestExecution row.</p>
 */
public final class ErasureEngine
{
	/** One field of one record: what happens to it. */
	public static final class FieldStep
	{
		public final Path path;
		public final String label;
		public final String category;
		public final String rule;
		public final boolean held;
		final String fixed;

		FieldStep(final Path pPath, final String pLabel, final String pCategory, final String pRule, final boolean pHeld, final String pFixed)
		{
			this.path = pPath;
			this.label = pLabel;
			this.category = pCategory;
			this.rule = pRule;
			this.held = pHeld;
			this.fixed = pFixed;
		}
	}

	/** One registered table: its records of the person and the fields that change. */
	public static final class TableStep
	{
		public final String tablePath;
		public final String label;
		public final boolean historized;
		/** DELETE when the table says so and nothing in it is held; ANONYMIZE otherwise; NONE when no field changes. */
		public final String action;
		public final List<String> recordKeys = new ArrayList<>();
		public final List<FieldStep> fields = new ArrayList<>();
		public final String domain;
		final String registeredTableId;
		final Adaptation dataset;

		TableStep(final String pDomain, final Adaptation pDataset, final String pTablePath, final String pLabel, final boolean pHistorized,
			final String pAction, final String pRegisteredTableId)
		{
			this.domain = pDomain;
			this.dataset = pDataset;
			this.tablePath = pTablePath;
			this.label = pLabel;
			this.historized = pHistorized;
			this.action = pAction;
			this.registeredTableId = pRegisteredTableId;
		}

		/** Unique across domains: two domains may both have a /root/Person. */
		public String key()
		{
			return this.domain + "|" + this.tablePath;
		}

		public boolean hasHeldField()
		{
			for (final FieldStep field : this.fields)
				if (field.held)
					return true;
			return false;
		}
	}

	/** What an erasure of the request's person would do; {@link #blocked} is set when a hold keeps everything. */
	public static final class Plan
	{
		public final String requestId;
		public final String subjectId;
		public final String domainCode;
		public final List<TableStep> tables = new ArrayList<>();
		public final List<String> holds = new ArrayList<>();
		public final List<String> systems = new ArrayList<>();
		public final Set<String> heldCategories = new HashSet<>();
		public boolean heldEntirely;
		/** Holds limited to their origin domain (appliesTo ORIGIN_DOMAIN): the categories they keep there, or every one. */
		public final Map<String, Set<String>> heldByDomain = new HashMap<>();
		public final Set<String> domainsHeldEntirely = new HashSet<>();

		boolean isHeld(final String pDomain, final String pCategory)
		{
			return this.heldEntirely || this.heldCategories.contains(pCategory) || this.domainsHeldEntirely.contains(pDomain)
				|| this.heldByDomain.getOrDefault(pDomain, java.util.Collections.emptySet()).contains(pCategory);
		}
		public int snapshots;
		final List<Adaptation> datasets = new ArrayList<>();
		final List<Adaptation> references = new ArrayList<>();

		Plan(final String pRequestId, final String pSubjectId, final String pDomainCode, final Adaptation pDataset)
		{
			this.requestId = pRequestId;
			this.subjectId = pSubjectId;
			this.domainCode = pDomainCode;
		}

		public boolean blocked()
		{
			return this.heldEntirely;
		}

		public boolean partial()
		{
			for (final TableStep table : this.tables)
				if (table.hasHeldField())
					return true;
			return false;
		}
	}

	/** Counts of an execution, per table path. */
	public static final class Outcome
	{
		public final Map<String, int[]> perTable = new LinkedHashMap<>();   // records changed, history rows
		public int reopened;
		public String closeErrors = "";
		public String answer;
		public String decision;
		public long millis;
		/** The orders handed to the external systems right after the erasure (lot 6). */
		public SystemOrders.Report orders;
	}

	private final Repository repository;
	private final Session session;
	private final Locale locale;
	private final Adaptation privacy;

	public ErasureEngine(final Repository pRepository, final Session pSession, final Locale pLocale)
	{
		this.repository = pRepository;
		this.session = pSession;
		this.locale = pLocale == null ? Locale.FRENCH : pLocale;
		final AdaptationHome home = pRepository.lookupHome(HomeKey.forBranchName(DomainAnalyzer.PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(DomainAnalyzer.PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + DomainAnalyzer.PRIVACY_DATASPACE + "/" + DomainAnalyzer.PRIVACY_DATASET + " not found");
	}

	public Adaptation request(final String pRequestId)
	{
		final Adaptation request = byKey("/root/DataSubjectRequest", pRequestId);
		if (request == null)
			throw new IllegalArgumentException("unknown request " + pRequestId);
		return request;
	}

	/** True when this request has already been carried out (it has execution rows): a later erasure is a new request. */
	public boolean alreadyRun(final Adaptation pRequest)
	{
		return !select(this.privacy.getTable(Path.parse("/root/RequestExecution")), "./request='" + pRequest.get(Path.parse("./id")) + "'").isEmpty();
	}

	/** The plan for an erasure request; reads only. */
	public Plan plan(final Adaptation pRequest)
	{
		if (!"ERASURE".equals(pRequest.getString(Path.parse("./requestType"))))
			throw new IllegalArgumentException(t("La demande n'est pas une demande d'effacement.", "The request is not an erasure request."));
		final String subjectId = pRequest.getString(Path.parse("./subject"));
		final Adaptation subject = subjectId == null ? null : byKey("/root/DataSubject", subjectId);
		if (subject == null)
			throw new IllegalArgumentException(t("La demande ne désigne aucune personne connue.", "The request names no known person."));
		return plan(subject, String.valueOf(pRequest.get(Path.parse("./id"))));
	}

	/** What an erasure of this person would do now, without any request (the person form's "erasure plan" block). */
	public Plan planFor(final Adaptation pSubject)
	{
		return plan(pSubject, null);
	}

	private Plan plan(final Adaptation subject, final String pRequestId)
	{
		final String subjectId = subject.getString(Path.parse("./id"));
		// every domain the person is present in (SubjectPresence), else the domain and key of the person record itself
		final List<String[]> presences = new ArrayList<>();
		for (final Adaptation presence : select(this.privacy.getTable(Path.parse("/root/SubjectPresence")), "./subject='" + q(subjectId) + "'"))
			presences.add(new String[] { presence.getString(Path.parse("./domain")), presence.getString(Path.parse("./recordKey")) });
		if (presences.isEmpty())
			presences.add(new String[] { subject.getString(Path.parse("./domain")), subject.getString(Path.parse("./goldenKey")) });
		final Plan plan = new Plan(pRequestId, subjectId, presences.get(0)[0], null);

		final Date today = new Date();
		for (final Adaptation hold : select(this.privacy.getTable(Path.parse("/root/LegalHold")), "./subject='" + q(subjectId) + "' and ./status='ACTIVE'"))
		{
			final Date end = hold.getDate(Path.parse("./endDate"));
			if (end != null && end.before(today))
				continue;
			final List<?> categories = hold.getList(Path.parse("./categories"));
			// a hold limited to its origin domain keeps that domain's data only (the KYC file, not the marketing contact)
			final String onlyIn = "ORIGIN_DOMAIN".equals(hold.getString(Path.parse("./appliesTo"))) ? hold.getString(Path.parse("./originDomain")) : null;
			if (onlyIn != null && (categories == null || categories.isEmpty()))
				plan.domainsHeldEntirely.add(onlyIn);
			else if (onlyIn != null)
				for (final Object category : categories)
					plan.heldByDomain.computeIfAbsent(onlyIn, k -> new HashSet<>()).add(String.valueOf(category));
			else if (categories == null || categories.isEmpty())
				plan.heldEntirely = true;
			else
				for (final Object category : categories)
					plan.heldCategories.add(String.valueOf(category));
			plan.holds.add(join(" · ", hold.getString(Path.parse("./reason")), hold.getString(Path.parse("./legalReference")),
				end == null ? null : t("jusqu'au ", "until ") + date(end),
				onlyIn != null ? t("domaine ", "domain ") + onlyIn + t(" seulement", " only") : null,
				categories == null || categories.isEmpty() ? t("toutes les données", "all data")
					: labels("/root/PersonalDataCategory", categories)));
		}

		for (final String[] presence : presences)
			planDomain(plan, presence[0], presence[1]);
		for (final Adaptation reference : select(this.privacy.getTable(Path.parse("/root/SystemReference")), "./subject='" + q(subjectId) + "'"))
		{
			plan.references.add(reference);
			plan.systems.add(join(" · ", reference.getString(Path.parse("./system")), reference.getString(Path.parse("./objectName")),
				reference.getString(Path.parse("./externalKey"))));
		}
		return plan;
	}

	/** The tables of one domain where the person is present, under the record key they have there. */
	private void planDomain(final Plan plan, final String domainCode, final String goldenKey)
	{
		final Adaptation domain = byKey("/root/RegisteredDomain", domainCode);
		final AdaptationHome home = domain == null ? null
			: this.repository.lookupHome(HomeKey.forBranchName(domain.getString(Path.parse("./dataspace"))));
		final Adaptation dataset = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(domain.getString(Path.parse("./dataset"))));
		if (dataset == null)
			throw new IllegalArgumentException(t("Le domaine de la personne n'est pas joignable : ", "The person's domain cannot be reached: ") + domainCode);
		if (!plan.datasets.contains(dataset))
		{
			plan.datasets.add(dataset);
			plan.snapshots += snapshotsHolding(dataset);
		}
		final List<Adaptation> registered = select(this.privacy.getTable(Path.parse("/root/RegisteredTable")), "./domain='" + q(domainCode) + "'");
		// children before the person's own table: a deleted child never points to a record already changed
		registered.sort((a, b) -> (b.getString(Path.parse("./pathToSubject")) == null ? 0 : 1) - (a.getString(Path.parse("./pathToSubject")) == null ? 0 : 1));
		for (final Adaptation row : registered)
		{
			final AdaptationTable table = dataset.getTable(Path.parse(row.getString(Path.parse("./tablePath"))));
			final String toSubject = row.getString(Path.parse("./pathToSubject"));
			final List<FieldStep> fields = new ArrayList<>();
			for (final Adaptation field : select(this.privacy.getTable(Path.parse("/root/PersonalDataField")), "./registeredTable='" + row.get(Path.parse("./id")) + "'"))
			{
				final String category = field.getString(Path.parse("./category"));
				final String rule = field.getString(Path.parse("./anonymizationRule"));
				if (category == null || "UNCLASSIFIED".equals(field.getString(Path.parse("./status"))) || "KEEP".equals(rule))
					continue;
				final Path path = Path.parse(field.getString(Path.parse("./fieldPath")));
				final SchemaNode node = table.getTableOccurrenceRootNode().getNode(path);
				if (node == null)
					continue;
				fields.add(new FieldStep(path, fieldLabel(node, table.getTableOccurrenceRootNode()), category, rule,
					plan.isHeld(domainCode, category), field.getString(Path.parse("./fixedValue"))));
			}
			boolean anyChange = false;
			boolean anyHeld = false;
			for (final FieldStep field : fields)
			{
				anyChange |= !field.held;
				anyHeld |= field.held;
			}
			final boolean delete = "DELETE".equals(row.getString(Path.parse("./onErasure"))) && toSubject != null && !anyHeld && !plan.heldEntirely
				&& !plan.domainsHeldEntirely.contains(domainCode);
			final TableStep step = new TableStep(domainCode, dataset, table.getTablePath().format(), table.getTableNode().getLabel(this.locale), table.getHistory() != null,
				delete ? "DELETE" : anyChange ? "ANONYMIZE" : "NONE", String.valueOf(row.get(Path.parse("./id"))));
			step.fields.addAll(fields);
			if (goldenKey != null)
			{
				if (toSubject == null)
				{
					final Adaptation person = table.lookupAdaptationByPrimaryKey(PrimaryKey.parseString(goldenKey));
					if (person != null)
						step.recordKeys.add(person.getOccurrencePrimaryKey().format());
				}
				else
					for (final Adaptation record : select(table, toSubject + "='" + q(goldenKey) + "'"))
						step.recordKeys.add(record.getOccurrencePrimaryKey().format());
			}
			plan.tables.add(step);
		}
	}

	/** Runs the plan, records it in the request, and answers the counts. */
	public Outcome execute(final Adaptation pRequest, final Plan pPlan)
	{
		com.on.ebx.privacy.identity.IdentityChecks.requireVerified(pRequest, this.locale);
		final Outcome outcome = new Outcome();
		final long start = System.nanoTime();
		final String reason = "ebx-privacy erasure, request " + pPlan.requestId;
		if (!pPlan.blocked())
		{
			// 1. current values, triggers off, one Procedure per domain dataspace
			for (final Adaptation dataset : pPlan.datasets)
			{
			final ProgrammaticService current = ProgrammaticService.createForSession(this.session, dataset.getHome());
			current.setSessionTrackingInfo(reason);
			final ProcedureResult result = current.execute(pContext -> {
				pContext.setTriggerActivation(false);
				pContext.setExecutionInformation(reason);
				for (final TableStep step : pPlan.tables)
				{
					if (step.dataset != dataset)
						continue;
					final AdaptationTable table = step.dataset.getTable(Path.parse(step.tablePath));
					int changed = 0;
					for (final String key : step.recordKeys)
					{
						final Adaptation record = table.lookupAdaptationByPrimaryKey(PrimaryKey.parseString(key));
						if (record == null)
							continue;
						if ("DELETE".equals(step.action))
						{
							pContext.doDelete(record.getAdaptationName(), false);
							changed++;
						}
						else if ("ANONYMIZE".equals(step.action))
						{
							final ValueContextForUpdate values = pContext.getContext(record.getAdaptationName());
							for (final FieldStep field : step.fields)
								if (!field.held)
									values.setValue(FieldRule.apply(field.rule, table.getTableOccurrenceRootNode().getNode(field.path),
										record.get(field.path), pPlan.subjectId, field.fixed), field.path);
							pContext.doModifyContent(record, values);
							changed++;
						}
					}
					outcome.perTable.put(step.key(), new int[] { changed, 0 });
				}
			});
			if (result.hasFailed())
				throw new IllegalStateException(String.valueOf(result.getException()));
			}

			// 2. history, every dataspace: closed ones are reopened first, then closed again
			final List<AdaptationHome> reopened = new ArrayList<>();
			try
			{
				boolean anyHistory = false;
				for (final TableStep step : pPlan.tables)
					anyHistory |= step.historized && !"NONE".equals(step.action) && !step.recordKeys.isEmpty();
				final List<AdaptationHome> closedHomes = new ArrayList<>();
				if (anyHistory)
					for (final Adaptation dataset : pPlan.datasets)
						for (final AdaptationHome closed : closedBranchesUnder(dataset.getHome()))
							if (!closedHomes.contains(closed))
								closedHomes.add(closed);
				for (final AdaptationHome closed : closedHomes)
					{
						try
						{
							this.repository.reopenHome(closed, this.session);
						}
						catch (final OperationException e)
						{
							throw new IllegalStateException(t("Impossible de rouvrir l'espace fermé ", "Cannot reopen the closed dataspace ")
								+ closed.getKey().getName() + " : " + e.getMessage(), e);
						}
						reopened.add(closed);
					}
				for (final TableStep step : pPlan.tables)
				{
					if (!step.historized || "NONE".equals(step.action))
						continue;
					final AdaptationTable table = step.dataset.getTable(Path.parse(step.tablePath));
					final AtomicInteger rows = new AtomicInteger();
					for (final String key : step.recordKeys)
						this.repository.newAnonymizer()
							.setTable(table.getTablePath(), step.dataset.getSchemaLocation())
							.setDatasetReference(step.dataset.getDatasetReference())
							.setRecordKey(PrimaryKey.parseString(key))
							.anonymizeHistory(pContext -> {
								rows.incrementAndGet();
								for (final FieldStep field : step.fields)
									if (!field.held)
									{
										final SchemaNode node = table.getTableOccurrenceRootNode().getNode(field.path);
										pContext.setValue(FieldRule.apply(field.rule, node, pContext.getValue(field.path), pPlan.subjectId, field.fixed), field.path);
									}
							});
					outcome.perTable.get(step.key())[1] = rows.get();
				}
			}
			finally
			{
				outcome.reopened = reopened.size();
				outcome.closeErrors = closeAll(reopened);
			}
		}

		// 3. trace: one execution row per table and per external system, the person's status, the request's answer
		outcome.decision = pPlan.blocked() ? "REFUSED" : pPlan.partial() ? "PARTIAL" : "FULL";
		outcome.answer = answer(pPlan, outcome);
		final ProcedureResult trace = ProgrammaticService.createForSession(this.session, this.privacy.getHome()).execute(pContext -> {
			final AdaptationTable executions = this.privacy.getTable(Path.parse("/root/RequestExecution"));
			final Date now = new Date();
			for (final TableStep step : pPlan.tables)
			{
				final int[] counts = outcome.perTable.getOrDefault(step.key(), new int[2]);
				final ValueContextForUpdate row = pContext.getContextForNewOccurrence(executions);
				row.setValue(pPlan.requestId, Path.parse("./request"));
				row.setValue(pPlan.blocked() || step.hasHeldField() && "NONE".equals(step.action) ? "NONE_LEGAL_HOLD"
					: "NONE".equals(step.action) ? "ANONYMIZE" : step.action, Path.parse("./action"));
				row.setValue(pPlan.blocked() ? "BLOCKED_BY_HOLD" : "DONE", Path.parse("./status"));
				row.setValue(now, Path.parse("./executedAt"));
				row.setValue(Integer.valueOf(counts[0]), Path.parse("./recordsTouched"));
				row.setValue(Integer.valueOf(counts[1]), Path.parse("./historyRows"));
				row.setValue(cut(step.label + " (" + step.tablePath + ")" + (step.hasHeldField() ? t(" — conservé : ", " — kept: ") + heldLabels(step) : "")
					+ ("NONE".equals(step.action) && !step.hasHeldField() ? t(" — aucun champ classé à modifier", " — no classified field to change") : ""), 1000),
					Path.parse("./message"));
				pContext.doCreateOccurrence(row, executions);
			}
			for (final Adaptation reference : pPlan.references)
			{
				final ValueContextForUpdate row = pContext.getContextForNewOccurrence(executions);
				row.setValue(pPlan.requestId, Path.parse("./request"));
				row.setValue(String.valueOf(reference.get(Path.parse("./id"))), Path.parse("./systemReference"));
				row.setValue(pPlan.blocked() ? "NONE_LEGAL_HOLD" : "ANONYMIZE", Path.parse("./action"));
				row.setValue(pPlan.blocked() ? "BLOCKED_BY_HOLD" : "TO_SEND", Path.parse("./status"));
				row.setValue(cut(t("À transmettre au système ", "To be sent to system ") + reference.getString(Path.parse("./system")), 1000), Path.parse("./message"));
				row.setValue(reference.getString(Path.parse("./system")), Path.parse("./system"));
				row.setValue(reference.getString(Path.parse("./objectName")), Path.parse("./objectName"));
				row.setValue(reference.getString(Path.parse("./externalKey")), Path.parse("./externalKey"));
				row.setValue(Integer.valueOf(0), Path.parse("./attempts"));
				pContext.doCreateOccurrence(row, executions);
			}
			if (!pPlan.blocked())
			{
				final Adaptation subject = byKey("/root/DataSubject", pPlan.subjectId);
				final ValueContextForUpdate status = pContext.getContext(subject.getAdaptationName());
				status.setValue(pPlan.partial() ? "PARTIALLY_ANONYMIZED" : "ANONYMIZED", Path.parse("./status"));
				pContext.doModifyContent(subject, status);
			}
			final ValueContextForUpdate request = pContext.getContext(pRequest.getAdaptationName());
			request.setValue(outcome.decision, Path.parse("./decision"));
			request.setValue(outcome.answer, Path.parse("./responseToSubject"));
			pContext.doModifyContent(pRequest, request);
		});
		if (trace.hasFailed())
			throw new IllegalStateException(String.valueOf(trace.getException()));
		// 4. the orders to the systems outside EBX; a failure to send stays on its execution row, the erasure stands
		if (!pPlan.blocked() && !pPlan.references.isEmpty())
			outcome.orders = new SystemOrders(this.repository, this.session, this.locale).dispatch(pPlan.requestId, false);
		outcome.millis = (System.nanoTime() - start) / 1_000_000;
		return outcome;
	}

	/** The answer to the person: what was erased, what is kept and why, what remains to be done elsewhere. */
	private String answer(final Plan pPlan, final Outcome pOutcome)
	{
		final StringBuilder out = new StringBuilder();
		if (pPlan.blocked())
			out.append(t("Nous ne pouvons pas effacer vos données pour l'instant : une obligation légale nous impose de les conserver.\n",
				"We cannot erase your data for now: a legal obligation requires us to keep it.\n"));
		else
		{
			out.append(t("Vos données ont été effacées (anonymisées ou supprimées), y compris dans l'historique de nos systèmes :\n",
				"Your data has been erased (anonymized or deleted), including in the history of our systems:\n"));
			for (final TableStep step : pPlan.tables)
			{
				if ("NONE".equals(step.action) || step.recordKeys.isEmpty())
					continue;
				final List<String> erased = new ArrayList<>();
				for (final FieldStep field : step.fields)
					if (!field.held)
						erased.add(field.label);
				out.append("  - ").append(step.label).append(t(" : ", ": "))
					.append("DELETE".equals(step.action) ? t("supprimé", "deleted") : String.join(", ", erased)).append('\n');
			}
		}
		if (!pPlan.holds.isEmpty())
		{
			out.append(t("\nDonnées conservées au titre d'une obligation légale :\n", "\nData kept under a legal obligation:\n"));
			for (final String hold : pPlan.holds)
				out.append("  - ").append(hold).append('\n');
		}
		if (!pPlan.systems.isEmpty() && !pPlan.blocked())
		{
			out.append(t("\nDemande transmise aux autres systèmes qui vous connaissent :\n", "\nRequest passed on to the other systems that know you:\n"));
			for (final String system : pPlan.systems)
				out.append("  - ").append(system).append('\n');
		}
		return out.toString();
	}

	/** Snapshots of the domain's dataspace and below that hold the dataset: their values predate the erasure. */
	private static int snapshotsHolding(final Adaptation pDataset)
	{
		int count = 0;
		final List<AdaptationHome> todo = new ArrayList<>();
		todo.add(pDataset.getHome());
		final Set<AdaptationHome> seen = new HashSet<>();
		while (!todo.isEmpty())
		{
			final AdaptationHome current = todo.remove(todo.size() - 1);
			if (!seen.add(current))
				continue;
			if (current.isVersion() && current.findAdaptationOrNull(pDataset.getAdaptationName()) != null)
				count++;
			todo.addAll(current.getBranchChildren());
			todo.addAll(current.getVersionChildren());
		}
		return count;
	}

	/** Closed branches below pHome, at any depth (a child branch hangs under a snapshot of its parent). */
	private static List<AdaptationHome> closedBranchesUnder(final AdaptationHome pHome)
	{
		final List<AdaptationHome> closed = new ArrayList<>();
		final List<AdaptationHome> todo = new ArrayList<>();
		todo.add(pHome);
		while (!todo.isEmpty())
		{
			final AdaptationHome current = todo.remove(todo.size() - 1);
			if (current.isBranch() && !current.isOpen())
				closed.add(current);
			todo.addAll(current.getBranchChildren());
			todo.addAll(current.getVersionChildren());
		}
		return closed;
	}

	private String closeAll(final List<AdaptationHome> pHomes)
	{
		final StringBuilder errors = new StringBuilder();
		for (final AdaptationHome home : pHomes)
			try
			{
				this.repository.closeHome(home, this.session);
			}
			catch (final Exception e)
			{
				errors.append(home.getKey().getName()).append(": ").append(e.getMessage()).append("; ");
			}
		return errors.toString();
	}

	private String heldLabels(final TableStep pStep)
	{
		final List<String> out = new ArrayList<>();
		for (final FieldStep field : pStep.fields)
			if (field.held)
				out.add(field.label);
		return String.join(", ", out);
	}

	private String fieldLabel(final SchemaNode pNode, final SchemaNode pRecordRoot)
	{
		final List<String> parts = new ArrayList<>();
		for (SchemaNode node = pNode; node != null && !node.equals(pRecordRoot); node = node.getParent())
			parts.add(0, node.getLabel(this.locale));
		return String.join(" › ", parts);
	}

	private String labels(final String pTable, final List<?> pKeys)
	{
		final List<String> out = new ArrayList<>();
		for (final Object key : pKeys)
		{
			final Adaptation row = byKey(pTable, String.valueOf(key));
			out.add(row == null ? String.valueOf(key) : Localized.text(row, "./label", this.locale));
		}
		return String.join(", ", out);
	}

	private Adaptation byKey(final String pTable, final String pKey)
	{
		return pKey == null ? null : this.privacy.getTable(Path.parse(pTable)).lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pKey));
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
		return "fr".equals(this.locale.getLanguage()) ? pFrench : pEnglish;
	}

	private String date(final Date pDate)
	{
		return new SimpleDateFormat("fr".equals(this.locale.getLanguage()) ? "dd/MM/yyyy" : "yyyy-MM-dd").format(pDate);
	}

	private static String join(final String pSeparator, final String... pParts)
	{
		final List<String> out = new ArrayList<>();
		for (final String part : pParts)
			if (part != null && !part.isEmpty())
				out.add(part);
		return String.join(pSeparator, out);
	}

	private static String cut(final String pText, final int pMax)
	{
		return pText.length() <= pMax ? pText : pText.substring(0, pMax - 1) + "…";
	}

	private static String q(final String pValue)
	{
		return pValue.replace("'", "''");
	}

	/** The plan as a JSON-ready map (REST). */
	public static Map<String, Object> toMap(final Plan pPlan, final Outcome pOutcome)
	{
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("request", pPlan.requestId);
		out.put("subject", pPlan.subjectId);
		out.put("domain", pPlan.domainCode);
		out.put("blocked", pPlan.blocked());
		out.put("partial", pPlan.partial());
		out.put("holds", pPlan.holds);
		out.put("snapshots", pPlan.snapshots);
		final List<Object> tables = new ArrayList<>();
		for (final TableStep step : pPlan.tables)
		{
			final Map<String, Object> t = new LinkedHashMap<>();
			t.put("table", step.tablePath);
			t.put("action", step.action);
			t.put("historized", step.historized);
			t.put("records", step.recordKeys);
			final List<Object> fields = new ArrayList<>();
			for (final FieldStep field : step.fields)
			{
				final Map<String, Object> f = new HashMap<>();
				f.put("field", field.path.format());
				f.put("category", field.category);
				f.put("rule", field.rule);
				f.put("held", field.held);
				fields.add(f);
			}
			t.put("fields", fields);
			t.put("domain", step.domain);
			if (pOutcome != null && pOutcome.perTable.containsKey(step.key()))
			{
				t.put("recordsChanged", pOutcome.perTable.get(step.key())[0]);
				t.put("historyRows", pOutcome.perTable.get(step.key())[1]);
			}
			tables.add(t);
		}
		out.put("tables", tables);
		out.put("systems", pPlan.systems);
		if (pOutcome != null)
		{
			out.put("executed", true);
			out.put("decision", pOutcome.decision);
			out.put("reopened", pOutcome.reopened);
			out.put("closeErrors", pOutcome.closeErrors);
			out.put("millis", pOutcome.millis);
			out.put("answer", pOutcome.answer);
			if (pOutcome.orders != null)
				out.put("orders", pOutcome.orders.orders);
		}
		return out;
	}
}
