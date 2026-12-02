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
import tcrob.umu.soccer.linda.ItemRoles;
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
 * And it is told what each robot of the team says (its own included): with
 * local graphics it draws it on the field
 * ({@link tcrob.umu.soccer.gui.SoccerCoordinationWindow}).
 *
 * It also tells the controller of the robot, as often, the part it is to play
 * in the team and where it is to be to play it, and the part of each of its
 * two mates and where they say they are (ROLES, {@link ItemRoles}),
 * which it takes from the assignment of the parts of the whole team that it
 * works out from what they all say ({@link SoccerRoles}). The goalkeepers
 * (KEEPERS, "BLUE-4, RED-4" when nothing is said, as for the referee) take
 * no part in it, and a goalkeeper is told none. Nothing is told before the
 * robot itself has said where it is.
 *
 * Settings:
 * <pre>
 *   KEEPERS     the goalkeepers, by name
 * </pre>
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
	protected boolean				penalized;				// whether the referee has it out of the game
	protected long					penalizedAt	= -1;		// and since when, in the time of the match [ms]
	protected long					rsent;					// when the controller was last told its part [ms]

	// What the team says, and the parts worked out of it
	protected java.util.Map<String, ItemCoordination>	said	= new java.util.TreeMap<String, ItemCoordination> ();	// the last each robot said, by name
	protected java.util.Map<String, Long>				heard	= new java.util.HashMap<String, Long> ();				// and when [ms]
	protected java.util.Set<String>		keepers	= new java.util.HashSet<String> ();
	protected double[]					ball;				// the last ball the team believed in (world, m), null: none yet
	protected long						ballAt;				// and when [ms]

	/** What a robot said longer ago than this is not counted [ms]. */
	static public final long		STALE_MS		= 3000;
	/** How long the team goes on believing in a ball no one sees [ms]. */
	static public final long		BALL_MS			= 5000;
	/** The goalkeepers when nothing is said. */
	static public final String		KEEPERS			= "BLUE-4, RED-4";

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

		String		k = cfg.get ("KEEPERS");

		for (String n : ((k != null) && (k.trim ().length () > 0) ? k : KEEPERS).split ("[,;\\s]+"))
			if (n.length () > 0)		keepers.add (n);
	}

	public void step (long ctime)
	{
		long		now = System.currentTimeMillis ();

		if ((now - rsent) >= ROLE_PERIOD)
		{
			rsent	= now;
			roles (now);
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
	 * It is worked out holding the module and written once it is let go: the
	 * local space tells the module (LPS, NAVIGATION) holding itself, so writing
	 * on it holding the module would have each wait for the other.
	 *
	 * @return whether it was said
	 */
	protected boolean coordinate ()
	{
		ItemCoordination	c;
		double				sx = 0.0, sy = 0.0;

		synchronized (this)
		{
			if (pos == null)							return false;

			if ((pos.uncert != null) && (pos.uncert.length >= 2) && (pos.uncert[0].length >= 1) && (pos.uncert[1].length >= 2))
			{
				sx	= Math.sqrt (Math.max (0.0, pos.uncert[0][0]));
				sy	= Math.sqrt (Math.max (0.0, pos.uncert[1][1]));
			}

			c	= new ItemCoordination ();
			c.setRobot (getConfig ().robot (), red ? SoccerTeam.RED : SoccerTeam.BLUE);
			c.setPosition (pos.x (), pos.y (), sx, sy);
			c.quality	= pos.quality;
			if (ballSeen)
				c.setBall (pos.x () + ballRho * Math.cos (pos.alpha + ballTheta),
						   pos.y () + ballRho * Math.sin (pos.alpha + ballTheta),
						   ballAnchor);
			c.setPenalized (penalized, penalizedAt);
			c.set (System.currentTimeMillis ());
		}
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

	/**
	 * What the referee says, for whether it has this robot out of the game, as
	 * the controller reads it (SoccerHfsmController.notify_referee): PENALIZED
	 * for this robot, by name, puts it out, from the time of the match it is
	 * said; what is said of the others or of the whole game does not bring it
	 * back while the game goes on, and anything else said to it, or the game
	 * leaving PLAYING, does.
	 */
	public synchronized void notify_referee (String space, tcrob.umu.soccer.linda.ItemReferee item)
	{
		if (item == null)			return;

		String		me = getConfig ().robot ();
		boolean		mine = (item.player < 0) || (item.robot == null) || (me == null)
						   || item.robot.equals (me) || item.robot.startsWith (me + " ");

		if (!mine)																	;
		else if (item.state == tcrob.umu.soccer.linda.ItemReferee.GameStates.PENALIZED)
		{
			if (!penalized)			penalizedAt = item.time;
			penalized	= true;
		}
		else if ((item.player < 0) && penalized && (item.state == tcrob.umu.soccer.linda.ItemReferee.GameStates.PLAYING))
			;																		// the game goes on without this robot
		else
		{
			penalized	= false;
			penalizedAt	= -1;
		}
	}

	/** What a robot of the team says. */
	public void notify_coordination (String space, ItemCoordination item)
	{
		if ((item == null) || (item.robot == null))		return;

		synchronized (said)
		{
			said.put (item.robot, item);
			heard.put (item.robot, Long.valueOf (System.currentTimeMillis ()));
		}
		if (win != null)						win.update (item);
	}

	/**
	 * The parts of the team, out of what its players said lately: the ball the
	 * team believes in (the last one for a while when no one sees it, the
	 * centre of the field when there has been none), and the field players
	 * (the goalkeepers left out) given their parts. The robot itself is told
	 * its own and its two mates' (ROLES), unless it is a goalkeeper or it has
	 * not said where it is yet; the window is told all of them.
	 */
	protected void roles (long now)
	{
		java.util.List<ItemCoordination>	fresh = new java.util.ArrayList<ItemCoordination> ();
		java.util.List<ItemCoordination>	players = new java.util.ArrayList<ItemCoordination> ();
		java.util.Map<String, SoccerRoles.Assignment>	parts;
		ItemCoordination	seen;
		String				me = getConfig ().robot ();

		synchronized (said)
		{
			for (ItemCoordination c : said.values ())
			{
				Long	t = heard.get (c.robot);
				if ((t != null) && ((now - t.longValue ()) <= STALE_MS))		fresh.add (c);
			}
		}
		for (ItemCoordination c : fresh)
			if (!keepers.contains (c.robot))		players.add (c);

		seen	= SoccerRoles.bestBall (fresh);
		if (seen != null)							{ ball = new double[] { seen.ballx, seen.bally };	ballAt = now; }
		else if ((ball != null) && ((now - ballAt) > BALL_MS))		ball = null;

		double[]	b = (ball != null) ? ball : new double[] { 0.0, 0.0 };

		parts	= SoccerRoles.assign (players, b[0], b[1], red);
		if (win != null)							win.roles (parts, (seen != null) ? seen.robot : null, keepers);

		SoccerRoles.Assignment	mine = parts.get (me);
		if (mine == null)							return;		// a goalkeeper, or it has not said where it is yet

		ItemRoles			r = new ItemRoles ();
		int					n = 0;

		if (mine.positioned)						r.setOwn (mine.role, mine.x, mine.y);
		else										r.setOwn (mine.role);

		// the mates: the other field players that said where they are lately, by name
		for (ItemCoordination c : players)			// in the order of the names (said is sorted)
		{
			if (c.robot.equals (me) || (n >= 2))	continue;
			SoccerRoles.Assignment	a = parts.get (c.robot);
			r.setMate (++n, c.robot, (a != null) ? a.role : null, c.x, c.y, c.quality);
		}
		r.set (now);
		linda.write (new Tuple (SoccerTuple.ROLES, r));
	}
}
