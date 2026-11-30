package com.on.ebx.privacy.scheduler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.orchestranetworks.scheduler.ScheduledExecutionContext;
import com.orchestranetworks.scheduler.ScheduledTask;
import com.orchestranetworks.scheduler.ScheduledTaskInterruption;
import com.orchestranetworks.service.OperationException;

/**
 * The Task Scheduler task of ebx-privacy: runs {@link Maintenance}. Registered at run time through the Scheduler REST API
 * (tools/scheduler/register.py): a task row (key PrivacyMaintenance, this class, module ebx-privacy, no userReference)
 * and a schedule whose parameters are the bean properties below. No module.xml declaration is needed for a scheduled task.
 */
public final class PrivacyScheduledTask extends ScheduledTask
{
	/** Comma-separated steps (orders, breaches, holds, retention); all when empty. */
	private String steps;
	/** Months a closed request keeps the requester's identity. */
	private String retentionMonths;

	public String getSteps()
	{
		return this.steps;
	}

	public void setSteps(final String pSteps)
	{
		this.steps = pSteps;
	}

	public String getRetentionMonths()
	{
		return this.retentionMonths;
	}

	public void setRetentionMonths(final String pRetentionMonths)
	{
		this.retentionMonths = pRetentionMonths;
	}

	static List<String> parseSteps(final String pSteps)
	{
		final List<String> out = new ArrayList<>();
		if (pSteps != null)
			for (final String step : pSteps.split(","))
				if (!step.trim().isEmpty())
					out.add(step.trim());
		return out;
	}

	static int parseMonths(final String pMonths)
	{
		try
		{
			return pMonths == null || pMonths.trim().isEmpty() ? 60 : Integer.parseInt(pMonths.trim());
		}
		catch (final NumberFormatException e)
		{
			return 60;
		}
	}

	@Override
	public void execute(final ScheduledExecutionContext pContext) throws OperationException, ScheduledTaskInterruption
	{
		final Map<String, Object> report = new Maintenance(pContext.getRepository(), pContext.getSession()).run(parseSteps(this.steps), parseMonths(this.retentionMonths));
		for (final Map.Entry<String, Object> step : report.entrySet())
			pContext.addExecutionInformation(step.getKey() + ": " + com.on.ebx.privacy.rest.Json.write(step.getValue()));
	}
}
