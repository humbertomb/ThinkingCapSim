/*
 * (c) 2026 Humberto Martinez
 */

package tcrob.umu.soccer;

import tc.modules.Planner;
import tc.runtime.thread.ModuleConfig;
import tc.shared.linda.*;
import tc.shared.lps.lpo.LPO;
import tclib.utils.pos.Position;
import tcrob.umu.soccer.linda.ItemCoordination;
import tcrob.umu.soccer.linda.ItemRole;
import tcrob.umu.soccer.linda.SoccerTuple;

/**
 * The coordination of a soccer robot with the rest of its team.
 *
 * Once a second it tells the team (COORDINATION, {@link ItemCoordination}) who
 * the robot is, which team it plays in, where it is and how sure it is of it,
 * and where it sees the ball and how well anchored the ball is, all of it in
 * the world. It works that out from where the navigation says the robot is
 * (NAVIGATION) and where the ball is in the LPS (LPS), which it is to be
 * registered for, as it is to COORDINATION.
 *
 * And it is told what each robot of the team says (its own included): it
 * says it and, with local graphics, draws it on the field
 * ({@link tcrob.umu.soccer.gui.SoccerCoordinationWindow}).
 *
 * It also tells the controller of the robot, as often, the part it is to play
 * in the team and where it is to be to play it (ROLE, {@link ItemRole}): for
 * now always ATTACKER, at the centre of the field.
 */
public class SoccerCoordination extends Planner
{
	/** How often the robot tells its team where it is and where it sees the ball [ms]. */
	static public final long		COORD_PERIOD	= 1000;

	protected Position				pos;					// where the robot is, in the world (null until the navigation says)
	protected boolean				ballSeen;				// whether there is a ball in the LPS
	protected double				ballRho;				// and where it is, seen from the robot [m, rad]
	protected double				ballTheta;
	protected double				ballAnchor;				// and how well anchored [0..1]
	protected boolean				red;					// whether it plays in the RED team
	protected long					csent;					// when the robot last told its team [ms]
	protected ItemRole.PlayerRole	role	= ItemRole.PlayerRole.ATTACKER;		// the part the robot is to play
	protected double				rolex, roley;			// and where it is to be to play it, in the world [m] (for now the centre of the field)
	protected long					rsent;					// when the controller was last told it [ms]

	// Local graphics
	protected volatile tcrob.umu.soccer.gui.SoccerCoordinationWindow	win;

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
		long		now = System.currentTimeMillis ();

		if ((now - rsent) >= ROLE_PERIOD)
		{
			rsent	= now;
			linda.write (new Tuple (SoccerTuple.ROLE, new ItemRole (role, rolex, roley, now)));
		}
		if ((now - csent) < COORD_PERIOD)			return;
		if (coordinate ())							csent = now;
	}

	/** How often the controller is told the part the robot is to play [ms]. */
	static public final long		ROLE_PERIOD		= 1000;

	/**
	 * Tells the team (COORDINATION) who the robot is, where it is and how sure it
	 * is of it, and where it sees the ball and how well anchored the ball is,
	 * all of it in the world. The ball of the LPS is seen from the robot, so it
	 * is put where the robot believes it is. Nothing is said before the
	 * navigation has said where the robot is. A new item every time: the one
	 * written goes on to the other robots and is not to change under them.
	 *
	 * @return whether it was said
	 */
	protected synchronized boolean coordinate ()
	{
		ItemCoordination	c;
		double				sx = 0.0, sy = 0.0;

		if (pos == null)							return false;

		if ((pos.uncert != null) && (pos.uncert.length >= 2) && (pos.uncert[0].length >= 1) && (pos.uncert[1].length >= 2))
		{
			sx	= Math.sqrt (Math.max (0.0, pos.uncert[0][0]));
			sy	= Math.sqrt (Math.max (0.0, pos.uncert[1][1]));
		}

		c	= new ItemCoordination ();
		c.setRobot (getConfig ().robot (), red ? SoccerTeam.RED : SoccerTeam.BLUE);
		c.setPosition (pos.x (), pos.y (), sx, sy);
		if (ballSeen)
			c.setBall (pos.x () + ballRho * Math.cos (pos.alpha + ballTheta),
					   pos.y () + ballRho * Math.sin (pos.alpha + ballTheta),
					   ballAnchor);
		c.set (System.currentTimeMillis ());
		linda.write (new Tuple (SoccerTuple.COORDINATION, c));
		return true;
	}

	/** Where the navigation says the robot is (a copy: the item is the navigation's). */
	public synchronized void notify_navigation (String space, ItemNavigation item)
	{
		if ((item == null) || (item.robot == null))		return;

		pos		= new Position (item.robot);
	}

	/** Where the ball is in the LPS, seen from the robot. */
	public synchronized void notify_lps (String space, ItemLPS item)
	{
		LPO			ball = ((item != null) && (item.lps != null)) ? item.lps.find ("Ball") : null;

		ballSeen	= (ball != null);
		if (ballSeen)
		{
			ballRho		= ball.rho ();
			ballTheta	= ball.theta ();
			ballAnchor	= ball.anchor ();
		}
	}

	public void notify_config (String space, ItemConfig item)
	{
		super.notify_config (space, item);

		red		= SoccerTeam.red (item.props_robot);		// the team it says it plays in

		// with local graphics, the window of the team
		if (win != null)						win.team (red);
		else if (localgfx)						open_gfx ();
	}

	/** The window of what the team says. */
	protected void open_gfx ()
	{
		javax.swing.SwingUtilities.invokeLater (new Runnable ()
		{
			public void run ()
			{
				if (win != null)		return;

				win = new tcrob.umu.soccer.gui.SoccerCoordinationWindow (hostFrame (), "Soccer Coordination [" + getConfig ().robot () + "]",
																		  getConfig ().robot (), red);
				win.setVisible (true);
			}
		});
	}

	/** The window goes away with the module. */
	protected void close_gfx ()
	{
		dispose_window (win);
		win		= null;
	}

	/** What a robot of the team says. */
	public void notify_coordination (String space, ItemCoordination item)
	{
		if (item == null)		return;

		System.out.println ("  [Coord " + getConfig ().robot () + "] <= " + item);
		if (win != null)						win.update (item);
	}
}
