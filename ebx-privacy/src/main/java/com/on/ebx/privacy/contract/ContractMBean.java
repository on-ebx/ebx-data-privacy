package com.on.ebx.privacy.contract;

/** Standard MBean interface of {@link Contract}: JDK types only, so that another web application can call it. */
public interface ContractMBean
{
	String getContractName();

	String getContractVersion();

	/** The operations, their parameters and their errors, as JSON. */
	String describe();

	/** One JSON-RPC 2.0 request as text, the caller's EBX Session as an Object; answers a JSON-RPC response, never throws. */
	String handle(Object pSession, String pMessage);
}
