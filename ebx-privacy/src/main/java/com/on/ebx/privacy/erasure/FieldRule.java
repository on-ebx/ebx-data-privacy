package com.on.ebx.privacy.erasure;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Date;
import java.util.List;

import com.orchestranetworks.schema.SchemaNode;

/**
 * What an anonymization rule (PersonalDataField.anonymizationRule) turns a value into. The same function serves the
 * current record and every history row, so both end in the same state. A unique token is derived from the person, the
 * field and the position of the value: two anonymized persons never share a value (no Match and Merge suspect pair
 * between them), and the same person always gets the same token (a re-run changes nothing).
 */
final class FieldRule
{
	static final String MASK = "***";

	private FieldRule()
	{
	}

	/** The anonymized value; {@code pFixed} is the literal of a FIXED rule. Never null for a mandatory field. */
	static Object apply(final String pRule, final SchemaNode pNode, final Object pValue, final String pSubjectId, final String pFixed)
	{
		if (pValue == null)
			return null;
		if (pValue instanceof Collection)
		{
			final List<Object> out = new ArrayList<>();
			int index = 0;
			for (final Object item : (Collection<?>) pValue)
			{
				final Object anonymized = one(pRule, pNode, item, pSubjectId + "#" + index++, pFixed, false);
				if (anonymized != null)
					out.add(anonymized);
			}
			return out;
		}
		return one(pRule, pNode, pValue, pSubjectId, pFixed, pNode.getMinOccurs() > 0);
	}

	private static Object one(final String pRule, final SchemaNode pNode, final Object pValue, final String pSeed, final String pFixed,
		final boolean pMandatory)
	{
		final boolean text = pValue instanceof String;
		switch (pRule == null ? "EMPTY" : pRule)
		{
		case "KEEP":
			return pValue;
		case "YEAR_ONLY":
			if (pValue instanceof Date)
			{
				final Calendar calendar = Calendar.getInstance();
				calendar.setTime((Date) pValue);
				final int year = calendar.get(Calendar.YEAR);
				calendar.clear();
				calendar.set(year, Calendar.JANUARY, 1);
				return calendar.getTime();
			}
			return text ? MASK : pMandatory ? pValue : null;
		case "FIXED":
			try
			{
				return pFixed == null ? null : pNode.parseXsString(pFixed);
			}
			catch (final Exception e)
			{
				return text ? MASK : null;
			}
		case "UNIQUE_TOKEN":
			if (!text)
				return pMandatory ? pValue : null;
			final String token = "anon-" + digest(pSeed + "|" + pNode.getPathInAdaptation().format());
			// an e-mail field keeps a valid e-mail; ".invalid" is reserved and never delivered (RFC 2606)
			return ((String) pValue).contains("@") ? token + "@anonymized.invalid" : token;
		case "MASK":
			return text ? MASK : pMandatory ? pValue : null;
		case "EMPTY":
		default:
			if (!pMandatory)
				return null;
			return text ? MASK : pValue;
		}
	}

	private static String digest(final String pText)
	{
		try
		{
			final byte[] hash = MessageDigest.getInstance("SHA-256").digest(pText.getBytes(StandardCharsets.UTF_8));
			final StringBuilder out = new StringBuilder();
			for (int i = 0; i < 6; i++)
				out.append(String.format("%02x", hash[i]));
			return out.toString();
		}
		catch (final NoSuchAlgorithmException e)
		{
			throw new IllegalStateException(e);
		}
	}
}
