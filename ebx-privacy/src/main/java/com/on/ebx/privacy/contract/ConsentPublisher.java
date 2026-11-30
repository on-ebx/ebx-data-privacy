package com.on.ebx.privacy.contract;



import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.orchestranetworks.instance.Repository;

/**
 * Publishes a consent that has just changed through ebx-connectors, so that a withdrawal reaches the marketing systems at
 * once: the flow {@value #DEFAULT_FLOW} (an outbound mapping of /root/Consent, here to a Kafka topic) is run on that one
 * record through Connectors' in-JVM contract ({@code flows.run}). No class of ebx-connectors is named: an instance without
 * it, or without that flow, answers {@code published: false} with the reason, and the consent stays recorded.
 * {@code -Debx.privacy.consentFlow=} (empty) switches it off; another value names another flow.
 */
final class ConsentPublisher
{
	static final String DEFAULT_FLOW = "Privacy: consent decisions -> Kafka";

	private ConsentPublisher()
	{
	}

	static ObjectNode publish(final Repository pRepository, final String pConsentId)
	{
		final ObjectNode out = Contract.JSON.createObjectNode();
		final String flow = System.getProperty("ebx.privacy.consentFlow", DEFAULT_FLOW).trim();
		if (flow.isEmpty())
			return out.put("published", false).put("reason", "switched off (-Debx.privacy.consentFlow=)");
		out.put("flow", flow);
		try
		{
			final ObjectNode params = Contract.JSON.createObjectNode().put("key", flow).put("recordKey", pConsentId);
			final JsonNode answer = Connectors.call(pRepository, "flows.run", params);
			if (answer == null)
				return out.put("published", false).put("reason", "ebx-connectors is not running on this instance");
			if (answer.has("error"))
				return out.put("published", false).put("reason", answer.path("error").path("message").asText());
			final JsonNode result = answer.path("result");
			out.put("published", result.path("ok").asInt(0) > 0);
			out.put("status", result.path("status").asText(null));
			out.put("runId", result.path("runId").asText(null));
			final JsonNode first = result.path("results").path(0);
			if (!first.isMissingNode())
				out.put("message", first.path("message").asText(null));
			return out;
		}
		catch (final Exception e)
		{
			return out.put("published", false).put("reason", e.getClass().getSimpleName() + ": " + e.getMessage());
		}
	}
}
