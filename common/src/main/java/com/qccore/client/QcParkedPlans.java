package com.qccore.client;

import com.qccore.core.plan.QcPlan;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * Plans left in other dimensions of the current world, by dimension: a portal trip (fetching
 * Nether blocks for a survival apply) keeps the plan for the player's return. Registry-free, so
 * JUnit can drive it; {@link QcClientState#switchDimension} is the only user.
 */
final class QcParkedPlans {
	/** A session waiting in its dimension: the plan, its anchor and lattice, the active building. */
	record Session(BlockPos anchor, Integer alignA, Integer alignB, Integer alignC, QcPlan plan, String building) {
	}

	private final Map<ResourceLocation, Session> waiting = new HashMap<>();

	/**
	 * Keeps {@code session} in {@code dimension} if it has a plan with anything in it.
	 *
	 * @return what to tell the player ("plan kept in overworld for your return (3 units)"), or {@code null}
	 */
	String park(ResourceLocation dimension, Session session) {
		if (session.anchor() == null || session.plan().isEmpty()) {
			return null;
		}
		waiting.put(dimension, session);
		return "plan kept in " + dimension.getPath().replace('_', ' ') + " for your return (" + size(session.plan()) + ")";
	}

	/** The session waiting in {@code dimension}, which stops waiting; {@code null} if none. */
	Session take(ResourceLocation dimension) {
		return waiting.remove(dimension);
	}

	/** Forgets every waiting plan (leaving the world: the next one may have the same dimensions). */
	void clear() {
		waiting.clear();
	}

	/** The HUD line for a dimension change, or {@code null} for none. */
	static String message(String left, Session back, boolean hadSession) {
		return message(left, back, hadSession, QcKeys.name(QcKeys.editor));
	}

	/** {@link #message(String, Session, boolean)} with the editor key's name ({@code null}: unbound). */
	static String message(String left, Session back, boolean hadSession, String editorKey) {
		if (back != null) {
			return "QC: " + (left == null ? "" : left + "; ") + "your plan here is back (" + size(back.plan()) + "), "
					+ (editorKey == null ? "enter the editor to edit it" : editorKey + " edits it");
		}
		if (left != null) {
			return "QC: " + left;
		}
		return hadSession ? "QC: editor reset (changed dimension)" : null;
	}

	static String size(QcPlan plan) {
		int units = plan.units().unitCount();
		return units > 0 ? units + " unit" + (units == 1 ? "" : "s") : "roads and clears";
	}
}
