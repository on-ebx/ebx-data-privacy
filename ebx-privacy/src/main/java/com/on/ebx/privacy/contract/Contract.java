package com.on.ebx.privacy.contract;

import java.lang.management.ManagementFactory;
import java.util.Locale;

import javax.management.MBeanServer;
import javax.management.ObjectName;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.service.LoggingCategory;
import com.orchestranetworks.service.Session;

/**
 * The contract of ebx-privacy for the business domains: register a person, record and check a consent, put and end a
 * legal hold, open a request — without writing the register's tables as data. Run by {@link ContractService}.
 * <p>
 * Two transports, the same JSON-RPC 2.0 text: the MBean {@value #OBJECT_NAME} of the platform MBean server for the Java
 * modules of the same JVM (the caller's EBX {@code Session} passed as an {@code Object}, as Connectors' own contract), and
 * {@code POST /ebx-privacy/rest/v1/contract} for EBX scripts and outside systems (HTTP Basic). Either way the caller must
 * hold PrivacyIntake, PrivacyOffice or be an administrator; the writes then run with all privileges.
 * <p>
 * {@code -Debx.privacy.contract=false} answers every call {@link ContractException.Type#DISABLED}.
 */
public final class Contract implements ContractMBean
{
	public static final String OBJECT_NAME = "com.on.ebx.privacy:type=Contract";
	public static final String NAME = "ebx-privacy.domains";
	public static final String VERSION = "1.9.0";
	public static final String ENABLED_PROPERTY = "ebx.privacy.contract";

	static final ObjectMapper JSON = new ObjectMapper();

	@Override
	public String getContractName()
	{
		return NAME;
	}

	@Override
	public String getContractVersion()
	{
		return VERSION;
	}

	@Override
	public String describe()
	{
		return write(catalog());
	}

	@Override
	public String handle(final Object pSession, final String pMessage)
	{
		// the caller's thread carries the caller's context class loader: run this module's code with its own
		final Thread thread = Thread.currentThread();
		final ClassLoader previous = thread.getContextClassLoader();
		thread.setContextClassLoader(Contract.class.getClassLoader());
		try
		{
			return write(respond(pSession, pMessage));
		}
		finally
		{
			thread.setContextClassLoader(previous);
		}
	}

	public static boolean enabled()
	{
		final String value = System.getProperty(ENABLED_PROPERTY);
		return value == null || !"false".equalsIgnoreCase(value.trim());
	}

	/** One request, answered as a JSON-RPC object; never throws. */
	public static ObjectNode respond(final Object pSession, final String pMessage)
	{
		JsonNode id = null;
		String method = null;
		try
		{
			if (!enabled())
				throw new ContractException(ContractException.Type.DISABLED, "the ebx-privacy contract is switched off on this instance (-D" + ENABLED_PROPERTY + "=false)");
			final JsonNode request;
			try
			{
				request = JSON.readTree(pMessage == null ? "" : pMessage);
			}
			catch (final Exception e)
			{
				throw new ContractException(ContractException.Type.INVALID_REQUEST, "the message is not JSON");
			}
			if (request == null || !request.isObject())
				throw new ContractException(ContractException.Type.INVALID_REQUEST, "the message must be one JSON-RPC request object");
			id = request.get("id");
			final JsonNode methodNode = request.get("method");
			if (methodNode == null || !methodNode.isTextual() || methodNode.asText().trim().isEmpty())
				throw new ContractException(ContractException.Type.INVALID_REQUEST, "the request has no method");
			method = methodNode.asText().trim();
			if ("contract.describe".equals(method))
				return result(id, catalog());
			if (!(pSession instanceof Session))
				throw new ContractException(ContractException.Type.SESSION_REQUIRED, "the first argument must be an EBX Session");
			final Session session = (Session) pSession;
			final Locale locale = session.getLocale() == null ? Locale.FRENCH : session.getLocale();
			final JsonNode params = request.get("params") == null || request.get("params").isNull() ? JSON.createObjectNode() : request.get("params");
			return result(id, new ContractService(Repository.getDefault(), session, locale).call(method, params));
		}
		catch (final ContractException e)
		{
			return error(id, e.getType(), e.getMessage(), method);
		}
		catch (final RuntimeException e)
		{
			LoggingCategory.getKernel().error("[ebx-privacy] contract operation " + method + " failed", e);
			return error(id, ContractException.Type.INTERNAL, "Internal error: " + e.getMessage(), method);
		}
	}

	/** The operations, for {@code contract.describe}. */
	static ObjectNode catalog()
	{
		final ObjectNode out = JSON.createObjectNode();
		out.put("contract", NAME);
		out.put("version", VERSION);
		out.put("transport", "MBean " + OBJECT_NAME + " handle(Session, String), or POST /ebx-privacy/rest/v1/contract (HTTP Basic)");
		out.put("rights", "PrivacyIntake, PrivacyOffice or administrator");
		out.put("person", "every operation on a person takes {\"subject\": id} or {\"domain\": code, \"recordKey\": key in that domain}");
		final ArrayNode ops = out.putArray("operations");
		op(ops, "contract.describe", "{}", "This description (no session needed).");
		op(ops, "subject.register", "{domain, recordKey, subject?, residenceCountry?, category?, lastContact?, language? (fr, en, de, pt…)}",
			"The person behind a record of a domain: the one already known for that record, else a new one; with subject, the record joins that person (since 1.3.0). Answers {subject, created}.");
		op(ops, "subject.resolve", "{domain, recordKey}", "The person of a record, or null; registers nothing.");
		op(ops, "subject.status", "{person}",
			"Status, restriction, end of relation, legal holds in force, current consent per purpose, open requests.");
		op(ops, "consent.record", "{person, purpose (id), status GRANTED|REFUSED|WITHDRAWN, consentText? (id) | textVersion?, channel?, proof?, at?, parentReference?}",
			"A new decision of the person on a purpose: the previous one is superseded (a grant then a refusal withdraws the grant). Answers {consent, status, changed, previous}.");
		op(ops, "consent.check", "{person, purpose (id) | purposes [ids]}",
			"May the domain process the person for that purpose now: consent when the purpose requires it, no refusal or withdrawal, the person not restricted nor erased. Answers {allowed, reason} per purpose.");
		op(ops, "consent.audience", "{domain, purpose (id), includeKeys? (default true)}",
			"Every record of the domain's person table for that purpose: allowed, or excluded with its reason (counts per reason). Since 1.1.0.");
		op(ops, "consent.publishAudience", "{domain, purpose (id), flow (label of a Connectors outbound mapping on the domain's person table), scope? (all), dryRun?}",
			"Runs that flow through Connectors on the allowed records only: the gate of a campaign or a marketing topic. Since 1.1.0.");
		op(ops, "erasure.acknowledge", "{execution (id of the order), status DONE|FAILED, message?, recordsTouched?}",
			"An external system's report on an erasure order (systems on channel REST, or a person for a manual one). Since 1.2.0.");
		op(ops, "erasure.sync", "{request?, retryFailed?}",
			"Sends the erasure orders waiting (of one request, or all), then reads the acknowledgements waiting on Kafka. Since 1.2.0.");
		op(ops, "erasure.orders", "{request}", "The orders of a request to the external systems, with their state. Since 1.2.0.");
		op(ops, "consent.optOutOfSale", "{person, signal? REQUEST|GPC, channel?, proof?}",
			"CCPA \"Do not sell or share\": a refusal on every purpose marked sale or sharing (a request, or the Global Privacy Control signal). Since 1.4.0.");
		op(ops, "consent.limitSensitive", "{person, channel?, proof?}",
			"CCPA \"Limit the use of my sensitive personal information\": a refusal on every purpose marked as using sensitive data. Since 1.8.0.");
		op(ops, "transfers.check", "{person}",
			"Every transfer abroad of the person's data, per applicable regulation that frames transfers: COVERED (territory, safeguard, adequacy) or GAP. Since 1.4.0.");
		op(ops, "transfers.gaps", "{domain}", "The uncovered (transfer, regulation) pairs of a domain, with the persons concerned. Since 1.4.0.");
		op(ops, "breach.plan", "{breach}", "Computes (or recomputes) the notification calendar of a breach from its scope (persons per country) and risk: "
			+ "per regulation, the authority, the deadline, whether it must be notified and whether the persons must be informed. PrivacyOffice. Since 1.5.0.");
		op(ops, "breach.calendar", "{breach}", "The calendar as stored, soonest deadline first, with the hours left. PrivacyOffice. Since 1.5.0.");
		op(ops, "breach.notified", "{notification, at?, reference?, lateReason?}",
			"The authority was notified; past the deadline the reasons of the delay are required (GDPR art. 33(1)). PrivacyOffice. Since 1.5.0.");
		op(ops, "breach.subjectsInformed", "{notification, at?}", "The persons were informed. PrivacyOffice. Since 1.5.0.");
		op(ops, "maintenance.run", "{steps? [orders, breaches, holds, retention], retentionMonths? (60)}",
			"What the scheduled task does, on demand: send the erasure orders and read the acknowledgements, mark overdue breach notifications, end the holds past their date "
			+ "(a follow-up erasure request for the persons they kept), purge the requester's identity from old closed requests. PrivacyOffice. Since 1.6.0.");
		op(ops, "reports.register", "{domain?}", "The record of processing activities (GDPR art. 30(1)), per activity. PrivacyOffice. Since 1.7.0.");
		op(ops, "reports.dashboard", "{}", "The privacy office's figures: requests (open, overdue, on time), breaches, consents, holds, orders, transfer gaps. PrivacyOffice. Since 1.7.0.");
		op(ops, "legalHold.put", "{person, reason AML_KYC|LITIGATION|TAX|ACCOUNTING, legalReference?, country?, categories? [codes], durationMonths?, startDate?, appliesTo? ALL_DOMAINS|ORIGIN_DOMAIN}",
			"Opens a hold (one per person, reason and origin domain). appliesTo ORIGIN_DOMAIN keeps the data of the calling domain only (since 1.3.0). Answers {hold, created}.");
		op(ops, "legalHold.end", "{person, relationEnd? (date, today by default)}",
			"The end of the relation: written on the person, and the holds of this domain that run for N months after it get their end date.");
		op(ops, "legalHold.release", "{hold}", "Lifts a hold now (RELEASED).");
		op(ops, "request.open", "{type, channel, identityVerified?, country?, person {lastName, firstName, email, phone, birthDate, customerId}, notes?}",
			"Opens a request as POST /rest/v1/requests does: created, identified, workflow launched.");
		op(ops, "identity.challenge", "{request}",
			"Sends a one-time code to the e-mail address held in the person's own domain record (never the one given with the request), "
			+ "by the Connectors flow 'Privacy: identity codes -> Kafka'. Answers {check, status SENT|FAILED|ALREADY_VERIFIED|NOT_REQUIRED, sentTo (masked), expiresAt}. "
			+ "30 minutes, 5 tries, 5 codes per request. PrivacyOffice, PrivacyAgent, PrivacyIntake. Since 1.9.0.");
		op(ops, "identity.verify", "{request, code}",
			"Checks the code the person typed: {verified, status VERIFIED|SENT|EXPIRED|LOCKED|NO_CODE, attemptsLeft?}. Once verified, the access "
			+ "dossier can be saved and the erasure carried out. Since 1.9.0.");
		op(ops, "identity.confirm", "{request, how}",
			"The identity was verified another way (document, appointment): who and how are kept on the request. PrivacyOffice, PrivacyAgent. Since 1.9.0.");
		final ObjectNode errors = out.putObject("errors");
		for (final ContractException.Type type : ContractException.Type.values())
			errors.put(type.name(), type.code());
		return out;
	}

	private static void op(final ArrayNode pOps, final String pName, final String pParams, final String pDoc)
	{
		final ObjectNode op = pOps.addObject();
		op.put("name", pName);
		op.put("params", pParams);
		op.put("description", pDoc);
	}

	private static ObjectNode result(final JsonNode pId, final JsonNode pResult)
	{
		final ObjectNode out = JSON.createObjectNode();
		out.put("jsonrpc", "2.0");
		out.set("id", pId == null ? NullNode.getInstance() : pId);
		out.set("result", pResult);
		return out;
	}

	private static ObjectNode error(final JsonNode pId, final ContractException.Type pType, final String pMessage, final String pOperation)
	{
		final ObjectNode out = JSON.createObjectNode();
		out.put("jsonrpc", "2.0");
		out.set("id", pId == null ? NullNode.getInstance() : pId);
		final ObjectNode error = out.putObject("error");
		error.put("code", pType.code());
		error.put("message", pMessage == null ? pType.name() : pMessage);
		final ObjectNode data = error.putObject("data");
		data.put("type", pType.name());
		if (pOperation != null)
			data.put("operation", pOperation);
		data.put("contract", NAME);
		data.put("version", VERSION);
		return out;
	}

	static String write(final JsonNode pNode)
	{
		try
		{
			return JSON.writeValueAsString(pNode);
		}
		catch (final Exception e)
		{
			return "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32603,\"message\":\"cannot write the answer\"}}";
		}
	}

	/** Registers the MBean, replacing a stale registration left by a previous load of this module. */
	public static void register()
	{
		try
		{
			final MBeanServer server = ManagementFactory.getPlatformMBeanServer();
			final ObjectName name = new ObjectName(OBJECT_NAME);
			if (server.isRegistered(name))
				server.unregisterMBean(name);
			server.registerMBean(new Contract(), name);
		}
		catch (final Exception e)
		{
			throw new IllegalStateException("Could not register " + OBJECT_NAME, e);
		}
	}

	/** Unregisters the MBean (a stale one would pin this stopped class loader); never throws. */
	public static void unregister()
	{
		try
		{
			final MBeanServer server = ManagementFactory.getPlatformMBeanServer();
			final ObjectName name = new ObjectName(OBJECT_NAME);
			if (server.isRegistered(name))
				server.unregisterMBean(name);
		}
		catch (final Exception e)
		{
			// nothing registered
		}
	}
}
