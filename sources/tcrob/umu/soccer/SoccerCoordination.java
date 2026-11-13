/*
 * (c) 2026 Humberto Martinez
 */

package tcrob.umu.soccer;

import tc.modules.Planner;
import tc.runtime.thread.ModuleConfig;
import tc.shared.linda.*;
import tcrob.umu.soccer.linda.ItemCoordination;

/**
 * The coordination of a soccer robot with the rest of its team: it is told
 * what each robot of the team says of itself and of the ball (COORDINATION,
 * {@link ItemCoordination}), its own included.
 *
 * For now it only says what it is told.
 */
public class SoccerCoordination extends Planner
{
	// Constructors
	public SoccerCoordination (ModuleConfig cfg, Linda linda)
	{
		super (cfg, linda);
	}

	// Instance methods
	protected void initialise (ModuleConfig cfg)
	{
		super.initialise (cfg);
	}

	public void step (long ctime)
	{
	}

	/** What a robot of the team says. */
	public void notify_coordination (String space, ItemCoordination item)
	{
		if (item == null)		return;

		System.out.println ("  [Coord " + getConfig ().robot () + "] <= " + item);
	}
}
