package com.on.ebx.privacy.identification;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationTable;
import com.orchestranetworks.addon.mame.common.NotFoundException;
import com.orchestranetworks.addon.mame.common.util.metadata.MetadataHelper;
import com.orchestranetworks.addon.mame.model.SimulationResult;
import com.orchestranetworks.addon.mame.model.State;
import com.orchestranetworks.addon.mame.model.metadata.MatchingResultType;
import com.orchestranetworks.addon.mame.service.OperationsFactory;
import com.orchestranetworks.addon.mame.service.configuration.TableConfiguration;
import com.orchestranetworks.addon.mame.service.matching.MatchingEngineResult;
import com.orchestranetworks.schema.SchemaNode;
import com.orchestranetworks.service.Session;

/**
 * The only class that names the Match and Merge add-on: {@link PersonFinder} calls it inside a try/catch of LinkageError,
 * so the module works on an instance without the add-on. For a domain whose person table has a matching configuration,
 * the domain's own default policy judges the values the requester gave ({@code MatchingOperations.simulateMatch} on an
 * unsaved record: nothing is written, no metadata changes), and a MERGED record is replaced by its golden record.
 */
final class MameSearch
{
	/** One record the policy found, with its verdict, and its golden record's key when it was merged. */
	static final class Hit
	{
		final String key;
		final String result;
		final String mergedFrom;

		Hit(final String pKey, final String pResult, final String pMergedFrom)
		{
			this.key = pKey;
			this.result = pResult;
			this.mergedFrom = pMergedFrom;
		}
	}

	private MameSearch()
	{
	}

	/** The policy's matches and suspects; null when the table has no matching configuration. */
	static List<Hit> search(final Session pSession, final AdaptationTable pTable, final Map<SchemaNode, Object> pValues) throws Exception
	{
		final TableConfiguration configuration;
		try
		{
			configuration = OperationsFactory.getConfigurationOperations().getTableConfiguration(pTable);
		}
		catch (final NotFoundException e)
		{
			return null;
		}
		if (configuration == null || configuration.getDefaultMatchingPolicy() == null || pValues.isEmpty())
			return null;
		final List<Hit> out = new ArrayList<>();
		try (SimulationResult result = OperationsFactory.getMatchingOperations(pSession).simulateMatch(pTable, pValues,
			configuration.getDefaultMatchingPolicy().getPolicyCode()))
		{
			for (final MatchingEngineResult match : result)
			{
				if (match.getResult() == null || match.getResult() == MatchingResultType.NOT_MATCHED || match.getTargetRecordAdaptation() == null)
					continue;
				final Adaptation target = match.getTargetRecordAdaptation();
				final Adaptation golden = golden(target);
				out.add(new Hit(golden.getOccurrencePrimaryKey().format(), match.getResult().name(),
					golden == target ? null : target.getOccurrencePrimaryKey().format()));
			}
		}
		return out;
	}

	/** The golden record of a MERGED record, else the record itself (also on a table without metadata). */
	static Adaptation golden(final Adaptation pRecord)
	{
		try
		{
			if (MetadataHelper.getState(pRecord) == State.MERGED)
			{
				final Adaptation golden = MetadataHelper.getTargetRecord(pRecord);
				return golden == null ? pRecord : golden;
			}
		}
		catch (final Exception e)
		{
			// no matching metadata on this table
		}
		return pRecord;
	}
}
