package com.on.ebx.privacy.rest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.on.ebx.privacy.contract.Contract;
import com.orchestranetworks.service.Session;

/**
 * POST /ebx-privacy/rest/v1/contract: the domains' contract ({@link Contract}) over HTTP, for EBX scripts and outside
 * systems; the same JSON-RPC 2.0 text as the MBean. HTTP Basic, any EBX user: each operation checks its own capability (PrivacyRoles).
 * GET answers {@code contract.describe}. A JSON-RPC error is still HTTP 200, as JSON-RPC over HTTP does.
 */
@WebServlet("/rest/v1/contract")
public final class ContractServlet extends HttpServlet
{
	private static final long serialVersionUID = 1L;

	@Override
	protected void doGet(final HttpServletRequest pRequest, final HttpServletResponse pResponse) throws IOException
	{
		Json.answer(pResponse, 200, new Contract().describe());
	}

	@Override
	protected void doPost(final HttpServletRequest pRequest, final HttpServletResponse pResponse) throws IOException
	{
		final Session session = IntakeAccess.authenticatedOrRefuse(pRequest, pResponse);
		if (session == null)
			return;
		final String message = new String(pRequest.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		Json.answer(pResponse, 200, new Contract().handle(session, message));
	}
}
