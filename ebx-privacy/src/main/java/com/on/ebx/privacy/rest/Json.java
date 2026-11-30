package com.on.ebx.privacy.rest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;

import jakarta.servlet.http.HttpServletResponse;

/** Minimal JSON writing (the module carries no JSON library): strings, numbers, booleans, maps and collections. */
public final class Json
{
	private Json()
	{
	}

	public static void answer(final HttpServletResponse pResponse, final int pStatus, final String pJson) throws IOException
	{
		pResponse.setStatus(pStatus);
		pResponse.setContentType("application/json");
		pResponse.setCharacterEncoding("UTF-8");
		pResponse.getOutputStream().write(pJson.getBytes(StandardCharsets.UTF_8));
	}

	public static String write(final Object pValue)
	{
		final StringBuilder out = new StringBuilder();
		write(out, pValue);
		return out.toString();
	}

	private static void write(final StringBuilder pOut, final Object pValue)
	{
		if (pValue == null)
			pOut.append("null");
		else if (pValue instanceof Number || pValue instanceof Boolean)
			pOut.append(pValue);
		else if (pValue instanceof Map)
		{
			pOut.append('{');
			boolean first = true;
			for (final Map.Entry<?, ?> entry : ((Map<?, ?>) pValue).entrySet())
			{
				if (!first)
					pOut.append(',');
				first = false;
				quote(pOut, String.valueOf(entry.getKey()));
				pOut.append(':');
				write(pOut, entry.getValue());
			}
			pOut.append('}');
		}
		else if (pValue instanceof Collection)
		{
			pOut.append('[');
			boolean first = true;
			for (final Object item : (Collection<?>) pValue)
			{
				if (!first)
					pOut.append(',');
				first = false;
				write(pOut, item);
			}
			pOut.append(']');
		}
		else
			quote(pOut, String.valueOf(pValue));
	}

	private static void quote(final StringBuilder pOut, final String pText)
	{
		pOut.append('"');
		for (final char c : pText.toCharArray())
		{
			if (c == '"' || c == '\\')
				pOut.append('\\').append(c);
			else if (c == '\n')
				pOut.append("\\n");
			else if (c < 0x20)
				pOut.append(' ');
			else
				pOut.append(c);
		}
		pOut.append('"');
	}
}
