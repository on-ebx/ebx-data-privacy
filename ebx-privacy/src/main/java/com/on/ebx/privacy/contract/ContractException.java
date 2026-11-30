package com.on.ebx.privacy.contract;

/** A refusal of the contract, typed so that a caller can test {@code error.data.type}. */
public final class ContractException extends Exception
{
	private static final long serialVersionUID = 1L;

	/** The error types and their JSON-RPC codes. */
	public enum Type
	{
		INVALID_REQUEST(-32600), METHOD_NOT_FOUND(-32601), INVALID_PARAMS(-32602), INTERNAL(-32603), SESSION_REQUIRED(-32001), FORBIDDEN(-32003),
		NOT_FOUND(-32004), DISABLED(-32010);

		private final int code;

		Type(final int pCode)
		{
			this.code = pCode;
		}

		public int code()
		{
			return this.code;
		}
	}

	private final Type type;

	public ContractException(final Type pType, final String pMessage)
	{
		super(pMessage);
		this.type = pType;
	}

	public Type getType()
	{
		return this.type;
	}
}
