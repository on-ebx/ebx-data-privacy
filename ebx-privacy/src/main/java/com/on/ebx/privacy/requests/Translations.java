package com.on.ebx.privacy.requests;

import java.util.HashMap;
import java.util.Map;

/**
 * German and Portuguese texts of the access dossier, keyed by their English text (the dossier's own strings are written
 * French and English, {@code t(fr, en)}). A text missing here stays in English. The register's own data (purposes,
 * categories, field labels) stay in the language they were written in.
 */
public final class Translations
{
	private static final Map<String, String[]> TEXTS = new HashMap<>();

	private static void add(final String pEnglish, final String pGerman, final String pPortuguese)
	{
		TEXTS.put(pEnglish, new String[] { pGerman, pPortuguese });
	}

	static
	{
		add("The request names no person.", "Die Anfrage nennt keine Person.", "O pedido não identifica nenhuma pessoa.");
		add("Unknown person: ", "Unbekannte Person: ", "Pessoa desconhecida: ");
		add("Your request", "Ihre Anfrage", "O seu pedido");
		add("Reference", "Referenz", "Referência");
		add("Received on", "Eingegangen am", "Recebido em");
		add("Regulations", "Anwendbare Gesetze", "Regulamentos");
		add("Person", "Person", "Pessoa");
		add("Country of residence", "Wohnsitzland", "País de residência");
		add("Why we process them", "Warum wir sie bearbeiten", "Por que os tratamos");
		add("Who receives them", "Wer sie erhält", "Quem os recebe");
		add("The data we hold about you", "Die Daten, die wir über Sie besitzen", "Os dados que mantemos sobre você");
		add("Values read when this file was put together.", "Werte zum Zeitpunkt der Erstellung dieses Dossiers.", "Valores lidos no momento da elaboração deste dossiê.");
		add("Result", "Ergebnis", "Resultado");
		add("Having searched our systems, we hold no data about you.", "Nach Prüfung unserer Systeme besitzen wir keine Daten über Sie.",
			"Após pesquisa em nossos sistemas, não mantemos nenhum dado sobre você.");
		add("Note", "Hinweis", "Observação");
		add("Unknown domain.", "Unbekannter Bereich.", "Domínio desconhecido.");
		add("The domain cannot be reached: complete by hand.", "Der Bereich ist nicht erreichbar: von Hand ergänzen.", "O domínio não está acessível: completar manualmente.");
		add("No data found for this person.", "Keine Daten zu dieser Person gefunden.", "Nenhum dado encontrado para esta pessoa.");
		add(" months", " Monate", " meses");
		add("legal basis: ", "Rechtsgrundlage: ", "base legal: ");
		add("kept: ", "Aufbewahrung: ", "conservação: ");
		add("Data categories", "Datenkategorien", "Categorias de dados");
		add("Recipients", "Empfänger", "Destinatários");
		add("no external recipient registered", "kein externer Empfänger erfasst", "nenhum destinatário externo registrado");
		add("Your consents", "Ihre Einwilligungen", "Os seus consentimentos");
		add("given on ", "erteilt am ", "dado em ");
		add("withdrawn on ", "widerrufen am ", "retirado em ");
		add("Consents", "Einwilligungen", "Consentimentos");
		add("no consent recorded", "keine Einwilligung erfasst", "nenhum consentimento registrado");
		add("The systems that know you", "Die Systeme, die Sie kennen", "Os sistemas que o conhecem");
		add("Systems", "Systeme", "Sistemas");
		add("no reference registered outside this repository", "keine Referenz ausserhalb dieses Verzeichnisses erfasst",
			"nenhuma referência registrada fora deste repositório");
		add("Your rights and remedies", "Ihre Rechte und Rechtsbehelfe", "Os seus direitos e recursos");
		add("You may ask for your data to be rectified or erased, restrict or object to its processing, and lodge a complaint with the supervisory authority.",
			"Sie können die Berichtigung oder Löschung Ihrer Daten verlangen, ihre Bearbeitung einschränken lassen oder ihr widersprechen "
				+ "und bei der Aufsichtsbehörde Beschwerde einreichen.",
			"Você pode solicitar a correção ou a eliminação dos seus dados, limitar ou opor-se ao seu tratamento e apresentar uma "
				+ "reclamação à autoridade de proteção de dados.");
		add("Regulation", "Gesetz", "Regulamento");
		add("Supervisory authority", "Aufsichtsbehörde", "Autoridade de controle");
		add(" after the end of the relation", " nach Ende der Geschäftsbeziehung", " após o fim da relação");
		add(" after the last contact", " nach dem letzten Kontakt", " após o último contato");
		add(" after collection", " nach der Erhebung", " após a coleta");
		add(" after the end of the contract", " nach Vertragsende", " após o fim do contrato");
		add("data present", "Daten vorhanden", "dados presentes");
		add("processing restricted", "Bearbeitung eingeschränkt", "tratamento limitado");
		add("anonymized", "anonymisiert", "anonimizado");
		add("deleted", "gelöscht", "eliminado");
		add("system unreachable", "System nicht erreichbar", "sistema inacessível");
		add("given", "erteilt", "dado");
		add("refused", "verweigert", "recusado");
		add("withdrawn", "widerrufen", "retirado");
		add("superseded", "ersetzt", "substituído");
		add("within the same legal area", "innerhalb desselben Rechtsraums", "dentro do mesmo espaço jurídico");
		add("adequacy decision", "Angemessenheitsentscheid", "decisão de adequação");
		add("Transfer safeguards", "Garantien für die Übermittlung", "Garantias da transferência");
		add("no safeguard registered: this transfer is being reviewed", "keine Garantie erfasst: diese Übermittlung wird geprüft",
			"nenhuma garantia registrada: esta transferência está em análise");
	}

	private Translations()
	{
	}

	/** The text in German ("de") or Portuguese ("pt"); the English text when there is none. */
	static String of(final String pEnglish, final String pLanguage)
	{
		final String[] texts = TEXTS.get(pEnglish);
		if (texts == null)
			return pEnglish;
		return "de".equals(pLanguage) ? texts[0] : "pt".equals(pLanguage) ? texts[1] : pEnglish;
	}

	/** The language of a country's residents for the answer: only where it differs from the instance's default. */
	public static String ofCountry(final String pCountry)
	{
		if (pCountry == null)
			return null;
		switch (pCountry)
		{
		case "DE":
		case "AT":
		case "CH":
		case "LI":
			return "de";
		case "BR":
		case "PT":
		case "AO":
		case "MZ":
			return "pt";
		case "FR":
		case "BE":
		case "LU":
		case "MC":
			return "fr";
		default:
			return pCountry.startsWith("CA-QC") ? "fr" : "en";
		}
	}
}
