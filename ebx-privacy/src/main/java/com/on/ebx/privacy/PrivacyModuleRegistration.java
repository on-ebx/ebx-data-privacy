package com.on.ebx.privacy;

import jakarta.servlet.annotation.WebListener;

import com.on.ebx.privacy.breach.BreachCalendarService;
import com.on.ebx.privacy.contract.Contract;
import com.on.ebx.privacy.erasure.ErasureService;
import com.on.ebx.privacy.identification.IdentifyService;
import com.on.ebx.privacy.registration.AnalyseDomainService;
import com.on.ebx.privacy.reports.DashboardService;
import com.on.ebx.privacy.reports.RegisterService;
import com.on.ebx.privacy.requests.AccessDossierService;
import com.on.ebx.privacy.ui.LayoutBridge;
import com.orchestranetworks.module.ModuleRegistrationListener;
import com.orchestranetworks.module.ModuleServiceRegistrationContext;
import com.orchestranetworks.service.LoggingCategory;

/**
 * Registers the ebx-privacy module with EBX, its user services and its Layout Designer blocks. Servlets (probe, REST)
 * are found by annotation. This class names no Layout Designer type ({@link LayoutBridge}): the module works without it.
 */
@WebListener
public final class PrivacyModuleRegistration extends ModuleRegistrationListener
{
	@Override
	public void handleServiceRegistration(final ModuleServiceRegistrationContext pContext)
	{
		super.handleServiceRegistration(pContext);
		pContext.registerUserService(new AnalyseDomainService.Declaration(pContext.getModuleName()));
		pContext.registerUserService(new AccessDossierService.Declaration(pContext.getModuleName()));
		pContext.registerUserService(new ErasureService.Declaration(pContext.getModuleName()));
		pContext.registerUserService(new IdentifyService.Declaration(pContext.getModuleName()));
		pContext.registerUserService(new BreachCalendarService.Declaration(pContext.getModuleName()));
		pContext.registerUserService(new RegisterService.Declaration(pContext.getModuleName()));
		pContext.registerUserService(new DashboardService.Declaration(pContext.getModuleName()));
		pContext.registerUserService(new com.on.ebx.privacy.demo.DemoResetService.Declaration(pContext.getModuleName()));
		pContext.registerUserService(new com.on.ebx.privacy.demo.DemoScenarioService.Declaration(pContext.getModuleName()));
		// here rather than at repository start-up: a reload of the context runs this hook again (CLAUDE.md §9)
		Contract.register();
		LoggingCategory.getKernel().info("[ebx-privacy] contract " + Contract.NAME + " " + Contract.VERSION + " registered as " + Contract.OBJECT_NAME);
		try
		{
			LayoutBridge.register();
			LoggingCategory.getKernel().info("[ebx-privacy] Layout Designer blocks registered: privacy.personalData, privacy.erasurePlan");
		}
		catch (final LinkageError e)
		{
			LoggingCategory.getKernel().info("[ebx-privacy] Layout Designer runtime absent: form blocks not registered");
		}
	}

	@Override
	public void handleRepositoryShutdown()
	{
		Contract.unregister();
		try
		{
			LayoutBridge.unregister();
		}
		catch (final LinkageError e)
		{
			// the runtime is absent or the web application is already stopped: nothing to unregister
		}
		super.handleRepositoryShutdown();
	}
}
