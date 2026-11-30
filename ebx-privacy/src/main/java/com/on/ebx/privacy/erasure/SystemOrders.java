package com.on.ebx.privacy.erasure;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.on.ebx.privacy.Localized;
import com.fasterxml.jackson.databind.JsonNode;
import com.on.ebx.privacy.contract.Connectors;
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
import com.orchestranetworks.service.ValueContextForUpdate;

/**
 * The erasure orders to the systems outside EBX (lot 6). The erasure writes one RequestExecution per SystemReference of
 * the person (status TO_SEND); {@link #dispatch} hands each one to its system as the register says (ExternalSystem):
 * <ul>
 * <li>KAFKA: the system's Connectors flow (an outbound mapping of /root/RequestExecution) is run on that row, the order
 * lands on the system's topic; the system answers on an acknowledgement topic, read by the flow {@value #ACK_FLOW}
 * ({@link #importAcknowledgements});</li>
 * <li>REST: the system is told by its own means and reports through the contract ({@code erasure.acknowledge});</li>
 * <li>MANUAL: a person of the owning team does it and sets the execution to DONE in EBX.</li>
 * </ul>
 * A system the register does not know keeps its order TO_SEND, with the reason. When an execution becomes DONE, the data
 * model's trigger marks the SystemReference ANONYMIZED or DELETED: the same for every channel, the UI included.
 */
public final class SystemOrders
{
	public static final String ACK_FLOW = System.getProperty("ebx.privacy.ackFlow", "Privacy: erasure acknowledgements <- Kafka");

	/** What one pass did, per execution: its system, the status it ended with, a message. */
	public static final class Report
	{
		public final List<Map<String, Object>> orders = new ArrayList<>();
		public Map<String, Object> acknowledgements;

		public Map<String, Object> toMap()
		{
			final Map<String, Object> out = new LinkedHashMap<>();
			out.put("orders", this.orders);
			out.put("acknowledgements", this.acknowledgements);
			return out;
		}
	}

	private final Repository repository;
	private final Session session;
	private final Locale locale;
	private final Adaptation privacy;

	public SystemOrders(final Repository pRepository, final Session pSession, final Locale pLocale)
	{
		this.repository = pRepository;
		this.session = pSession;
		this.locale = pLocale == null ? Locale.FRENCH : pLocale;
		final AdaptationHome home = pRepository.lookupHome(HomeKey.forBranchName(DomainAnalyzer.PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(DomainAnalyzer.PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + DomainAnalyzer.PRIVACY_DATASPACE + "/" + DomainAnalyzer.PRIVACY_DATASET + " not found");
	}

	/**
	 * Sends the orders waiting (TO_SEND, and FAILED when {@code pRetryFailed}) of one request, or of every request when
	 * {@code pRequestId} is null.
	 */
	public Report dispatch(final String pRequestId, final boolean pRetryFailed)
	{
		final Report report = new Report();
		final String statuses = pRetryFailed ? "(./status='TO_SEND' or ./status='FAILED')" : "./status='TO_SEND'";
		final List<Adaptation> waiting = PersonFinder.select(table("/root/RequestExecution"),
			statuses + " and osd:is-not-null(./system)" + (pRequestId == null ? "" : " and ./request='" + pRequestId + "'"));
		for (final Adaptation execution : waiting)
			report.orders.add(send(execution));
		return report;
	}

	private Map<String, Object> send(final Adaptation pExecution)
	{
		final String id = String.valueOf(pExecution.get(Path.parse("./id")));
		final String code = pExecution.getString(Path.parse("./system"));
		final Adaptation system = table("/root/ExternalSystem").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(code));
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("execution", id);
		out.put("system", code);
		final String status;
		final String message;
		if (system == null || !Boolean.TRUE.equals(system.get(Path.parse("./active"))))
		{
			status = "TO_SEND";
			message = system == null
				? t("Système absent du registre des systèmes externes : à enregistrer, ou à transmettre à la main.",
					"System missing from the register of external systems: register it, or send the order by hand.")
				: t("Système désactivé dans le registre : ordre non envoyé.", "System deactivated in the register: order not sent.");
		}
		else
		{
			final String channel = system.getString(Path.parse("./channel"));
			final String owner = Localized.text(system, "./owner", this.locale);
			if ("KAFKA".equals(channel))
			{
				final String error = runOrderFlow(system.getString(Path.parse("./orderFlow")), id);
				status = error == null ? "SENT" : "FAILED";
				message = error == null ? t("Ordre publié, en attente de l'accusé du système.", "Order published, waiting for the system's acknowledgement.")
					: t("Envoi impossible : ", "Could not send: ") + error;
			}
			else if ("REST".equals(channel))
			{
				status = "SENT";
				message = t("En attente du compte rendu du système (opération erasure.acknowledge du contrat)",
					"Waiting for the system's report (contract operation erasure.acknowledge)") + (owner == null ? "" : " — " + owner);
			}
			else
			{
				status = "SENT";
				message = t("À faire à la main", "To be done by hand") + (owner == null ? "" : t(" par ", " by ") + owner)
					+ t(" : passer l'exécution à « Faite » une fois l'effacement fait.", ": set the execution to DONE once the erasure is done.");
			}
		}
		final Object attempts = pExecution.get(Path.parse("./attempts"));
		final int next = (attempts instanceof Number ? ((Number) attempts).intValue() : 0) + ("TO_SEND".equals(status) ? 0 : 1);
		write(pExecution, row -> {
			row.setValue(status, Path.parse("./status"));
			row.setValue(cut(message, 1000), Path.parse("./message"));
			row.setValue(Integer.valueOf(next), Path.parse("./attempts"));
			if (!"TO_SEND".equals(status))
				row.setValue(new Date(), Path.parse("./sentAt"));
		});
		out.put("status", status);
		out.put("message", message);
		return out;
	}

	/** Runs the order flow on one execution row; the error, or null when the order was published. */
	private String runOrderFlow(final String pFlow, final String pExecutionId)
	{
		if (pFlow == null)
			return t("aucun flux d'ordres dans le registre pour ce système", "no order flow in the register for this system");
		try
		{
			final JsonNode answer = Connectors.call(this.repository, "flows.run", Connectors.params().put("key", pFlow).put("recordKey", pExecutionId));
			if (answer == null)
				return t("ebx-connectors ne tourne pas sur cette instance", "ebx-connectors is not running on this instance");
			if (answer.has("error"))
				return answer.path("error").path("message").asText();
			final JsonNode result = answer.path("result");
			if (result.path("ok").asInt(0) > 0)
				return null;
			final JsonNode first = result.path("results").path(0);
			return first.path("errors").size() > 0 ? first.path("errors").toString() : first.path("message").asText(result.path("status").asText("not sent"));
		}
		catch (final Exception e)
		{
			return e.getClass().getSimpleName() + ": " + e.getMessage();
		}
	}

	/** Reads the acknowledgements waiting on the Kafka topic (the inbound feed {@value #ACK_FLOW}), as Connectors answers. */
	public Map<String, Object> importAcknowledgements()
	{
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("flow", ACK_FLOW);
		try
		{
			final JsonNode answer = Connectors.call(this.repository, "flows.run", Connectors.params().put("key", ACK_FLOW).put("max", 1000));
			if (answer == null)
				out.put("error", "ebx-connectors is not running on this instance");
			else if (answer.has("error"))
				out.put("error", answer.path("error").path("message").asText());
			else
			{
				final JsonNode result = answer.path("result");
				out.put("status", result.path("status").asText(null));
				out.put("read", result.path("count").asInt(0));
				out.put("updated", result.path("updated").asInt(result.path("counters").path("updated").asInt(0)));
				// an answer to an order that no longer exists (or an unknown id) is dropped, never created
				out.put("unknownOrders", result.path("rejected").asInt(0));
				out.put("errors", result.path("errors").asInt(0));
				out.put("runId", result.path("runId").asText(null));
			}
		}
		catch (final Exception e)
		{
			out.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
		}
		return out;
	}

	/** A system's report on one order (REST systems, or a person for a manual one): DONE or FAILED. */
	public Map<String, Object> acknowledge(final String pExecutionId, final String pStatus, final String pMessage, final Integer pRecordsTouched)
	{
		final Adaptation execution = table("/root/RequestExecution").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pExecutionId));
		if (execution == null || execution.getString(Path.parse("./system")) == null)
			throw new IllegalArgumentException("no order to an external system with id " + pExecutionId);
		if (!"DONE".equals(pStatus) && !"FAILED".equals(pStatus))
			throw new IllegalArgumentException("status must be DONE or FAILED");
		write(execution, row -> {
			row.setValue(pStatus, Path.parse("./status"));
			row.setValue(new Date(), Path.parse("./acknowledgedAt"));
			row.setValue(new Date(), Path.parse("./executedAt"));
			if (pMessage != null)
				row.setValue(cut(pMessage, 1000), Path.parse("./message"));
			if (pRecordsTouched != null)
				row.setValue(pRecordsTouched, Path.parse("./recordsTouched"));
		});
		return state(pExecutionId);
	}

	/** One execution as the contract answers it, with the SystemReference status the trigger left. */
	public Map<String, Object> state(final String pExecutionId)
	{
		final Adaptation e = table("/root/RequestExecution").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pExecutionId));
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("execution", pExecutionId);
		out.put("request", e.getString(Path.parse("./request")));
		out.put("system", e.getString(Path.parse("./system")));
		out.put("externalKey", e.getString(Path.parse("./externalKey")));
		out.put("action", e.getString(Path.parse("./action")));
		out.put("status", e.getString(Path.parse("./status")));
		out.put("attempts", e.get(Path.parse("./attempts")));
		out.put("message", e.getString(Path.parse("./message")));
		final String reference = e.getString(Path.parse("./systemReference"));
		final Adaptation ref = reference == null ? null : table("/root/SystemReference").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(reference));
		out.put("referenceStatus", ref == null ? null : ref.getString(Path.parse("./status")));
		return out;
	}

	/** The executions of a request that go to external systems, in their current state. */
	public List<Map<String, Object>> ofRequest(final String pRequestId)
	{
		final List<Map<String, Object>> out = new ArrayList<>();
		for (final Adaptation e : PersonFinder.select(table("/root/RequestExecution"), "./request='" + pRequestId + "' and osd:is-not-null(./system)"))
			out.add(state(String.valueOf(e.get(Path.parse("./id")))));
		return out;
	}

	private interface Change
	{
		void apply(ValueContextForUpdate pRow);
	}

	private void write(final Adaptation pRecord, final Change pChange)
	{
		final ProcedureResult result = ProgrammaticService.createForSession(this.session, this.privacy.getHome()).execute(pContext -> {
			// the caller was checked (the erasure service, the contract's roles); the register is written with all privileges
			pContext.setAllPrivileges(true);
			final ValueContextForUpdate row = pContext.getContext(pRecord.getAdaptationName());
			pChange.apply(row);
			pContext.doModifyContent(pRecord, row);
		});
		if (result.hasFailed())
			throw new IllegalStateException(String.valueOf(result.getException()));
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
}
