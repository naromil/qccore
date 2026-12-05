package com.qccore.client;

import com.qccore.core.plan.Cell;
import com.qccore.core.plan.QcPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** A portal trip keeps the plan in its dimension; leaving the world forgets it. */
class QcParkedPlansTest {
	private static final ResourceLocation OVERWORLD = new ResourceLocation("minecraft", "overworld");
	private static final ResourceLocation NETHER = new ResourceLocation("minecraft", "the_nether");

	private static QcParkedPlans.Session session(int units) {
		QcPlan plan = new QcPlan();
		for (int i = 0; i < units; i++) {
			plan.addUnit(new Cell(i, 1, 0), "A");
		}
		return new QcParkedPlans.Session(new BlockPos(10, 56, -20), null, 3, null, plan, "A");
	}

	@Test
	void aPlanWaitsInItsDimensionUntilTheReturn() {
		QcParkedPlans parked = new QcParkedPlans();
		QcParkedPlans.Session overworld = session(3);
		assertEquals("plan kept in overworld for your return (3 units)", parked.park(OVERWORLD, overworld));
		assertNull(parked.take(NETHER));
		assertSame(overworld, parked.take(OVERWORLD));
		assertNull(parked.take(OVERWORLD), "a returned plan stops waiting");
	}

	@Test
	void anEmptyPlanIsNotKept() {
		QcParkedPlans parked = new QcParkedPlans();
		assertNull(parked.park(OVERWORLD, session(0)));
		assertNull(parked.park(OVERWORLD, new QcParkedPlans.Session(null, null, null, null, session(2).plan(), null)));
		assertNull(parked.take(OVERWORLD));
	}

	@Test
	void leavingTheWorldForgetsWaitingPlans() {
		QcParkedPlans parked = new QcParkedPlans();
		parked.park(OVERWORLD, session(2));
		parked.park(NETHER, session(1));
		parked.clear();
		assertNull(parked.take(OVERWORLD));
		assertNull(parked.take(NETHER));
	}

	@Test
	void messages() {
		QcParkedPlans parked = new QcParkedPlans();
		String left = parked.park(NETHER, session(1));
		assertEquals("QC: plan kept in the nether for your return (1 unit); your plan here is back (2 units), G edits it",
				QcParkedPlans.message(left, session(2), true, "G"));
		assertEquals("QC: your plan here is back (2 units), G edits it", QcParkedPlans.message(null, session(2), true, "G"));
		assertEquals("QC: your plan here is back (2 units), enter the editor to edit it",
				QcParkedPlans.message(null, session(2), true, null), "an unbound editor key is not named");
		assertEquals("QC: plan kept in the nether for your return (1 unit)", QcParkedPlans.message(left, null, true));
		assertEquals("QC: editor reset (changed dimension)", QcParkedPlans.message(null, null, true));
		assertNull(QcParkedPlans.message(null, null, false), "joining a world says nothing");
	}
}
