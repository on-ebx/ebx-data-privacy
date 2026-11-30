package com.on.ebx.privacy;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import com.onwbp.adaptation.Adaptation;
import com.orchestranetworks.schema.Path;

/**
 * Texts in the reader's language. Reference and register texts are written in French in the field itself; a field
 * listed in tools/model/model.py TRANSLATED has an English twin '<field>En' (seeded by tools/seed/english.py), read
 * here whenever the locale is not French and the twin is filled. Enumeration codes (CONTROLLER, HIGH_RISK…) are shown
 * through {@link #code}: the model's enumerations carry no labels (the DMA of 6.3 does not let them be written outside
 * its own screen), so their French and English labels live here.
 */
public final class Localized
{
	private Localized()
	{
	}

	public static boolean french(final Locale pLocale)
	{
		return pLocale == null || "fr".equals(pLocale.getLanguage());
	}

	public static String t(final Locale pLocale, final String pFrench, final String pEnglish)
	{
		return french(pLocale) ? pFrench : pEnglish;
	}

	/** The value of pPath ("./name") in the reader's language: its English twin when there is one, else the field. */
	public static String text(final Adaptation pRecord, final String pPath, final Locale pLocale)
	{
		if (pRecord == null)
			return null;
		if (!french(pLocale) && pRecord.getSchemaNode().getNode(Path.parse(pPath + "En")) != null)
		{
			final String english = pRecord.getString(Path.parse(pPath + "En"));
			if (english != null && !english.isEmpty())
				return english;
		}
		return pRecord.getString(Path.parse(pPath));
	}

	/** The label of an enumeration code; pField ("controllerRole") picks a label proper to one field when there is one. */
	public static String code(final String pField, final Object pCode, final Locale pLocale)
	{
		if (pCode == null)
			return null;
		final String code = String.valueOf(pCode);
		String[] labels = CODES.get(pField + "." + code);
		if (labels == null)
			labels = CODES.get(code);
		return labels == null ? code : french(pLocale) ? labels[0] : labels[1];
	}

	private static final Map<String, String[]> CODES = new HashMap<>();

	private static void put(final String pCode, final String pFrench, final String pEnglish)
	{
		CODES.put(pCode, new String[] { pFrench, pEnglish });
	}

	static
	{
		// rights and request types
		put("ACCESS", "Accès", "Access");
		put("RECTIFICATION", "Rectification", "Rectification");
		put("ERASURE", "Effacement", "Erasure");
		put("RESTRICTION", "Limitation", "Restriction");
		put("PORTABILITY", "Portabilité", "Portability");
		put("OBJECTION", "Opposition", "Objection");
		put("CONSENT_WITHDRAWAL", "Retrait du consentement", "Consent withdrawal");
		put("OPT_OUT_SALE", "Refus de la vente ou du partage", "Opt-out of sale or sharing");
		put("LIMIT_SENSITIVE", "Limitation des données sensibles", "Limit use of sensitive data");
		put("AUTOMATED_DECISION", "Décision automatisée", "Automated decision");
		// deadlines
		put("DAYS", "jours", "days");
		put("BUSINESS_DAYS", "jours ouvrés", "business days");
		put("MONTHS", "mois", "months");
		put("UNSPECIFIED", "non précisé", "unspecified");
		put("RECEIPT", "Réception", "Receipt");
		put("IDENTITY_VERIFIED", "Identité vérifiée", "Identity verified");
		put("LATEST_OF_RECEIPT_IDENTITY_FEE", "Le plus tardif : réception, identité, frais", "Latest of receipt, identity, fee");
		// risks and consent models
		put("ALWAYS", "Toujours", "Always");
		put("NEVER", "Jamais", "Never");
		put("NONE", "Aucun", "None");
		put("RISK", "Risque", "Risk");
		put("HIGH_RISK", "Risque élevé", "High risk");
		put("OPT_IN", "Accord préalable (opt-in)", "Opt-in");
		put("OPT_OUT", "Droit d'opposition (opt-out)", "Opt-out");
		// register
		put("CONTROLLER", "Responsable du traitement", "Controller");
		put("JOINT_CONTROLLER", "Responsable conjoint", "Joint controller");
		put("PROCESSOR", "Sous-traitant", "Processor");
		put("DRAFT", "Brouillon", "Draft");
		put("RETIRED", "Retirée", "Retired");
		put("END_OF_RELATION", "Fin de la relation", "End of the relation");
		put("LAST_CONTACT", "Dernier contact", "Last contact");
		put("COLLECTION", "Collecte", "Collection");
		put("END_OF_CONTRACT", "Fin du contrat", "End of the contract");
		put("ANONYMIZE", "Anonymiser", "Anonymise");
		put("DELETE", "Supprimer", "Delete");
		put("KAFKA", "Kafka", "Kafka");
		put("REST", "REST", "REST");
		put("MANUAL", "Manuel", "Manual");
		// personal data fields
		put("EMPTY", "Vider", "Empty");
		put("MASK", "Masquer", "Mask");
		put("YEAR_ONLY", "Garder l'année", "Year only");
		put("FIXED", "Valeur fixe", "Fixed value");
		put("UNIQUE_TOKEN", "Jeton unique", "Unique token");
		put("KEEP", "Conserver", "Keep");
		put("LAST_NAME", "Nom", "Last name");
		put("FIRST_NAME", "Prénom", "First name");
		put("FULL_NAME", "Nom complet", "Full name");
		put("EMAIL", "E-mail", "E-mail");
		put("PHONE", "Téléphone", "Phone");
		put("BIRTH_DATE", "Date de naissance", "Birth date");
		put("CUSTOMER_ID", "Numéro client", "Customer number");
		put("COUNTRY", "Pays", "Country");
		put("PROPOSED", "Proposé", "Proposed");
		put("VALIDATED", "Validé", "Validated");
		put("UNCLASSIFIED", "Non classé", "Unclassified");
		// persons, presences, references
		put("ACTIVE", "Actif", "Active");
		put("RESTRICTED", "Limité", "Restricted");
		put("PARTIALLY_ANONYMIZED", "Partiellement anonymisé", "Partially anonymised");
		put("ANONYMIZED", "Anonymisé", "Anonymised");
		put("ERASED", "Effacé", "Erased");
		put("CERTAIN", "Certain", "Certain");
		put("CONFIRMED", "Confirmé", "Confirmed");
		put("PROBABLE", "Probable", "Probable");
		put("WEAK", "Faible", "Weak");
		put("AVAILABLE", "Disponible", "Available");
		put("DELETED", "Supprimé", "Deleted");
		put("UNREACHABLE", "Injoignable", "Unreachable");
		// consents
		put("GRANTED", "Donné", "Granted");
		put("REFUSED", "Refusé", "Refused");
		put("WITHDRAWN", "Retiré", "Withdrawn");
		put("SUPERSEDED", "Remplacé", "Superseded");
		// requests
		put("RECEIVED", "Reçue", "Received");
		put("IDENTITY_PENDING", "Identité en attente", "Identity pending");
		put("IN_PROGRESS", "En cours", "In progress");
		put("EXTENDED", "Prolongée", "Extended");
		put("ANSWERED", "Répondue", "Answered");
		put("CLOSED", "Close", "Closed");
		put("REJECTED", "Rejetée", "Rejected");
		put("FULL", "Complète", "Full");
		put("PARTIAL", "Partielle", "Partial");
		put("decision.REFUSED", "Refusée", "Refused");
		put("PENDING", "En attente", "Pending");
		put("AUTO", "Automatique", "Automatic");
		put("NOT_FOUND", "Introuvable", "Not found");
		put("AMBIGUOUS", "Ambiguë", "Ambiguous");
		// identity checks
		put("EMAIL_CODE", "Code par e-mail", "E-mail code");
		put("TO_SEND", "À envoyer", "To send");
		put("SENT", "Envoyé", "Sent");
		put("VERIFIED", "Vérifié", "Verified");
		put("EXPIRED", "Expiré", "Expired");
		put("LOCKED", "Bloqué", "Locked");
		put("FAILED", "Échec", "Failed");
		// executions
		put("EXPORT", "Exporter", "Export");
		put("RECTIFY", "Rectifier", "Rectify");
		put("RESTRICT", "Limiter", "Restrict");
		put("NONE_LEGAL_HOLD", "Rien (gel légal)", "None (legal hold)");
		put("DONE", "Fait", "Done");
		put("BLOCKED_BY_HOLD", "Bloqué par un gel", "Blocked by a hold");
		// legal holds
		put("AML_KYC", "LCB-FT (KYC)", "AML/CFT (KYC)");
		put("LITIGATION", "Contentieux", "Litigation");
		put("TAX", "Fiscal", "Tax");
		put("ACCOUNTING", "Comptable", "Accounting");
		put("ENDED", "Terminé", "Ended");
		put("RELEASED", "Levé", "Released");
		put("ALL_DOMAINS", "Tous les domaines", "All domains");
		put("ORIGIN_DOMAIN", "Domaine d'origine", "Origin domain");
		// breaches
		put("CONFIDENTIALITY", "Confidentialité", "Confidentiality");
		put("INTEGRITY", "Intégrité", "Integrity");
		put("AVAILABILITY", "Disponibilité", "Availability");
		put("INITIAL", "Initiale", "Initial");
		put("SUPPLEMENTARY", "Complémentaire", "Supplementary");
		put("FINAL", "Finale", "Final");
		put("TO_NOTIFY", "À notifier", "To notify");
		put("NOTIFIED", "Notifiée", "Notified");
		put("NOTIFIED_LATE", "Notifiée en retard", "Notified late");
		put("OVERDUE", "En retard", "Overdue");
		put("NOT_REQUIRED", "Non requise", "Not required");
	}
}
