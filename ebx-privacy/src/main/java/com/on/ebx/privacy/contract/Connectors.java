package com.on.ebx.privacy.contract;

import java.lang.management.ManagementFactory;

import javax.management.MBeanServer;
import javax.management.ObjectName;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.onwbp.adaptation.SessionImpl;
import com.orchestranetworks.instance.Repository;

/**
 * Calls ebx-connectors' in-JVM contract (MBean {@value #OBJECT_NAME}, JSON-RPC text, JDK types only: no class of
 * ebx-connectors is named). Runs as the system user, whom Connectors lets run its flows: the caller was checked by
 * this module before.
 */
public final class Connectors
{
	public static final String OBJECT_NAME = "com.on.ebx.connectors:type=Contract";

	private Connectors()
	{
	}

	/** The JSON-RPC answer (result or error); null when ebx-connectors is not running on this instance. */
	public static JsonNode call(final Repository pRepository, final String pMethod, final ObjectNode pParams) throws Exception
	{
		final MBeanServer server = ManagementFactory.getPlatformMBeanServer();
		final ObjectName name = new ObjectName(OBJECT_NAME);
		if (!server.isRegistered(name))
			return null;
		final ObjectNode request = Contract.JSON.createObjectNode();
		request.put("jsonrpc", "2.0").put("id", 1).put("method", pMethod);
		request.set("params", pParams);
		final Object session = SessionImpl.createSessionForSystem(pRepository);
		final String text = (String) server.invoke(name, "handle", new Object[] { session, Contract.JSON.writeValueAsString(request) },
			new String[] { "java.lang.Object", "java.lang.String" });
		return Contract.JSON.readTree(text);
	}

	public static ObjectNode params()
	{
		return Contract.JSON.createObjectNode();
	}
}
