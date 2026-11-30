package com.on.ebx.privacy.identity;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.KeySpec;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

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
import com.orchestranetworks.service.ProcedureContext;
import com.orchestranetworks.service.ProcedureResult;
import com.orchestranetworks.service.ProgrammaticService;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.service.ValueContextForUpdate;

/**
 * Checks that the person behind a request is the person on file before anything is disclosed or erased: a one-time
 * code is sent to the e-mail address held in the person's own domain record (never to the address given with the
 * request), and the request counts as verified once the code comes back.
 *
 * <p>The code is sent by the Connectors flow {@value #FLOW} (an outbound mapping of /root/IdentityCheck, on the topic
 * the mailing system reads). The row holds the code and the address only until the flow has published them; then
 * only a salted PBKDF2 hash remains, hidden from every role. A code lives {@link #TTL_MINUTES} minutes, allows
 * {@link #MAX_ATTEMPTS} wrong tries, and a request gets at most {@link #MAX_CHECKS} codes.</p>
 *
 * <p>{@link #requireVerified} is the gate: the access dossier is not saved into the answer and an erasure is not
 * carried out while the request's identity is not verified (a channel that verified the person itself says so at
 * intake; the office may confirm another proof, {@link #confirm}). Requests that disclose and change nothing
 * (withdrawing a consent, opting out of sale, limiting sensitive data) and requests that name nobody are exempt.</p>
 */
public final class IdentityChecks
{
	public static final String FLOW = System.getProperty("ebx.privacy.identityFlow", "Privacy: identity codes -> Kafka");
	public static final int TTL_MINUTES = Integer.getInteger("ebx.privacy.identity.codeMinutes", 30);
	public static final int MAX_ATTEMPTS = 5;
	public static final int MAX_CHECKS = 5;
	/** Request types that disclose nothing and erase nothing: no proof of identity is asked. */
	public static final Set<String> EXEMPT = new HashSet<>(Arrays.asList("CONSENT_WITHDRAWAL", "OPT_OUT_SALE", "LIMIT_SENSITIVE"));

	private static final SecureRandom RANDOM = new SecureRandom();
	private static final int ITERATIONS = 120_000;

	/** The request may not go on: its identity is not verified. */
	public static final class NotVerified extends IllegalStateException
	{
		private static final long serialVersionUID = 1L;

		NotVerified(final String pMessage)
		{
			super(pMessage);
		}
	}

	private final Repository repository;
	private final Session session;
	private final Locale locale;
	private final Adaptation privacy;

	public IdentityChecks(final Repository pRepository, final Session pSession, final Locale pLocale)
	{
		this.repository = pRepository;
		this.session = pSession;
		this.locale = pLocale == null ? Locale.FRENCH : pLocale;
		final AdaptationHome home = pRepository.lookupHome(HomeKey.forBranchName(DomainAnalyzer.PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(DomainAnalyzer.PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + DomainAnalyzer.PRIVACY_DATASPACE + "/" + DomainAnalyzer.PRIVACY_DATASET + " not found");
	}

	/** Refuses (NotVerified) a request whose identity must be, and is not yet, verified. */
	public static void requireVerified(final Adaptation pRequest, final Locale pLocale)
	{
		if (!needsVerification(pRequest))
			return;
		final boolean french = pLocale == null || "fr".equals(pLocale.getLanguage());
		throw new NotVerified(french
			? "Identité du demandeur non vérifiée : envoyez-lui un code (contrat identity.challenge) ou confirmez une autre preuve (identity.confirm) avant de répondre."
			: "The requester's identity is not verified: send them a code (contract identity.challenge) or confirm another proof (identity.confirm) before answering.");
	}

	/** Whether the request still waits for a proof of identity. */
	public static boolean needsVerification(final Adaptation pRequest)
	{
		return pRequest.get(Path.parse("./identityVerifiedAt")) == null && pRequest.getString(Path.parse("./subject")) != null
			&& !EXEMPT.contains(pRequest.getString(Path.parse("./requestType")));
	}

	// ---------------------------------------------------------------- challenge

	/** Sends a new code to the person's address on file; the older codes of the request stop working. */
	public Map<String, Object> challenge(final String pRequestId)
	{
		final Adaptation request = request(pRequestId);
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("request", pRequestId);
		if (!needsVerification(request))
		{
			out.put("status", request.get(Path.parse("./identityVerifiedAt")) != null ? "ALREADY_VERIFIED" : "NOT_REQUIRED");
			return out;
		}
		final List<Adaptation> earlier = checks(pRequestId);
		if (earlier.size() >= MAX_CHECKS)
			throw new IllegalArgumentException(t("Trop de codes envoyés pour cette demande (" + MAX_CHECKS + ") : vérification à faire par le service.",
				"Too many codes sent for this request (" + MAX_CHECKS + "): the office must check the identity."));
		final String[] address = addressOnFile(request.getString(Path.parse("./subject")));
		if (address == null)
			throw new IllegalArgumentException(t("Aucune adresse e-mail connue pour cette personne : vérification à faire par une autre preuve (identity.confirm).",
				"No e-mail address on file for this person: verify with another proof (identity.confirm)."));

		final String code = String.format("%06d", RANDOM.nextInt(1_000_000));
		final String salt = hex(bytes(16));
		final Date now = new Date();
		final Date expires = new Date(now.getTime() + TTL_MINUTES * 60_000L);
		final String masked = mask(address[1]);
		final String language = language(request);
		final AdaptationTable table = table("/root/IdentityCheck");
		final String[] id = new String[1];
		write(pContext -> {
			for (final Adaptation old : earlier)
				if ("SENT".equals(old.getString(Path.parse("./status"))) || "TO_SEND".equals(old.getString(Path.parse("./status"))))
				{
					final ValueContextForUpdate values = pContext.getContext(old.getAdaptationName());
					values.setValue("EXPIRED", Path.parse("./status"));
					values.setValue(null, Path.parse("./code"));
					values.setValue(null, Path.parse("./recipient"));
					values.setValue(t("Remplacé par un nouveau code.", "Replaced by a new code."), Path.parse("./message"));
					pContext.doModifyContent(old, values);
				}
			final ValueContextForUpdate row = pContext.getContextForNewOccurrence(table);
			row.setValue(pRequestId, Path.parse("./request"));
			row.setValue("EMAIL_CODE", Path.parse("./method"));
			row.setValue("TO_SEND", Path.parse("./status"));
			row.setValue(masked, Path.parse("./sentToMasked"));
			row.setValue(address[0], Path.parse("./domain"));
			row.setValue(address[1], Path.parse("./recipient"));
			row.setValue(code, Path.parse("./code"));
			row.setValue(hash(code, salt), Path.parse("./codeHash"));
			row.setValue(salt, Path.parse("./salt"));
			row.setValue(language, Path.parse("./language"));
			row.setValue(now, Path.parse("./createdAt"));
			row.setValue(expires, Path.parse("./expiresAt"));
			row.setValue(Integer.valueOf(0), Path.parse("./attempts"));
			id[0] = String.valueOf(pContext.doCreateOccurrence(row, table).get(Path.parse("./id")));
			final String status = request.getString(Path.parse("./status"));
			if (status == null || "RECEIVED".equals(status))
			{
				final ValueContextForUpdate values = pContext.getContext(request.getAdaptationName());
				values.setValue("IDENTITY_PENDING", Path.parse("./status"));
				pContext.doModifyContent(request, values);
			}
		});

		// publish, then forget the code and the address whatever happened: only the hash stays
		final String error = publish(id[0]);
		final Adaptation created = table.lookupAdaptationByPrimaryKey(PrimaryKey.parseString(id[0]));
		write(pContext -> {
			final ValueContextForUpdate values = pContext.getContext(created.getAdaptationName());
			values.setValue(null, Path.parse("./code"));
			values.setValue(null, Path.parse("./recipient"));
			values.setValue(error == null ? "SENT" : "FAILED", Path.parse("./status"));
			if (error == null)
				values.setValue(new Date(), Path.parse("./sentAt"));
			else
				values.setValue(cut(error, 500), Path.parse("./message"));
			pContext.doModifyContent(created, values);
		});
		out.put("check", id[0]);
		out.put("status", error == null ? "SENT" : "FAILED");
		out.put("sentTo", masked);
		out.put("expiresAt", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(expires));
		if (error != null)
			out.put("error", error);
		return out;
	}

	private String publish(final String pCheckId)
	{
		try
		{
			final JsonNode answer = Connectors.call(this.repository, "flows.run", Connectors.params().put("key", FLOW).put("recordKey", pCheckId));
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

	// ---------------------------------------------------------------- verify

	/** Checks the code the person typed; on success the request is verified. */
	public Map<String, Object> verify(final String pRequestId, final String pCode)
	{
		final Adaptation request = request(pRequestId);
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("request", pRequestId);
		if (request.get(Path.parse("./identityVerifiedAt")) != null)
		{
			out.put("verified", true);
			out.put("status", "ALREADY_VERIFIED");
			return out;
		}
		Adaptation current = null;
		for (final Adaptation check : checks(pRequestId))
			if ("SENT".equals(check.getString(Path.parse("./status"))))
				current = check;
		if (current == null)
		{
			out.put("verified", false);
			out.put("status", "NO_CODE");
			return out;
		}
		final Adaptation check = current;
		final Date now = new Date();
		final int attempts = check.get(Path.parse("./attempts")) == null ? 0 : ((Number) check.get(Path.parse("./attempts"))).intValue();
		final boolean expired = check.getDate(Path.parse("./expiresAt")) == null || now.after(check.getDate(Path.parse("./expiresAt")));
		final String given = pCode == null ? "" : pCode.replaceAll("\\s", "");
		final boolean right = !expired && given.matches("\\d{6}")
			&& MessageDigest.isEqual(hash(given, check.getString(Path.parse("./salt"))).getBytes(), check.getString(Path.parse("./codeHash")).getBytes());
		final String status = right ? "VERIFIED" : expired ? "EXPIRED" : attempts + 1 >= MAX_ATTEMPTS ? "LOCKED" : "SENT";
		write(pContext -> {
			final ValueContextForUpdate values = pContext.getContext(check.getAdaptationName());
			values.setValue(status, Path.parse("./status"));
			if (right)
				values.setValue(now, Path.parse("./verifiedAt"));
			else if (!expired)
				values.setValue(Integer.valueOf(attempts + 1), Path.parse("./attempts"));
			if (!"SENT".equals(status))
				values.setValue(null, Path.parse("./codeHash"));
			pContext.doModifyContent(check, values);
			if (right)
			{
				final ValueContextForUpdate req = pContext.getContext(request.getAdaptationName());
				req.setValue(now, Path.parse("./identityVerifiedAt"));
				req.setValue(cut(t("Code envoyé par e-mail à ", "Code sent by e-mail to ") + check.getString(Path.parse("./sentToMasked"))
					+ t(" (adresse du domaine ", " (address on file in ") + check.getString(Path.parse("./domain")) + t("), contrôle ", "), check ")
					+ check.get(Path.parse("./id")), 300), Path.parse("./identityVerifiedHow"));
				if ("IDENTITY_PENDING".equals(request.getString(Path.parse("./status"))))
					req.setValue("IN_PROGRESS", Path.parse("./status"));
				pContext.doModifyContent(request, req);
			}
		});
		out.put("verified", right);
		out.put("status", status);
		if (!right && "SENT".equals(status))
			out.put("attemptsLeft", MAX_ATTEMPTS - attempts - 1);
		return out;
	}

	// ---------------------------------------------------------------- confirm

	/** The office (or the agent who saw a document) confirms the identity by another proof; who and how are kept. */
	public Map<String, Object> confirm(final String pRequestId, final String pHow)
	{
		if (pHow == null || pHow.trim().length() < 5)
			throw new IllegalArgumentException(t("Dites comment l'identité a été vérifiée (pièce, rendez-vous…).",
				"Say how the identity was verified (document, appointment…)."));
		final Adaptation request = request(pRequestId);
		final Date now = new Date();
		final String who = this.session.getUserReference() == null ? "?" : this.session.getUserReference().getUserId();
		write(pContext -> {
			final ValueContextForUpdate values = pContext.getContext(request.getAdaptationName());
			values.setValue(now, Path.parse("./identityVerifiedAt"));
			values.setValue(cut(who + " : " + pHow.trim(), 300), Path.parse("./identityVerifiedHow"));
			if ("IDENTITY_PENDING".equals(request.getString(Path.parse("./status"))))
				values.setValue("IN_PROGRESS", Path.parse("./status"));
			pContext.doModifyContent(request, values);
		});
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("request", pRequestId);
		out.put("verified", true);
		out.put("verifiedAt", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(now));
		return out;
	}

	// ---------------------------------------------------------------- helpers

	/** {domain, address} of the person's first domain record that holds an e-mail address; null when none does. */
	private String[] addressOnFile(final String pSubjectId)
	{
		final PersonFinder finder = new PersonFinder(this.repository, this.privacy, this.locale, this.session);
		for (final Adaptation presence : PersonFinder.select(table("/root/SubjectPresence"), "./subject='" + pSubjectId.replace("'", "''") + "'"))
		{
			final String domain = presence.getString(Path.parse("./domain"));
			final Map<PersonFinder.Role, String> values = finder.valuesOf(domain, presence.getString(Path.parse("./recordKey")));
			final String email = values == null ? null : values.get(PersonFinder.Role.EMAIL);
			if (email != null && email.contains("@"))
				return new String[] { domain, email.split(", ")[0].trim() };
		}
		return null;
	}

	/** As the access dossier: the request's language, else the person's, else their country's. */
	private String language(final Adaptation pRequest)
	{
		String language = pRequest.getString(Path.parse("./language"));
		final String subjectId = pRequest.getString(Path.parse("./subject"));
		final Adaptation subject = subjectId == null ? null : table("/root/DataSubject").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(subjectId));
		if (language == null && subject != null)
			language = subject.getString(Path.parse("./language"));
		if (language == null)
			language = com.on.ebx.privacy.requests.Translations.ofCountry(subject != null ? subject.getString(Path.parse("./residenceCountry"))
				: pRequest.getString(Path.parse("./requesterCountry")));
		return language != null ? language : this.locale.getLanguage();
	}

	private List<Adaptation> checks(final String pRequestId)
	{
		return PersonFinder.select(table("/root/IdentityCheck"), "./request='" + pRequestId.replace("'", "''") + "'");
	}

	private Adaptation request(final String pId)
	{
		final Adaptation request = table("/root/DataSubjectRequest").lookupAdaptationByPrimaryKey(PrimaryKey.parseString(pId));
		if (request == null)
			throw new IllegalArgumentException("unknown request " + pId);
		return request;
	}

	/** "j***@example.com": enough for the person to recognise the address, not enough to learn it. */
	static String mask(final String pAddress)
	{
		final int at = pAddress.indexOf('@');
		return at <= 0 ? "***" : pAddress.charAt(0) + "***" + pAddress.substring(at);
	}

	static String hash(final String pCode, final String pSalt)
	{
		try
		{
			final KeySpec spec = new PBEKeySpec(pCode.toCharArray(), pSalt.getBytes("UTF-8"), ITERATIONS, 256);
			return hex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());
		}
		catch (final Exception e)
		{
			throw new IllegalStateException(e);
		}
	}

	private static byte[] bytes(final int pCount)
	{
		final byte[] out = new byte[pCount];
		RANDOM.nextBytes(out);
		return out;
	}

	private static String hex(final byte[] pBytes)
	{
		final StringBuilder out = new StringBuilder();
		for (final byte b : pBytes)
			out.append(String.format("%02x", b));
		return out.toString();
	}

	private interface Work
	{
		void run(ProcedureContext pContext) throws Exception;
	}

	private void write(final Work pWork)
	{
		final ProcedureResult result = ProgrammaticService.createForSession(this.session, this.privacy.getHome()).execute(pContext -> {
			// the caller was checked by the contract (PrivacyRoles); the secrets of the row are hidden from every role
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

	private String t(final String pFrench, final String pEnglish)
	{
		return "fr".equals(this.locale.getLanguage()) ? pFrench : pEnglish;
	}

	private static String cut(final String pText, final int pMax)
	{
		return pText == null || pText.length() <= pMax ? pText : pText.substring(0, pMax - 1) + "…";
	}
}
