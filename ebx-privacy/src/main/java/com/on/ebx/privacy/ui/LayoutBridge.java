package com.on.ebx.privacy.ui;

import com.on.ebx.layout.runtime.LayoutComponents;

/**
 * The only class that names the Layout Designer runtime from the module's start-up path (CLAUDE.md §10: a type of an
 * optional jar named by the @WebListener class stops the whole context when the jar is absent). The registration class
 * calls it inside a try/catch of LinkageError.
 */
public final class LayoutBridge
{
	private LayoutBridge()
	{
	}

	public static void register()
	{
		LayoutComponents.register(PersonalDataBlock.NAME, new PersonalDataBlock());
		LayoutComponents.register(ErasurePlanBlock.NAME, new ErasurePlanBlock());
	}

	public static void unregister()
	{
		LayoutComponents.unregister(PersonalDataBlock.NAME);
		LayoutComponents.unregister(ErasurePlanBlock.NAME);
	}
}
