/*
 * (c) 2026 Humberto Martinez
 */

package tcrob.umu.soccer;

import tc.modules.LindaRouter;
import tc.shared.linda.*;
import tcrob.umu.soccer.linda.ItemCoordination;
import tcrob.umu.soccer.linda.SoccerTuple;

/**
 * The Linda router of a soccer player: it brings to the local space of the
 * robot what the referee says (REFEREE), which is written on the global space
 * by a supervisor that runs outside every robot ({@link SoccerRefereeSimul}),
 * and the execution commands (EXECUTION) addressed to the robot.
 *
 * And what the robots of a team tell each other (COORDINATION,
 * {@link ItemCoordination}): what the robot says goes out to the global space,
 * and of what the others say only what the robots of its own team say comes
 * in. The team of the robot is the one it says it plays in.
 *
 * That is all it routes: none of the rest of what the base router carries
 * (PLAN, MOTION, the behaviours, CONFIG, STATUS, ...) is registered.
 */
public class SoccerLindaRouter extends LindaRouter
{
	protected volatile String		team;			// the team of the robot, as what it says has it (null until it has said anything)

	public SoccerLindaRouter (String robotid, Linda lindalocal, Linda lindaglobal)
	{
		super (robotid, lindalocal, lindaglobal);
	}

	protected void initialise (LindaListener listener)
	{
		// Register GLOBAL linda listeners: the commands to this robot, and what
		// the referee says to everyone
		lindaglobal.register (new Tuple (robotid, Tuple.EXECUTION, null),	listener);
		lindaglobal.register (new Tuple (SoccerTuple.REFEREE),				listener);
		lindaglobal.register (new Tuple (SoccerTuple.COORDINATION),			listener);

		// Register LOCAL linda listeners: what the robot tells its team. It has a
		// listener of its own, since what comes in from the team is written on the
		// local space too and is not to go round again
		lindalocal.register (new Tuple (SoccerTuple.COORDINATION),			new LindaListener ()
		{
			public void notify (Tuple tuple)		{ outgoing (tuple); }
		});
	}

	/**
	 * What the robot tells its team, out to the global space: only what it says
	 * itself, which also says the team it plays in.
	 */
	protected void outgoing (Tuple tuple)
	{
		ItemCoordination	c = ((tuple != null) && (tuple.value instanceof ItemCoordination)) ? (ItemCoordination) tuple.value : null;

		if ((c == null) || !robotid.equals (c.robot))		return;		// what came in from the team

		team		= c.team;
		tuple.space	= robotid;
		lindaglobal.write (tuple);
		if (debug) System.out.println ("  [SoccerRouter] G=>" + tuple);
	}

	public void notify (Tuple tuple)
	{
		if ((tuple.key == null) || (tuple.value == null))		return;

		if (debug) System.out.print ("  [SoccerRouter] <=" + tuple);

		// What the robots of a team tell each other, in from the global space: what
		// the others of its team say (its own comes back too, and stays out)
		if (tuple.key.equals (SoccerTuple.COORDINATION))
		{
			ItemCoordination	c = (tuple.value instanceof ItemCoordination) ? (ItemCoordination) tuple.value : null;
			String				t = team;

			if ((c != null) && (c.robot != null) && !c.robot.equals (robotid) && (t != null) && t.equals (c.team))
			{
				lindalocal.write (tuple);
				if (debug) System.out.println (" L=>" + tuple);
			}
			else
				if (debug) System.out.println (" <Discarded>");
		}
		// Tuples from global to local: the commands to this robot, and the referee (broadcast)
		else if (tuple.key.equals (Tuple.EXECUTION) || tuple.key.equals (SoccerTuple.REFEREE))
		{
			lindalocal.write (tuple);
			if (debug) System.out.println (" L=>" + tuple);
		}
		else
			System.out.println ("--[SoccerRouter] Un-requested tuple KEY received");
	}
}
