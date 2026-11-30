package com.on.ebx.privacy.registration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationHome;
import com.onwbp.adaptation.AdaptationName;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.Request;
import com.onwbp.adaptation.RequestResult;
import com.orchestranetworks.instance.HomeKey;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.schema.SchemaNode;
import com.orchestranetworks.schema.info.SchemaFacetTableRef;
import com.orchestranetworks.service.ProcedureResult;
import com.orchestranetworks.service.ProgrammaticService;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.service.ValueContextForUpdate;

/**
 * Analyses a registered domain: walks the schema of its dataset, keeps the table of the person and the tables that
 * reference it, and proposes every personal field with a category (from the data catalog's tags) and an anonymization
 * rule (from its type). With {@code apply}, writes the proposals into RegisteredTable and PersonalDataField: a field the
 * DPO has VALIDATED is never touched, a field that left the model is reported, never deleted.
 */
public final class DomainAnalyzer
{
	public static final String PRIVACY_DATASPACE = System.getProperty("ebx.privacy.dataspace", "Privacy");
	public static final String PRIVACY_DATASET = System.getProperty("ebx.privacy.dataset", "Privacy");
	static final String CATALOG_DATASPACE = System.getProperty("ebx.privacy.catalog.dataspace", "DataCatalog");
	static final String CATALOG_DATASET = System.getProperty("ebx.privacy.catalog.dataset", "DataCatalog");

	/** Catalog tags that name contact identifiers: a unique token keeps anonymized records apart in Match and Merge. */
	private static final Set<String> TOKEN_TAGS = new TreeSet<>(Arrays.asList("EMAIL", "PHONE"));

	private final Repository repository;
	private final Session session;
	private final Adaptation privacy;

	public DomainAnalyzer(final Repository pRepository, final Session pSession)
	{
		this.repository = pRepository;
		this.session = pSession;
		final AdaptationHome home = pRepository.lookupHome(HomeKey.forBranchName(PRIVACY_DATASPACE));
		this.privacy = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(PRIVACY_DATASET));
		if (this.privacy == null)
			throw new IllegalStateException("dataset " + PRIVACY_DATASPACE + "/" + PRIVACY_DATASET + " not found");
	}

	/** One proposed table. */
	public static final class TableProposal
	{
		public final String tablePath;
		public final String pathToSubject;
		public final boolean historized;
		public final List<FieldProposal> fields = new ArrayList<>();

		TableProposal(final String pTablePath, final String pPathToSubject, final boolean pHistorized)
		{
			this.tablePath = pTablePath;
			this.pathToSubject = pPathToSubject;
			this.historized = pHistorized;
		}
	}

	/** One proposed field. */
	public static final class FieldProposal
	{
		public final String fieldPath;
		public final String category;
		public final String rule;
		public final String status;
		public final String catalogColumn;
		public final List<String> tags;

		FieldProposal(final String pFieldPath, final String pCategory, final String pRule, final String pStatus,
			final String pCatalogColumn, final List<String> pTags)
		{
			this.fieldPath = pFieldPath;
			this.category = pCategory;
			this.rule = pRule;
			this.status = pStatus;
			this.catalogColumn = pCatalogColumn;
			this.tags = pTags;
		}
	}

	/** Proposals for the domain; throws IllegalArgumentException with a readable reason when the domain cannot be read. */
	public List<TableProposal> analyse(final String pDomainCode)
	{
		final Adaptation domain = privacyTable("/root/RegisteredDomain").lookupAdaptationByPrimaryKey(
			privacyTable("/root/RegisteredDomain").computePrimaryKey(new Object[] { pDomainCode }));
		if (domain == null)
			throw new IllegalArgumentException("unknown domain " + pDomainCode);
		final String dataspace = domain.getString(Path.parse("./dataspace"));
		final String datasetName = domain.getString(Path.parse("./dataset"));
		final Path subjectPath = Path.parse(domain.getString(Path.parse("./subjectTable")));
		final AdaptationHome home = this.repository.lookupHome(HomeKey.forBranchName(dataspace));
		final Adaptation dataset = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(datasetName));
		if (dataset == null)
			throw new IllegalArgumentException("dataset " + dataspace + "/" + datasetName + " not found");

		final Map<String, String> categoryByTag = categoriesByTag();
		final Map<String, Adaptation> validated = new HashMap<>();   // "tablePath|fieldPath" -> stored row the DPO validated
		final Existing existing = existing(pDomainCode);
		for (final Map.Entry<String, Adaptation> table : existing.tables.entrySet())
		{
			final String tableId = String.valueOf(table.getValue().get(Path.parse("./id")));
			for (final Map.Entry<String, Adaptation> field : existing.fields.entrySet())
				if (field.getKey().startsWith(tableId + "|") && "VALIDATED".equals(field.getValue().getString(Path.parse("./status"))))
					validated.put(table.getKey() + "|" + field.getKey().substring(tableId.length() + 1), field.getValue());
		}
		final List<TableProposal> out = new ArrayList<>();
		for (final SchemaNode tableNode : tables(dataset.getSchemaNode()))
		{
			final Path tablePath = tableNode.getPathInSchema();
			final AdaptationTable table = dataset.getTable(tablePath);
			final String toSubject;
			if (tablePath.equals(subjectPath))
				toSubject = null;
			else
			{
				toSubject = foreignKeyTo(table.getTableOccurrenceRootNode(), subjectPath);
				if (toSubject == null)
					continue;
			}
			final TableProposal proposal = new TableProposal(tablePath.format(), toSubject, table.getHistory() != null);
			final Map<String, CatalogColumn> catalog = catalogColumns(dataspace + "/" + datasetName + tablePath.format());
			final Set<Path> keys = new java.util.HashSet<>(Arrays.asList(table.getPrimaryKeySpec()));
			for (final SchemaNode field : terminals(table.getTableOccurrenceRootNode()))
			{
				final Path relative = field.getPathInAdaptation();
				if (keys.contains(relative) || field.getFacetOnTableReference() != null || field.isAssociationNode()
					|| field.isValueFunction() || field.isLinkedNode() || relative.format().contains("Linked_Field_")
					|| relative.format().startsWith("/ebx-"))
					continue;
				final String name = relative.format().substring(1);
				final CatalogColumn column = catalog.get(name);
				final List<String> tags = column == null ? Collections.emptyList() : column.tags;
				String category = null;
				for (final String tag : tags)
					if (category == null && categoryByTag.containsKey(tag))
						category = categoryByTag.get(tag);
				final Adaptation kept = validated.get(tablePath.format() + "|." + relative.format());
				if (kept != null)
					proposal.fields.add(new FieldProposal("." + relative.format(), kept.getString(Path.parse("./category")),
						kept.getString(Path.parse("./anonymizationRule")), "VALIDATED", column == null ? null : column.key, tags));
				else
					proposal.fields.add(new FieldProposal("." + relative.format(), category, rule(field, category, tags),
						category == null ? "UNCLASSIFIED" : "PROPOSED", column == null ? null : column.key, tags));
			}
			out.add(proposal);
		}
		return out;
	}

	/** Writes the proposals; answers counts. */
	public Map<String, Object> apply(final String pDomainCode, final List<TableProposal> pProposals)
	{
		final AdaptationTable tables = privacyTable("/root/RegisteredTable");
		final AdaptationTable fields = privacyTable("/root/PersonalDataField");
		// read everything first: no predicate read on a table this Procedure has written (Lucene refresh, CLAUDE.md §5)
		final Existing existing = existing(pDomainCode);
		final Map<String, Adaptation> existingTables = existing.tables;
		final Map<String, Adaptation> existingFields = existing.fields;

		final int[] counts = new int[5];   // tables created, tables updated, fields created, fields updated, validated kept
		final List<String> gone = new ArrayList<>();
		final ProcedureResult result = ProgrammaticService.createForSession(this.session, this.privacy.getHome()).execute(pContext -> {
			for (final TableProposal proposal : pProposals)
			{
				Adaptation tableRow = existingTables.get(proposal.tablePath);
				final ValueContextForUpdate tv = tableRow == null ? pContext.getContextForNewOccurrence(tables)
					: pContext.getContext(tableRow.getAdaptationName());
				tv.setValue(pDomainCode, Path.parse("./domain"));
				tv.setValue(proposal.tablePath, Path.parse("./tablePath"));
				tv.setValue(proposal.pathToSubject, Path.parse("./pathToSubject"));
				tv.setValue(Boolean.valueOf(proposal.historized), Path.parse("./historized"));
				if (tableRow == null)
				{
					tv.setValue("ANONYMIZE", Path.parse("./onErasure"));
					tableRow = pContext.doCreateOccurrence(tv, tables);
					counts[0]++;
				}
				else
				{
					tableRow = pContext.doModifyContent(tableRow, tv);
					counts[1]++;
				}
				final String tableId = String.valueOf(tableRow.get(Path.parse("./id")));
				final Set<String> seen = new TreeSet<>();
				for (final FieldProposal field : proposal.fields)
				{
					seen.add(field.fieldPath);
					final Adaptation fieldRow = existingFields.get(tableId + "|" + field.fieldPath);
					if (fieldRow != null && "VALIDATED".equals(fieldRow.getString(Path.parse("./status"))))
					{
						counts[4]++;
						continue;
					}
					final ValueContextForUpdate fv = fieldRow == null ? pContext.getContextForNewOccurrence(fields)
						: pContext.getContext(fieldRow.getAdaptationName());
					fv.setValue(tableId, Path.parse("./registeredTable"));
					fv.setValue(field.fieldPath, Path.parse("./fieldPath"));
					fv.setValue(field.category, Path.parse("./category"));
					fv.setValue(field.rule, Path.parse("./anonymizationRule"));
					fv.setValue(field.catalogColumn, Path.parse("./catalogColumn"));
					fv.setValue(field.status, Path.parse("./status"));
					if (fieldRow == null)
					{
						pContext.doCreateOccurrence(fv, fields);
						counts[2]++;
					}
					else
					{
						pContext.doModifyContent(fieldRow, fv);
						counts[3]++;
					}
				}
				for (final String key : existingFields.keySet())
					if (key.startsWith(tableId + "|") && !seen.contains(key.substring(tableId.length() + 1)))
						gone.add(proposal.tablePath + " " + key.substring(tableId.length() + 1));
			}
		});
		if (result.hasFailed())
			throw new IllegalStateException(String.valueOf(result.getException()));
		final Map<String, Object> out = new LinkedHashMap<>();
		out.put("tablesCreated", counts[0]);
		out.put("tablesUpdated", counts[1]);
		out.put("fieldsCreated", counts[2]);
		out.put("fieldsUpdated", counts[3]);
		out.put("validatedKept", counts[4]);
		out.put("fieldsNoLongerInModel", gone);
		return out;
	}

	/** What is already registered for a domain: tables by path, fields by "tableId|fieldPath". */
	private static final class Existing
	{
		final Map<String, Adaptation> tables = new HashMap<>();
		final Map<String, Adaptation> fields = new HashMap<>();
	}

	private Existing existing(final String pDomainCode)
	{
		final Existing out = new Existing();
		for (final Adaptation row : select(privacyTable("/root/RegisteredTable"), "./domain='" + pDomainCode.replace("'", "''") + "'"))
			out.tables.put(row.getString(Path.parse("./tablePath")), row);
		for (final Adaptation table : out.tables.values())
			for (final Adaptation row : select(privacyTable("/root/PersonalDataField"), "./registeredTable='" + table.get(Path.parse("./id")) + "'"))
				out.fields.put(table.get(Path.parse("./id")) + "|" + row.getString(Path.parse("./fieldPath")), row);
		return out;
	}

	/**
	 * Default anonymization rule: a date keeps its year only; a contact identifier gets a unique token; another personal
	 * string is masked when mandatory, emptied otherwise; a field the catalog does not call personal is kept until the
	 * DPO classifies it.
	 */
	private static String rule(final SchemaNode pField, final String pCategory, final List<String> pTags)
	{
		final Class<?> type = pField.getOccurrencesJavaClass();
		final boolean mandatory = pField.getMinOccurs() > 0;
		if (pCategory == null)
			return "KEEP";
		if (type != null && java.util.Date.class.isAssignableFrom(type))
			return "YEAR_ONLY";
		for (final String tag : pTags)
			if (TOKEN_TAGS.contains(tag))
				return "UNIQUE_TOKEN";
		if (type == null || String.class.equals(type))
			return mandatory ? "MASK" : "EMPTY";
		return mandatory ? "KEEP" : "EMPTY";
	}

	/** The relative path of the first foreign key of the record that points to the subject table, in the same dataset. */
	private static String foreignKeyTo(final SchemaNode pRecordRoot, final Path pSubjectPath)
	{
		for (final SchemaNode field : terminals(pRecordRoot))
		{
			final SchemaFacetTableRef ref = field.getFacetOnTableReference();
			if (ref != null && ref.getContainerReference() == null && ref.getContainerHome() == null
				&& pSubjectPath.equals(ref.getTablePath()))
				return "." + field.getPathInAdaptation().format();
		}
		return null;
	}

	private static List<SchemaNode> tables(final SchemaNode pRoot)
	{
		final List<SchemaNode> out = new ArrayList<>();
		for (final SchemaNode child : pRoot.getNodeChildren())
		{
			if (child.isTableNode())
				out.add(child);
			else if (!child.isTerminalValue())
				out.addAll(tables(child));
		}
		return out;
	}

	private static List<SchemaNode> terminals(final SchemaNode pNode)
	{
		final List<SchemaNode> out = new ArrayList<>();
		for (final SchemaNode child : pNode.getNodeChildren())
		{
			if (child.isTerminalValue())
				out.add(child);
			else
				out.addAll(terminals(child));
		}
		return out;
	}

	private Map<String, String> categoriesByTag()
	{
		final Map<String, String> out = new HashMap<>();
		for (final Adaptation row : select(privacyTable("/root/PersonalDataCategory"), null))
			for (final Object tag : row.getList(Path.parse("./catalogTags")))
				out.put(String.valueOf(tag), row.getString(Path.parse("./code")));
		return out;
	}

	private static final class CatalogColumn
	{
		final String key;
		final List<String> tags = new ArrayList<>();

		CatalogColumn(final String pKey)
		{
			this.key = pKey;
		}
	}

	/** Columns of the catalog asset whose qualified name is the table's ("dataspace/dataset/root/T"), by column name. */
	private Map<String, CatalogColumn> catalogColumns(final String pQualifiedName)
	{
		final Map<String, CatalogColumn> out = new HashMap<>();
		final AdaptationHome home = this.repository.lookupHome(HomeKey.forBranchName(CATALOG_DATASPACE));
		final Adaptation catalog = home == null ? null : home.findAdaptationOrNull(AdaptationName.forName(CATALOG_DATASET));
		if (catalog == null)
			return out;   // no catalog on this instance: every field comes out UNCLASSIFIED
		final String marker = ":" + pQualifiedName + ".";
		final AdaptationTable columns = catalog.getTable(Path.parse("/root/Column"));
		for (final Adaptation row : select(columns, "osd:contains-case-insensitive(./columnKey, '" + marker.replace("'", "''") + "')"))
		{
			final String key = row.getString(Path.parse("./columnKey"));
			final int at = key.indexOf(marker);
			if (at < 0)
				continue;
			final CatalogColumn column = new CatalogColumn(key);
			for (final Object tag : row.getList(Path.parse("./tags")))
				column.tags.add(String.valueOf(tag));
			out.put(key.substring(at + marker.length()), column);
		}
		return out;
	}

	private AdaptationTable privacyTable(final String pPath)
	{
		return this.privacy.getTable(Path.parse(pPath));
	}

	private static List<Adaptation> select(final AdaptationTable pTable, final String pPredicate)
	{
		final Request request = pTable.createRequest();
		if (pPredicate != null)
			request.setXPathFilter(pPredicate);
		final List<Adaptation> out = new ArrayList<>();
		final RequestResult result = request.execute();
		try
		{
			for (Adaptation row; (row = result.nextAdaptation()) != null;)
				out.add(row);
		}
		finally
		{
			result.close();
		}
		return out;
	}
}
