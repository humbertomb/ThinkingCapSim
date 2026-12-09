/*
 * (c) 2026 Humberto Martinez Barbera
 */

package tcrob.umu.soccer;

import java.awt.Color;

import javax.swing.SwingUtilities;

import tc.modules.Supervisor;
import tc.runtime.thread.ModuleConfig;
import tc.shared.linda.Linda;
import tc.shared.world.WMZone;
import tcapps.tcsimulator.simulator.Simulated;
import tcapps.tcsimulator.simulator.Simulator;
import tcapps.tcsimulator.simulator.objects.SimMobileObject;
import tcapps.tcsimulator.simulator.objects.SimObject;
import tcrob.umu.soccer.gui.SoccerRefereeWindow;
import tcrob.umu.soccer.gui.SoccerSounds;
import tcrob.umu.soccer.linda.ItemReferee;
import tcrob.umu.soccer.linda.ItemReferee.Events;
import tcrob.umu.soccer.linda.ItemReferee.GameStates;
import tcrob.umu.soccer.linda.SoccerTuple;
import tc.shared.linda.Tuple;

/**
 * The referee of a simulated soccer match, after the rules of the RoboCup
 * Four-Legged League of 2007: it looks at where the simulator really has the
 * ball and the robots, and at which robot touched the ball last, and decides.
 *
 * <ul>
 * <li>A goal is the whole ball inside a net (the zones NET1, NET2), scored by
 *     the team that attacks it: the red team owns the red net (Net1) and the
 *     blue team the blue one (Net2). A kick-off shot -- a ball that no robot
 *     has touched outside the centre circle since the kick-off, so it was shot
 *     from the kick-off itself -- is no goal.
 * <li>After a goal (or a kick-off shot) the play restarts: the game READY, in
 *     which the robots walk back to their start positions on their own
 *     (chaos.getStartPos), as the rules have it, and the ball put still at the
 *     centre on SET, once they are there (in READY they would knock it away).
 * <li>The whole ball out of the field (the zone FIELD) is a fault, and the ball
 *     is put back still where the rules say: out over a side line, on the
 *     throw-in line at the point it went out, one metre back towards the goal
 *     of the team that touched it last, never nearer than one metre to the
 *     ends; out over an end line, at the corner kick point when the defending
 *     team touched it last, on the halfway line (same side) when the attacking
 *     team did, one metre in from the end line when nobody knows.
 * <li>A robot wholly inside the area of a net (AREA1, AREA2) for more than
 *     {@link #AREA_TIME} is a fault unless it is the one robot that defends
 *     that net, the keeper of the team that owns it. The keepers are named in
 *     the settings (KEEPERS; BLUE-4 and RED-4 when they say nothing): each may
 *     be in the area and in the net of its team as long as it likes, and is
 *     never penalised for it.
 * <li>A game that goes nowhere -- every robot in it within {@link #STUCK_DIST}
 *     of where it was for {@link #STUCK_TIME}, pushing against each other or
 *     caught on something -- is stuck: the game is stopped (READY) and the
 *     robots put back at their start positions, clear of each other, with the
 *     ball at the centre, for a kick-off. With every robot but the keepers
 *     penalised it is not called; and when the keepers stand still the game
 *     moves on to the end of the first penalty ({@link #IDLE_TIME}).
 * <li>A keeper inside the net of its team (its centre in it) when the game is to
 *     be SET is put by hand at its start position.
 * <li>Which team kicks off is drawn at the start of the match, and after a goal
 *     (or a kick-off shot) it is the team the ball went in the net of. On SET,
 *     the first robot of the team that does not kick off (BLUE-1, RED-1:
 *     FIRSTS) has to be {@link #KICKOFF_DIST} from the ball; if it is nearer,
 *     it is put by hand where it was across the field and {@link #KICKOFF_BACK}
 *     from the halfway line, in its own half.
 * <li>A robot that is not in its own half of the field when the game is to be
 *     SET (its centre on the other side of the halfway line) is put back in its
 *     half, where it was across the field and {@link #OFFSIDE_BACK} of the way
 *     from the halfway line to its end line, and told it is PENALIZED for it;
 *     but it is not out of the game for {@link #PENALTY_TIME}: the SET that
 *     follows puts it back in, and it plays from there.
 * </ul>
 * Each is decided once, when it happens, and not again until the ball or the
 * robot has left where it was. The robot that touched the ball last is named
 * in every decision about the ball.
 *
 * Which team a robot is on is said by name (ROBOTS1, ROBOTS2), or by its
 * description (its team, V3DTEAM: RED or BLUE), or, failing both, taken from
 * the half of the field it is first seen in: the one with the red net is the
 * red team's. Everything about a robot goes by its team: the net and the area
 * it defends, the half it belongs in, and where it serves a penalty.
 *
 * It runs the game as the game controller of the league does, through the
 * states of {@link GameStates}: INITIAL the moment it starts, and then, once the
 * execution runs, READY after {@link #WAIT_INITIAL}, SET after {@link #WAIT_READY}
 * (or as soon as all the robots stand still in their own halves, see {@link #settled})
 * and PLAYING after {@link #WAIT_SET}; after a goal (or a kick-off shot) READY
 * again, and SET and PLAYING after it. The
 * clock of the match stops with READY and goes on with PLAYING; the execution's
 * START and STOP run and hold it only while the game is PLAYING. When the clock
 * runs out the game is FINISHED.
 *
 * Every state and every decision is written to the Linda space as an
 * {@link ItemReferee} (tuple REFEREE), which is what the controllers of the
 * robots read (chaos.getGameState).
 *
 * It needs the simulator ({@link Simulated}), which the execution gives it when
 * the architecture runs in one; the world it reads the zones from is the
 * simulator's. With local graphics it opens the referee's window
 * ({@link SoccerRefereeWindow}).
 *
 * <pre>
 *   BALL        the animated object that is the ball (ball)
 *   FIELD       the zone of the field (Field); a world with no such zone and the
 *               field in two halves, one of each net (Net1Field, Net2Field), has
 *               the two of them together as the field
 *   NET1, NET2  the zones inside the nets, where a ball is a goal (Net1Inside, Net2Inside)
 *   AREA1, AREA2  the areas of the nets, where only the keeper may be (Net1Area, Net2Area)
 *   TEAM1, TEAM2  what the teams are called (Red, Blue)
 *   ARENA       the zone of the whole floor, up to the walls (Arena): the band of it
 *               beyond each end of the field is where the name of the team of that
 *               end is written in the 3D view (see nameBand)
 *   ROBOTS1, ROBOTS2  the robots of each team, by name, comma separated (by default, by the half they start in)
 *   THROWIN     how far in from the side line the throw-in line is [m] (0.5)
 *   CORNER      how far in from the end line the corner kick point is, on the throw-in line [m] (0.65)
 *   CIRCLE      the radius of the centre circle [m] (0.18)
 *   DURATION    the match, in seconds (600)
 * </pre>
 */
public class SoccerRefereeSimul extends Supervisor implements Simulated
{
	static public final Color		C_TEAM1		= new Color (200, 30, 30);
	static public final Color		C_TEAM2		= new Color (30, 70, 200);

	/** How long the game stays in INITIAL before READY [ms]: the robots get going. */
	static public final long		WAIT_INITIAL	= 3000;
	/** How long it stays in READY before SET at most [ms]: the robots walk to their start positions (30 s, as the rules have it). */
	static public final long		WAIT_READY		= 30000;
	/** How far a robot may wander and still be standing on a position (m): it may turn, and shuffle that much. */
	static public final double		STILL_DIST		= 0.10;
	/** How long it has to stay so to be standing (ms). */
	static public final long		STILL_TIME		= 2000;
	/** How long it stays in SET before PLAYING [ms]. */
	static public final long		WAIT_SET		= 1000;

	/** The rules: one metre back from where the ball went out, and never nearer than one metre to the ends. */
	static public final double		BACK		= 1.0;
	static public final double		END_MARGIN	= 1.0;

	protected Simulator				sim;
	protected String				ballName;
	protected String				fieldName;
	protected String				arenaName;
	protected String[]				netNames	= new String[2];
	protected String[]				areaNames	= new String[2];
	protected String[]				teamNames	= new String[2];
	/**
	 * The start points of the world, by team: each team has a block of
	 * {@link #TEAM_STARTS} of them, the blue team the first (START_1..START_7)
	 * and the red one the next (START_8..START_14). In its block, the first ones
	 * are where its robots start and, from {@link #PENALTY_START} on,
	 * {@link #PENALTY_POINTS} where they serve their penalties: the n-th robot of
	 * the team (in the order of the simulator) at the n-th of them, and round
	 * again if there are more robots than points. A world with no block for the
	 * red team has its penalty points where the ones of the blue team would be
	 * with the field turned half round.
	 */
	static public final int			TEAM_STARTS		= 7;
	static public final int			PENALTY_START	= 4;
	static public final int			PENALTY_POINTS	= 3;
	/**
	 * The keepers, by name, when the settings do not say otherwise (KEEPERS):
	 * BLUE-4 and RED-4. The keeper of a team may be in the area and in the net of
	 * its own team as long as it likes.
	 */
	static public final String		KEEPERS		= "BLUE-4, RED-4";
	/**
	 * The first robots of each team, by name, when the settings do not say
	 * otherwise (FIRSTS): BLUE-1 and RED-1. On SET, the first robot of the team
	 * that does not kick off has to be more than {@link #KICKOFF_DIST} from the
	 * ball, and is put there when it is not.
	 */
	static public final String		FIRSTS		= "BLUE-1, RED-1";
	/** How far from the ball the first robot of the team that does not kick off stands on SET (m). */
	static public final double		KICKOFF_DIST	= 2.0;
	/** And how far from the halfway line, in its own half, it is put when it is nearer (m). */
	static public final double		KICKOFF_BACK	= 2.0;
	/** The teams, as the referee numbers them: the red one owns Net1, the blue one Net2. */
	static public final int			RED				= 0;
	static public final int			BLUE			= 1;
	/** How far back into its half a robot out of it on SET is put: this part of the way from the halfway line to its end line. */
	static public final double		OFFSIDE_BACK	= 3.0 / 5.0;
	/**
	 * How far apart the referee puts two robots, centre to centre: this many
	 * times the diameter of the larger of them. Where a robot is to be put is
	 * moved, the least it has to, until it is that far from every other one.
	 */
	static public final double		SPACING		= 1.5;
	/** How the search for such a place steps (part of the diameter of the robot), and how many steps out it goes at most. */
	static public final double		SPACING_STEP	= 0.25;
	static public final int			SPACING_RINGS	= 60;
	/**
	 * The game is stuck when every robot in it (the penalised ones are out of it)
	 * has stayed within {@link #STUCK_DIST} of where it was for {@link #STUCK_TIME}
	 * while PLAYING: they are pushing against each other, or caught on something,
	 * and the play goes nowhere. The game is stopped and the robots put back at
	 * their start positions, for a kick-off.
	 */
	static public final double		STUCK_DIST	= 0.15;
	static public final long		STUCK_TIME	= 15000;
	/**
	 * With every robot but the keepers penalised, and the keepers standing still
	 * (within {@link #STUCK_DIST} for this long [ms], or no keepers at all), the
	 * game is moved on to the end of the first penalty: the clock of the match
	 * jumps by what was left of it, that robot is back in the game, and the
	 * others have that much less to serve. Nothing would happen in between: it is
	 * only so that the match is not watched standing still.
	 */
	static public final long		IDLE_TIME	= 3000;
	/** How long a penalised robot is out of the game [ms] (the standard penalty of the 2007 rules). */
	static public final long		PENALTY_TIME	= 30000;

	protected String[][]			teamRobots	= new String[2][];		// by name, when the settings say; null for by the half they start in
	protected String[]				keeperNames;						// the keepers by name (KEEPERS)
	protected String[]				firstNames;							// the first robot of each team by name (FIRSTS)
	protected int					kickoffTeam	= -1;					// the team that kicks off next (RED, BLUE), -1 before the draw
	protected Boolean[]				keeper		= new Boolean[Simulator.MAX_ROBOTS];	// whether each robot is the keeper of its team (null: not looked at yet)
	protected double				throwIn;				// the throw-in line, in from the side line [m]
	protected double				corner;					// the corner kick point, in from the end line [m]
	protected double				circle;					// the centre circle [m]

	// What is decided and kept
	protected final int[]			score		= new int[2];
	protected int					faults;

	// Where the ball and the robots were last seen, to decide once on each thing that happens
	protected Boolean				inField;				// null: not looked at yet
	protected Boolean[]				inNet		= new Boolean[2];
	protected boolean				kickoff		= true;		// since the last kick-off no robot has touched the ball outside the centre circle
	protected long					touchSeen;				// the last touch of the ball looked at (its time), to see the new ones
	protected int[]					teamOf		= new int[Simulator.MAX_ROBOTS];		// the team of each robot, -1 while not known
	protected long[][]				inArea		= new long[Simulator.MAX_ROBOTS][2];		// since when each robot is wholly in each area [ms of the system]; 0 when it is not
	protected boolean[][]			areaFault	= new boolean[Simulator.MAX_ROBOTS][2];	// whether its stay there was called already
	protected boolean[][]			robotInNet	= new boolean[Simulator.MAX_ROBOTS][2];	// whether each robot touches the inside of each net (called at once, once per entry)
	/** How long a robot may be wholly inside the area of a net it has no business in before it is a fault [ms]. */
	static public final long		AREA_TIME	= 3000;
	protected long[]				penalty		= new long[Simulator.MAX_ROBOTS];		// when the penalty of each robot ends [ms of the system], 0 for none
	protected double[][]			still		= new double[Simulator.MAX_ROBOTS][];	// where each robot has been standing in READY {x, y, since [ms of the system]}, null: not yet looked at
	protected double[][]			stuck		= new double[Simulator.MAX_ROBOTS][];	// where each robot has been in PLAYING without getting anywhere {x, y, since}, null: not yet looked at
	protected boolean[]				pending		= new boolean[Simulator.MAX_ROBOTS];		// robots about to be put somewhere else: where they are now is no matter

	protected SoccerRefereeWindow	win;

	// The game, as the game controller runs it
	protected volatile GameStates	state		= GameStates.INITIAL;
	protected long					stateSince;				// when the state was entered [ms of the system]
	protected Tuple					rtuple;					// what the referee says (REFEREE)

	public SoccerRefereeSimul (ModuleConfig config, Linda linda)
	{
		super (config, linda);
	}

	protected void initialise (ModuleConfig cfg)
	{
		super.initialise (cfg);

		ballName		= cfg.get ("BALL", "ball");
		fieldName		= cfg.get ("FIELD", "Field");
		arenaName		= cfg.get ("ARENA", "Arena");
		netNames[0]		= cfg.get ("NET1", "Net1Inside");
		netNames[1]		= cfg.get ("NET2", "Net2Inside");
		areaNames[0]	= cfg.get ("AREA1", "Net1Area");
		areaNames[1]	= cfg.get ("AREA2", "Net2Area");
		teamNames[0]	= cfg.get ("TEAM1", "Red");
		teamNames[1]	= cfg.get ("TEAM2", "Blue");
		teamRobots[0]	= names (cfg.get ("ROBOTS1"));
		teamRobots[1]	= names (cfg.get ("ROBOTS2"));
		keeperNames		= names (cfg.get ("KEEPERS", KEEPERS));
		firstNames		= names (cfg.get ("FIRSTS", FIRSTS));
		throwIn			= cfg.getDouble ("THROWIN", 0.5);
		corner			= cfg.getDouble ("CORNER", 0.65);
		circle			= cfg.getDouble ("CIRCLE", 0.18);
		java.util.Arrays.fill (teamOf, -1);
		rtuple			= new Tuple (SoccerTuple.REFEREE, null);

		// the game starts the moment the referee does, and nothing else for a while;
		// and which team kicks off is drawn
		enter (GameStates.INITIAL, -1);
		drawKickoff ();

		if (localgfx)			open_gfx ();
	}

	/** The window of the referee: the score, the clock and what it decides. */
	protected void open_gfx ()
	{
		SwingUtilities.invokeLater (new Runnable ()
		{
			public void run ()
			{
				if (win != null)		return;
				win	= new SoccerRefereeWindow (hostFrame (), SoccerRefereeSimul.this);
				win.setVisible (true);
			}
		});
	}

	/** The simulator this referee looks at; its world is the one the zones are read from. */
	public void simulator (Simulator sim)
	{
		this.sim	= sim;
		if ((world == null) && (sim != null))		world = sim.getWorld ();
	}

	protected void close_gfx ()
	{
		dispose_window (win);
		win	= null;
	}

	/* ------------------------------------------------------------------ */
	/* What is kept                                                        */
	/* ------------------------------------------------------------------ */

	/** The goals of a team (0 or 1). */
	public int						score (int team)	{ return score[team]; }
	/** How many faults there have been. */
	public int						faults ()			{ return faults; }
	public String					teamName (int team)	{ return teamNames[team]; }
	public Color					teamColor (int team){ return (team == 0) ? C_TEAM1 : C_TEAM2; }

	/** The state of the game, as the game controller has it. */
	public GameStates				state ()			{ return state; }

	/** How long is left [ms] before INITIAL, READY or SET gives way to the next state on its own; -1 in the others. */
	public long stateLeft ()
	{
		long		wait;

		switch (state)
		{
		case INITIAL:		wait = WAIT_INITIAL;	break;
		case READY:			wait = WAIT_READY;		break;
		case SET:			wait = WAIT_SET;		break;
		default:			return -1;
		}
		return Math.max (0L, wait - (System.currentTimeMillis () - stateSince));
	}

	/** How long a robot has left of its penalty [ms], or -1 when it is not penalised. */
	public long penaltyLeft (int robot)
	{
		if ((robot < 0) || (robot >= penalty.length) || (penalty[robot] == 0))		return -1;
		return Math.max (0L, penalty[robot] - System.currentTimeMillis ());
	}

	/** How many robots the referee can keep track of. */
	public int maxRobots ()								{ return penalty.length; }

	/** The name of a robot, as the simulator has it (AIBO-1, say). */
	public String robotName (int robot)					{ return name (robot); }

	/** The team of a robot (0 or 1), or -1 while it is not known. */
	public int teamOf (int robot)
	{
		return ((robot >= 0) && (robot < teamOf.length)) ? teamOf[robot] : -1;
	}

	protected void restart ()
	{
		score[0]	= 0;
		score[1]	= 0;
		faults		= 0;
		forget ();
		enter (GameStates.INITIAL, -1);
		drawKickoff ();
	}

	/** Which team kicks off at the start of the match, drawn. */
	protected void drawKickoff ()
	{
		kickoffTeam	= (Math.random () < 0.5) ? RED : BLUE;
		decide (Events.KICKOFF, kickoffTeam, null, -1, "Draw: " + teamNames[kickoffTeam] + " kicks off");
	}

	/** The team that kicks off next (RED, BLUE), -1 before the draw. */
	public int kickoffTeam ()							{ return kickoffTeam; }

	/* ------------------------------------------------------------------ */
	/* The game                                                            */
	/* ------------------------------------------------------------------ */

	/**
	 * The game goes from one state to the next: READY stops the clock of the
	 * match, PLAYING sets it going again (if the execution runs), FINISHED stops
	 * it for good. Whoever listens is told (REFEREE).
	 */
	protected void enter (GameStates s, int player)
	{
		state		= s;
		stateSince	= System.currentTimeMillis ();
		switch (s)
		{
		case SET:			pause ();		centreBall ();		offside ();		keepersOut ();		kickoffDistance ();		break;		// the robots are in place: the ball to the centre, those out of their half off it, a keeper in its net out of it, and the first of the team that does not kick off away from the ball
		case READY:			pause ();		java.util.Arrays.fill (still, null);		break;		// where they stand is looked at afresh
		case INITIAL:
		case FINISHED:		pause ();		break;
		case PLAYING:		if (running)	super.resume ();		java.util.Arrays.fill (stuck, null);		break;		// how they get on is looked at afresh
		default:
		}
		decide (Events.STATE, -1, null, player, "State " + s.name ());
		changed ();
	}

	/** The clock of the match runs only while the game is PLAYING, whatever the execution says. */
	protected void resume ()
	{
		if (state == GameStates.PLAYING)		super.resume ();
	}

	/** What the game does on its own: INITIAL, READY and SET each give way to the next after its wait. */
	protected void game ()
	{
		long	in = System.currentTimeMillis () - stateSince;

		switch (state)
		{
		case INITIAL:		if (in >= WAIT_INITIAL)		enter (GameStates.READY, -1);		break;
		case READY:			if ((in >= WAIT_READY) || settled ())		enter (GameStates.SET, -1);			break;
		case SET:			if (in >= WAIT_SET)			enter (GameStates.PLAYING, -1);		break;
		default:
		}
	}

	/**
	 * Whether all the robots are ready in READY, so the game need not wait for the
	 * whole of it to be SET: each in its own half of the field and standing on a
	 * position -- it may turn, and shuffle within {@link #STILL_DIST} of where it
	 * stopped -- for {@link #STILL_TIME}. What it is looked at is where each robot
	 * stands now, against where it stopped, every time this is asked.
	 */
	protected boolean settled ()
	{
		Simulator	s = sim;
		WMZone		field = zone (fieldName);
		long		now = System.currentTimeMillis ();
		boolean		all = true;
		int			seen = 0;

		if ((s == null) || (field == null))			return false;

		boolean		along = alongY (field);

		for (int r = 0; r < s.numrobots; r++)
		{
			if (s.MODEL[r] == null)					continue;

			double		x = s.MODEL[r].real_x, y = s.MODEL[r].real_y;
			double[]	at = still[r];

			seen++;
			if ((at == null) || (Math.hypot (x - at[0], y - at[1]) > STILL_DIST))
				still[r]	= at = new double[] { x, y, now };			// it moved: it stands here from now on, if it does
			if (now - at[2] < STILL_TIME)			all = false;		// not standing long enough yet

			if (teamOf[r] < 0)						teamOf[r] = team (r, x, y);
			if (teamOf[r] < 0)						{ all = false;	continue; }

			double		u = along ? (y - field.area.getCenterY ()) : (x - field.area.getCenterX ());

			if (u * goalSide (teamOf[r], field) < 0.0)		all = false;	// not in its own half
		}
		return all && (seen > 0);
	}

	/**
	 * Whether the game is stuck: every robot in it (not penalised) has been
	 * within {@link #STUCK_DIST} of where it was for {@link #STUCK_TIME} -- looked
	 * at against where each one was when it last got anywhere, every time this is
	 * asked.
	 */
	protected boolean stuck ()
	{
		Simulator	s = sim;
		long		now = System.currentTimeMillis ();
		boolean		all = true;
		int			seen = 0, players = 0;

		if (s == null)								return false;

		// with every robot but the keepers out of the game (penalised) there is no
		// game to get stuck: the clock runs, and how they get on is looked at afresh
		// once one of them is back
		for (int r = 0; r < s.numrobots; r++)
			if ((s.MODEL[r] != null) && (penalty[r] == 0) && !isKeeper (r))		players++;
		if (players == 0)
		{
			for (int r = 0; r < s.numrobots; r++)
				if (!isKeeper (r))					stuck[r] = null;
			moveOn (now);
			return false;
		}

		for (int r = 0; r < s.numrobots; r++)
		{
			if (s.MODEL[r] == null)					continue;
			if (penalty[r] != 0)					{ stuck[r] = null;	continue; }		// out of the game: not playing, so not stuck

			double		x = s.MODEL[r].real_x, y = s.MODEL[r].real_y;
			double[]	at = stuck[r];

			seen++;
			if ((at == null) || (Math.hypot (x - at[0], y - at[1]) > STUCK_DIST))
				stuck[r]	= at = new double[] { x, y, now };			// it got somewhere: it is looked at from here on
			if (now - at[2] < STUCK_TIME)			all = false;
		}
		return all && (seen > 0);
	}

	/**
	 * Every robot but the keepers is penalised: when the keepers (in the game)
	 * have been standing still for {@link #IDLE_TIME}, the game moves on to the end
	 * of the first penalty (see {@link #IDLE_TIME}). The penalties are served in
	 * full: what is skipped is skipped for all of them, and on the clock of the
	 * match, which never goes past its end.
	 */
	protected void moveOn (long now)
	{
		Simulator	s = sim;
		long		first = Long.MAX_VALUE, d;
		int			who = -1;

		for (int r = 0; r < s.numrobots; r++)
		{
			if ((s.MODEL[r] == null) || (penalty[r] != 0) || !isKeeper (r))		continue;

			double		x = s.MODEL[r].real_x, y = s.MODEL[r].real_y;
			double[]	at = stuck[r];

			if ((at == null) || (Math.hypot (x - at[0], y - at[1]) > STUCK_DIST))
				stuck[r]	= at = new double[] { x, y, now };			// it moved: still from here on, if it is
			if (now - at[2] < IDLE_TIME)			return;				// a keeper on the move: the game is on
		}
		for (int r = 0; r < s.numrobots; r++)
			if ((s.MODEL[r] != null) && (penalty[r] != 0) && (penalty[r] < first))		{ first = penalty[r];	who = r; }
		if (who < 0)								return;
		d	= first - now;
		if (remaining () >= 0)						d = Math.min (d, remaining ());
		if (d <= 0)									return;				// over now, or the match is
		for (int r = 0; r < s.numrobots; r++)
			if (penalty[r] != 0)					penalty[r] -= d;
		accumulated	+= d;
		for (int r = 0; r < s.numrobots; r++)
			if (isKeeper (r) && (stuck[r] != null))	stuck[r][2] = now;	// still from now on, as far as the next jump goes
		decide (Events.STATE, -1, null, -1, "Only keepers in play: clock +" + ((d + 500) / 1000) + " s, to the end of a penalty");
		changed ();
	}

	/**
	 * The game is stuck: it is stopped (READY, the clock does not run) and the
	 * robots are put back at their start positions -- clear of each other, see
	 * {@link #clearOf} -- with the ball at the centre, for a kick-off: SET and
	 * PLAYING follow as after a goal. A penalty is over with it, as with every
	 * kick-off.
	 */
	protected void gameStuck ()
	{
		Simulator	s = sim;

		forget ();
		decide (Events.GAME_STUCK, -1, null, -1, "GAME STUCK for " + (STUCK_TIME / 1000) + " s: robots to their starts, kick-off");
		java.util.Arrays.fill (pending, true);						// where they are now is where they are leaving
		for (int r = 0; r < s.numrobots; r++)
		{
			double[]	p = s.startPose (r);

			pending[r]	= false;
			if (s.MODEL[r] == null)						continue;
			if (p == null)								p = s.worldStart (r);
			if (p == null)								continue;

			double[]	at = clearOf (r, p[0], p[1], null);

			s.placeRobot (r, at[0], at[1], p[2]);
		}
		java.util.Arrays.fill (pending, false);
		centreBall ();
		enter (GameStates.READY, -1);
	}

	/** The clock ran out: the game is over. */
	protected void timeUp ()
	{
		decide (Events.TIME_UP, -1, null, -1, "Time is up");
		enter (GameStates.FINISHED, -1);
	}

	/**
	 * Something decided: said as every decision is ({@link #announce}) and written
	 * to the Linda space with the state of the game, whom it concerns and the
	 * score, for the robots to read.
	 */
	protected void decide (Events event, int team, int robot, String text)
	{
		decide (event, team, (robot >= 0) ? robot (robot) : null, robot, text);
	}

	protected void decide (Events event, int team, String robot, int player, String text)
	{
		decide (event, team, robot, player, text, state);
	}

	/**
	 * The same, saying a state other than the game's: what one player is in
	 * (PENALIZED, and the game's own when it comes back), for that player alone.
	 */
	protected void decide (Events event, int team, String robot, int player, String text, GameStates st)
	{
		ItemReferee		item = new ItemReferee ();

		text	= brief (text);
		announce (text, cue (event, st, player));
		item.setState (st, player);
		item.setEvent (event, team, robot, text);
		item.setScore (score[0], score[1], elapsed ());
		item.kickoff	= kickoffTeam;
		item.set (System.currentTimeMillis ());
		if (linda != null)
		{
			rtuple.value	= item;					// a new item every time: a shared space hands the reader the very object
			linda.write (rtuple);
		}
	}

	/** Nothing is remembered of where the ball and the robots were: the play starts afresh, at a kick-off. */
	protected void forget ()
	{
		inField		= null;
		inNet[0]	= null;
		inNet[1]	= null;
		kickoff		= true;
		for (long[] a : inArea)			{ a[0] = 0;	a[1] = 0; }
		for (boolean[] a : areaFault)	{ a[0] = false;	a[1] = false; }
		for (boolean[] a : robotInNet)	{ a[0] = false;	a[1] = false; }
		java.util.Arrays.fill (penalty, 0L);						// a kick-off puts everyone back in the game
	}

	/* ------------------------------------------------------------------ */
	/* Refereeing                                                          */
	/* ------------------------------------------------------------------ */

	protected void supervise (long ctime)
	{
		teams ();
		game ();
		if (state != GameStates.PLAYING)			return;		// nothing is judged until the game is on

		penalties ();
		robots ();
		if (stuck ())								{ gameStuck ();		return; }

		SimObject	ball = ball ();
		WMZone		field = zone (fieldName);

		if ((ball == null) || (field == null))		return;

		double		x = ball.odesc.pos.x (), y = ball.odesc.pos.y (), r = ball.radius;

		// the kick-off is over once a robot touches the ball with the whole of it
		// outside the centre circle: what is shot from inside it is a kick-off shot
		long		touch = (ball instanceof SimMobileObject) ? ((SimMobileObject) ball).touchedAt : 0;

		if (touch != touchSeen)
		{
			touchSeen	= touch;
			if (kickoff && (Math.hypot (x - field.area.getCenterX (), y - field.area.getCenterY ()) > circle + r))
				kickoff	= false;
		}

		// in a net, the whole of it: a goal for the team that attacks it, once, when it gets in
		for (int net = 0; net < 2; net++)
		{
			WMZone		z = zone (netNames[net]);

			if (z == null)							continue;

			Boolean		in = Boolean.valueOf (z.area.contains (x - r, y - r, 2 * r, 2 * r));

			if ((inNet[net] != null) && !inNet[net].booleanValue () && in.booleanValue ())
			{
				int		team = 1 - net;				// the red team owns the red net (Net1): a ball in it is the blue team's goal

				if (kickoff)
					decide (Events.KICKOFF_SHOT, lastTeam (ball), lastRobot (ball),
							"NO GOAL: kick-off shot into the " + teamNames[net] + " net" + toucher (ball));
				else
				{
					score[team]++;
					decide (Events.GOAL, team, lastRobot (ball),
							"GOAL " + teamNames[team] + toucher (ball) + ": " + teamNames[0] + " " + score[0] + " - " + score[1] + " " + teamNames[1]);
					changed ();
				}
				kickOff (ball, field, net);			// the team that owns the net it went in kicks off
				return;
			}
			inNet[net]	= in;
		}

		// the whole ball out of the field: a fault, once, when it leaves, and the ball
		// put back still where the rules say
		Boolean		on = Boolean.valueOf (field.area.intersects (x - r, y - r, 2 * r, 2 * r));

		if ((inField != null) && inField.booleanValue () && !on.booleanValue ())
		{
			double[]	back = putBack (ball, field, x, y);

			faults++;
			place (ball, back[0], back[1]);
			decide (Events.BALL_OUT, lastTeam (ball), lastRobot (ball),
					"OUT " + (sideOut (field, x, y) ? "side" : "end") + toucher (ball) + ": ball to (" + fmt (back[0]) + ", " + fmt (back[1]) + ") #" + faults);
			on	= Boolean.TRUE;								// it is in the field again, and nothing to say about it
		}
		inField	= on;
	}

	/**
	 * Where a ball that went out is put back, after the rules. Out over a side
	 * line: on the throw-in line, at the point it went out moved one metre back
	 * towards the goal of the team that touched it last, and never nearer than a
	 * metre to the ends. Out over an end line: at the corner kick point when the
	 * team that defends that end touched it last, on the halfway line when the
	 * other team did, and a metre in from the end when nobody knows; on the side
	 * the ball went out either way.
	 */
	protected double[] putBack (SimObject ball, WMZone field, double x, double y)
	{
		boolean		alongY = alongY (field);					// the nets are at the ends of the y axis (or of the x axis)
		double		cu = alongY ? field.area.getCenterY () : field.area.getCenterX ();	// along the field, towards the nets
		double		cv = alongY ? field.area.getCenterX () : field.area.getCenterY ();	// across it
		double		halfU = (alongY ? field.area.getHeight () : field.area.getWidth ()) / 2.0;
		double		halfV = (alongY ? field.area.getWidth () : field.area.getHeight ()) / 2.0;
		double		u = (alongY ? y : x) - cu, v = (alongY ? x : y) - cv;
		int			last = lastTeam (ball);
		double		pu, pv;

		pv	= Math.signum (v == 0.0 ? 1.0 : v) * (halfV - throwIn);		// the throw-in line, on the side the ball went out
		if (sideOut (field, x, y))
		{
			pu	= u;
			if (last >= 0)		pu += BACK * goalSide (last, field);	// back towards the goal of the team that touched it last
			pu	= Math.max (-(halfU - END_MARGIN), Math.min (halfU - END_MARGIN, pu));
		}
		else
		{
			double	end = Math.signum (u);							// which end it went out over
			int		defender = (end == goalSide (0, field)) ? 0 : 1;	// the team whose net is at that end

			if (last < 0)					pu = end * (halfU - END_MARGIN);
			else if (last == defender)		pu = end * (halfU - corner);
			else							pu = 0.0;
		}
		return alongY ? new double[] { cv + pv, cu + pu } : new double[] { cu + pu, cv + pv };
	}

	/** Whether a ball at (x, y) is out over a side line (as against an end line, past the nets). */
	protected boolean sideOut (WMZone field, double x, double y)
	{
		boolean		alongY = alongY (field);
		double		du = alongY ? Math.abs (y - field.area.getCenterY ()) - field.area.getHeight () / 2.0
								: Math.abs (x - field.area.getCenterX ()) - field.area.getWidth () / 2.0;
		double		dv = alongY ? Math.abs (x - field.area.getCenterX ()) - field.area.getWidth () / 2.0
								: Math.abs (y - field.area.getCenterY ()) - field.area.getHeight () / 2.0;

		return dv > du;											// further out across the field than along it
	}

	/** Whether the nets are at the ends of the y axis of the field (else of the x axis). */
	protected boolean alongY (WMZone field)
	{
		WMZone		n = zone (netNames[0]);

		if (n == null)		return field.area.getHeight () >= field.area.getWidth ();
		return Math.abs (n.area.getCenterY () - field.area.getCenterY ()) >= Math.abs (n.area.getCenterX () - field.area.getCenterX ());
	}

	/**
	 * Where the name of a team (0 or 1) may be written on the floor: the band of
	 * the arena (ARENA) beyond the end line of the half of the team, from that
	 * line to the end of the arena, and, across, as wide as the field -- or, when
	 * the net of the team stands in the band, the part of it on one side of the
	 * net: the side with no object of the world on it (a banner, say), else the
	 * wider. {centre x, centre y, width, height} (m, the width along x); null when
	 * the world has no field or no arena, or there is no room.
	 */
	public double[] nameBand (int team)
	{
		WMZone		field = zone (fieldName), arena = zone (arenaName), net = zone (netNames[team]);

		if ((field == null) || (arena == null) || ((team != 0) && (team != 1)))		return null;
		boolean		along = alongY (field);
		double		end = goalSide (team, field);
		java.awt.geom.Rectangle2D	f = field.area, a = arena.area;

		// along the field (u): from the end line to the end of the arena
		double		u0 = along ? ((end > 0) ? f.getMaxY () : f.getMinY ()) : ((end > 0) ? f.getMaxX () : f.getMinX ());
		double		u1 = along ? ((end > 0) ? a.getMaxY () : a.getMinY ()) : ((end > 0) ? a.getMaxX () : a.getMinX ());
		if ((u1 - u0) * end <= 0.0)		return null;
		double		ulo = Math.min (u0, u1), uhi = Math.max (u0, u1);

		// across it (v): the width of the field, but for the net, when it is in the band
		double		v0 = along ? f.getMinX () : f.getMinY (), v1 = along ? f.getMaxX () : f.getMaxY ();
		double[][]	sides = { { v0, v1 } };
		if (net != null)
		{
			java.awt.geom.Rectangle2D	n = net.area;
			double	nu0 = along ? n.getMinY () : n.getMinX (), nu1 = along ? n.getMaxY () : n.getMaxX ();
			double	nv0 = along ? n.getMinX () : n.getMinY (), nv1 = along ? n.getMaxX () : n.getMaxY ();
			if ((nu1 > ulo) && (nu0 < uhi) && (nv1 > v0) && (nv0 < v1))
				sides = new double[][] { { v0, Math.max (v0, nv0) }, { Math.min (v1, nv1), v1 } };
		}
		double[]	best = null;
		boolean		bestFree = false;
		for (double[] sd : sides)
		{
			if (sd[1] - sd[0] <= 0.0)		continue;
			boolean		free = true;
			if (world != null)
				for (tc.shared.world.WMObject o : world.objects ())
				{
					double	ou = along ? o.pos.y () : o.pos.x (), ov = along ? o.pos.x () : o.pos.y ();
					if ((ou > ulo) && (ou < uhi) && (ov > sd[0]) && (ov < sd[1]))		free = false;
				}
			if ((best == null) || (free && !bestFree) || ((free == bestFree) && ((sd[1] - sd[0]) > (best[1] - best[0]))))
			{
				best		= sd;
				bestFree	= free;
			}
		}
		if (best == null)		return null;
		double		cu = (ulo + uhi) / 2.0, cv = (best[0] + best[1]) / 2.0, du = uhi - ulo, dv = best[1] - best[0];
		return along ? new double[] { cv, cu, dv, du } : new double[] { cu, cv, du, dv };
	}

	/** Which end of the field (+1 or -1, along it) the net of a team is at. */
	protected double goalSide (int team, WMZone field)
	{
		WMZone		n = zone (netNames[team]);

		if (n == null)		return (team == 0) ? 1.0 : -1.0;
		return alongY (field) ? Math.signum (n.area.getCenterY () - field.area.getCenterY ())
							  : Math.signum (n.area.getCenterX () - field.area.getCenterX ());
	}

	/**
	 * A goal or a kick-off shot: the kick-off on, and the game READY (the clock
	 * stops), to be SET and PLAYING again after the waits. The robots are not
	 * moved: READY is theirs to walk back to their start positions in, as the
	 * rules have it; the ball goes to the centre on SET (see {@link #centreBall}).
	 */
	protected void kickOff (SimObject ball, WMZone field, int team)
	{
		forget ();
		kickoffTeam	= team;
		decide (Events.KICKOFF, team, null, -1, "Kick-off " + teamNames[team] + ": robots to their starts, ball to the centre on SET");
		enter (GameStates.READY, -1);
	}

	/**
	 * The ball to the centre of the field, still: done on entering SET, once the
	 * robots have walked to their start positions, and not before -- in READY
	 * they are still on the move and would knock it away.
	 */
	protected void centreBall ()
	{
		SimObject	ball = ball ();
		WMZone		field = zone (fieldName);

		if ((ball != null) && (field != null))		place (ball, field.area.getCenterX (), field.area.getCenterY ());
	}

	/** Puts the ball somewhere, still. */
	protected void place (SimObject ball, double x, double y)
	{
		int		i = index (ball);

		if ((sim != null) && (i >= 0))		sim.placeObject (i, x, y, ball.odesc.a);
	}

	/**
	 * The robots: each is put on a team the first time it is seen, and one wholly
	 * inside the area of a net (the disc of its radius, all of it) for more than
	 * {@link #AREA_TIME} is a fault unless it is the keeper of the team that owns
	 * the net -- the one robot of that team allowed there, the first one in; a
	 * second one of the same team is a fault as well. A robot with a foot over
	 * the line is not in, and one that goes through and out again in time is
	 * left alone: a match with faults at every touch of the area is no match.
	 * The inside of the net is another matter: a robot that gets into it at all
	 * (any part of its disc over the zone), keeper or not, is a fault at once --
	 * otherwise one could cross the area in less than the time allowed and end
	 * up in the goal.
	 */
	protected void robots ()
	{
		Simulator	s = sim;

		if (s == null)								return;
		for (int r = 0; r < s.numrobots; r++)
		{
			if (s.MODEL[r] == null)					continue;

			double		x = s.MODEL[r].real_x, y = s.MODEL[r].real_y;
			double		rr = (s.RDESC[r] != null) ? s.RDESC[r].RADIUS : 0.0;

			if (teamOf[r] < 0)						teamOf[r] = team (r, x, y);
			for (int net = 0; net < 2; net++)
			{
				Boolean		in = wholeIn (areaNames[net], x, y, rr);
				Boolean		net_ = touches (netNames[net], x, y, rr);
				long		now = System.currentTimeMillis ();

				// the keeper in the area and the net of its own team: where it plays
				if ((teamOf[r] == net) && isKeeper (r))
				{
					robotInNet[r][net]	= false;
					inArea[r][net]		= ((in != null) && in.booleanValue ()) ? Math.max (1L, inArea[r][net]) : 0L;	// in, for keeperIn
					areaFault[r][net]	= false;
					continue;
				}

				// into the net itself, however little: a fault at once, whoever it is
				if ((net_ != null) && net_.booleanValue ())
				{
					if (!robotInNet[r][net])
					{
						robotInNet[r][net]	= true;
						faults++;
						decide (Events.ILLEGAL_DEFENDER, teamOf[r], r, "FAULT " + robot (r) + ": in the " + teamNames[net] + " net"
								+ penalize (r) + " #" + faults);
						expel (r);
						inArea[r][net]	= 0;
						areaFault[r][net]	= false;
						continue;
					}
				}
				else								robotInNet[r][net] = false;
				if (in == null)						continue;
				if (!in.booleanValue ())			{ inArea[r][net] = 0;	areaFault[r][net] = false;	continue; }
				if (inArea[r][net] == 0)			inArea[r][net] = now;						// just in: the clock of its stay starts
				if (!areaFault[r][net] && (now - inArea[r][net] >= AREA_TIME))
				{
					String	who = robot (r);

					areaFault[r][net]	= true;										// called once per stay

					if (teamOf[r] != net)			// not of the team that owns the net: it has no business there
					{
						faults++;
						decide (Events.ILLEGAL_DEFENDER, teamOf[r], r, "FAULT " + who + ": " + (AREA_TIME / 1000) + " s in " + teamNames[net] + " area"
								+ penalize (r) + " #" + faults);
						expel (r);
					}
					else if (keeperIn (net, r))		// of the team, but the keeper is in already
					{
						faults++;
						decide (Events.ILLEGAL_DEFENDER, teamOf[r], r, "FAULT " + who + ": 2 keepers in " + teamNames[net] + " area"
								+ penalize (r) + " #" + faults);
						expel (r);
					}
				}
			}
		}
	}

	/**
	 * What a decision sounds like (SoccerSounds): the whistle of a kick-off when
	 * the game goes PLAYING, a short one at a fault of a player or the ball out,
	 * a whistle and applause at a goal, the whistles of the end and the applause
	 * when the time is up; nothing else.
	 */
	protected String cue (Events event, GameStates st, int player)
	{
		switch (event)
		{
		case STATE:				return ((st == GameStates.PLAYING) && (player < 0)) ? SoccerSounds.START : null;
		case GOAL:				return SoccerSounds.GOAL;
		case ILLEGAL_DEFENDER:
		case GAME_STUCK:
		case BALL_OUT:
		case KICKOFF_SHOT:		return SoccerSounds.FAULT;
		case TIME_UP:			return SoccerSounds.END;
		default:				return null;
		}
	}

	/**
	 * A robot penalised is taken off the pitch: to the penalty point of its team
	 * that falls to it ({@link #penaltyPoint}; the first blue robot to START_5,
	 * the first red one to START_12), standing as that point says, and clear of
	 * the others. What was done, for the message of the fault; nothing when the
	 * world has no such point.
	 */
	protected String penalize (int r)
	{
		String		where = toPenaltyPoint (r);

		if (where == null)				return "";
		penalty[r]	= System.currentTimeMillis () + PENALTY_TIME;
		return ", to " + where + " " + (PENALTY_TIME / 1000) + " s";
	}

	/** Which robot of its team a robot is (0 the first, in the order of the simulator), or -1 when its team is not known. */
	protected int playerOf (int r)
	{
		Simulator	s = sim;
		int			n = 0;

		if ((s == null) || (teamOf[r] < 0))		return -1;
		for (int k = 0; k < r; k++)
			if ((s.MODEL[k] != null) && (teamOf[k] == teamOf[r]))		n++;
		return n;
	}

	/**
	 * Where a robot serves a penalty, {x, y, heading, number of the start point}
	 * (see {@link #TEAM_STARTS}), or null when the world has no such point. A
	 * robot of a team not known yet goes where the blue ones would, by its number
	 * in the simulator.
	 */
	protected double[] penaltyPoint (int r)
	{
		Simulator	s = sim;
		int			team = teamOf[r], n = playerOf (r);
		int			k = PENALTY_START + (((n < 0) ? r : n) % PENALTY_POINTS);
		double[]	p;

		if (s == null)							return null;
		if (team == RED)
		{
			p	= s.worldStart (TEAM_STARTS + k);
			if (p != null)						return new double[] { p[0], p[1], p[2], TEAM_STARTS + k + 1 };
			p	= s.worldStart (k);				// no block of its own: the blue one, turned half round
			return (p == null) ? null : new double[] { -p[0], -p[1], p[2] + Math.PI, -1 };
		}
		p	= s.worldStart (k);
		return (p == null) ? null : new double[] { p[0], p[1], p[2], k + 1 };
	}

	/** A robot to where the penalised ones go (see {@link #penalize}); false when the world has no such point. */
	protected String toPenaltyPoint (int r)
	{
		Simulator	s = sim;
		double[]	p = penaltyPoint (r);

		if (p == null)					return null;
		// clear of the others, and off the pitch as the point is
		double		rr = radius (r);
		boolean		off = !Boolean.TRUE.equals (touches (fieldName, p[0], p[1], rr));
		double[]	at = clearOf (r, p[0], p[1], (px, py) -> !off || !Boolean.TRUE.equals (touches (fieldName, px, py, rr)));
		s.placeRobot (r, at[0], at[1], p[2]);
		return (p[3] > 0) ? "START_" + (int) p[3] : "(" + fmt (at[0]) + ", " + fmt (at[1]) + ")";
	}

	/** The radius of a robot (m), as its description says (0 when it says none). */
	protected double radius (int r)
	{
		Simulator	s = sim;

		return ((s != null) && (s.RDESC[r] != null)) ? Math.max (0.0, s.RDESC[r].RADIUS) : 0.0;
	}

	/** Whether there is room for a robot at a place: inside the world, and touching none of its walls. */
	protected boolean room (int r, double x, double y)
	{
		double		rr = radius (r);
		double[]	b;

		if (world == null)								return true;
		b	= world.bounds ();
		if ((x - rr < b[0]) || (y - rr < b[1]) || (x + rr > b[2]) || (y + rr > b[3]))		return false;
		for (int i = 0; i < world.walls ().n (); i++)
			if (world.walls ().at (i).edge.segDistance (x, y) <= rr)		return false;
		return true;
	}

	/** Whether a robot put at a place would be far enough from every other one ({@link #SPACING}). */
	protected boolean clear (int r, double x, double y)
	{
		Simulator	s = sim;

		for (int j = 0; j < s.numrobots; j++)
		{
			if ((j == r) || (s.MODEL[j] == null) || pending[j])		continue;
			if (Math.hypot (s.MODEL[j].real_x - x, s.MODEL[j].real_y - y) <= SPACING * 2.0 * Math.max (radius (r), radius (j)))
				return false;
		}
		return true;
	}

	/**
	 * Where to put a robot that is to go to (x, y): there, when no other robot is
	 * nearer to it than {@link #SPACING} times the diameter of the larger of the
	 * two; and otherwise the nearest place that is so, looked for on rings
	 * around it, and that is also somewhere it may be put (<code>ok</code>; null
	 * for anywhere) and room for it inside the walls of the world ({@link #room}).
	 * When there is no such place, (x, y) itself.
	 */
	protected double[] clearOf (int r, double x, double y, java.util.function.BiPredicate<Double, Double> ok)
	{
		double		step = SPACING_STEP * 2.0 * Math.max (radius (r), 0.05);

		if (clear (r, x, y))							return new double[] { x, y };
		for (int k = 1; k <= SPACING_RINGS; k++)
		{
			double		rho = k * step;
			int			n = Math.max (8, (int) Math.ceil (2.0 * Math.PI * rho / step));

			for (int i = 0; i < n; i++)
			{
				double		a = 2.0 * Math.PI * i / n;
				double		px = x + rho * Math.cos (a), py = y + rho * Math.sin (a);

				if (((ok == null) || ok.test (px, py)) && room (r, px, py) && clear (r, px, py))
					return new double[] { px, py };
			}
		}
		return new double[] { x, y };
	}

	/** The team of each robot not known yet, from where it is first seen (where it starts, before it moves). */
	protected void teams ()
	{
		Simulator	s = sim;

		if (s == null)								return;
		for (int r = 0; r < s.numrobots; r++)
			if ((s.MODEL[r] != null) && (teamOf[r] < 0))
				teamOf[r] = team (r, s.MODEL[r].real_x, s.MODEL[r].real_y);
	}

	/**
	 * When the game is to be SET, the robots that are not in their own half of the
	 * field (their centre past the halfway line, towards the net of the other team)
	 * are put back in their half -- where they were across the field, and
	 * {@link #OFFSIDE_BACK} of the way from the halfway line to their end line,
	 * heading as they were -- and told they are PENALIZED for it, but without the
	 * time out of a penalty: the SET said right after (see {@link #enter}) puts
	 * them back in the game, and they play from there.
	 */
	protected void offside ()
	{
		Simulator	s = sim;
		WMZone		field = zone (fieldName);

		if ((s == null) || (field == null))			return;

		boolean		along = alongY (field);

		for (int r = 0; r < s.numrobots; r++)
		{
			if (s.MODEL[r] == null)					continue;

			double		x = s.MODEL[r].real_x, y = s.MODEL[r].real_y;

			if (teamOf[r] < 0)						teamOf[r] = team (r, x, y);
			if (teamOf[r] < 0)						continue;

			double		cu = along ? field.area.getCenterY () : field.area.getCenterX ();
			double		halfU = (along ? field.area.getHeight () : field.area.getWidth ()) / 2.0;
			double		u = (along ? y : x) - cu;
			double		side = goalSide (teamOf[r], field);			// towards its own net

			if (u * side >= 0.0)					continue;		// in its own half (or on the line)

			double		nu = cu + side * OFFSIDE_BACK * halfU;
			double		rr = radius (r);

			if (along)		y = nu;
			else			x = nu;
			// clear of the others, and still in its half and in the field
			double[]	at = clearOf (r, x, y, (px, py) ->
							(((along ? py : px) - cu) * side >= rr)
							&& (px - rr >= field.area.getMinX ()) && (px + rr <= field.area.getMaxX ())
							&& (py - rr >= field.area.getMinY ()) && (py + rr <= field.area.getMaxY ()));
			x	= at[0];
			y	= at[1];
			s.placeRobot (r, x, y, s.MODEL[r].real_a);
			decide (Events.STATE, teamOf[r], name (r), r, "PENALIZED " + robot (r) + ": out of its half, to (" + fmt (x) + ", " + fmt (y) + ")", GameStates.PENALIZED);
		}
	}

	/** Whether a robot is the first of its team: one of the ones named so (FIRSTS, {@link #FIRSTS} if the settings say nothing). */
	protected boolean isFirst (int r)
	{
		String		name = (sim != null) ? sim.robotName (r) : null;

		if ((name == null) || (firstNames == null))		return false;
		for (String n : firstNames)
			if (n.equalsIgnoreCase (name))				return true;
		return false;
	}

	/**
	 * When the game is to be SET, the first robot of the team that does not kick
	 * off ({@link #FIRSTS}) has to be more than {@link #KICKOFF_DIST} from the
	 * ball, which is at the centre by then. One that is not is put by hand where
	 * it was across the field and {@link #KICKOFF_BACK} from the halfway line, in
	 * its own half (and clear of the others).
	 */
	protected void kickoffDistance ()
	{
		Simulator	s = sim;
		WMZone		field = zone (fieldName);

		if ((s == null) || (field == null) || (kickoffTeam < 0))		return;

		boolean		along = alongY (field);
		double		cx = field.area.getCenterX (), cy = field.area.getCenterY ();

		for (int r = 0; r < s.numrobots; r++)
		{
			if ((s.MODEL[r] == null) || (teamOf[r] < 0) || (teamOf[r] == kickoffTeam) || !isFirst (r))		continue;

			double		x = s.MODEL[r].real_x, y = s.MODEL[r].real_y;

			if (Math.hypot (x - cx, y - cy) >= KICKOFF_DIST)		continue;

			double		side = goalSide (teamOf[r], field);			// towards its own net
			double		cu = along ? cy : cx;
			double		nu = cu + side * KICKOFF_BACK;

			if (along)		y = nu;
			else			x = nu;
			double[]	at = clearOf (r, x, y, (px, py) -> (((along ? py : px) - cu) * side >= KICKOFF_BACK - 1e-6)
							&& (Math.hypot (px - cx, py - cy) >= KICKOFF_DIST - 1e-6) && field.area.contains (px, py));
			s.placeRobot (r, at[0], at[1], s.MODEL[r].real_a);
			decide (Events.STATE, teamOf[r], name (r), r, robot (r) + " near the ball on SET: to (" + fmt (at[0]) + ", " + fmt (at[1]) + ")");
		}
	}

	/**
	 * When the game is to be SET, a keeper inside the net of its team (its centre
	 * in it) is put by hand at its start position, clear of the others: the play
	 * does not start with it in the goal.
	 */
	protected void keepersOut ()
	{
		Simulator	s = sim;

		if (s == null)								return;
		for (int r = 0; r < s.numrobots; r++)
		{
			if ((s.MODEL[r] == null) || (teamOf[r] < 0) || !isKeeper (r))		continue;
			if (!Boolean.TRUE.equals (in (netNames[teamOf[r]], s.MODEL[r].real_x, s.MODEL[r].real_y)))		continue;		// its centre in the net: standing in front of it, it may touch it

			double[]	p = s.startPose (r);

			if (p == null)							p = s.worldStart (r);
			if (p == null)							continue;

			double[]	at = clearOf (r, p[0], p[1], null);

			s.placeRobot (r, at[0], at[1], p[2]);
			decide (Events.STATE, teamOf[r], name (r), r, robot (r) + " in its net on SET: to (" + fmt (at[0]) + ", " + fmt (at[1]) + ")");
		}
	}

	/**
	 * Tells a robot it is out (PENALIZED, for it alone: its machine of states
	 * stops), after the fault has been told. Its team mates and the other team
	 * read the same tuple, and take it for what it is: a state of that player.
	 */
	protected void expel (int r)
	{
		if (penalty[r] == 0)			return;
		decide (Events.STATE, teamOf[r], name (r), r, "PENALIZED " + robot (r), GameStates.PENALIZED);
	}

	/** The penalties that are over: the robot is told the game is on for it again, where it is. */
	protected void penalties ()
	{
		long	now = System.currentTimeMillis ();

		for (int r = 0; r < penalty.length; r++)
		{
			if ((penalty[r] == 0) || (now < penalty[r]))		continue;
			penalty[r]	= 0;
			decide (Events.STATE, teamOf[r], name (r), r, robot (r) + " back in the game", state);
		}
	}

	/** Whether a robot of the team that owns a net, other than this one, is in its area. */
	protected boolean keeperIn (int net, int robot)
	{
		boolean		named = false;										// the team has a keeper of its own: only it is the keeper

		for (int r = 0; (sim != null) && (r < sim.numrobots); r++)
			if ((teamOf[r] == net) && isKeeper (r))		named = true;
		for (int r = 0; r < inArea.length; r++)
			if ((r != robot) && (teamOf[r] == net) && (inArea[r][net] != 0) && (!named || isKeeper (r)))		return true;
		return false;
	}

	/** Whether a robot is the keeper of its team: one of the ones named so (KEEPERS, {@link #KEEPERS} if the settings say nothing). Looked at once. */
	protected boolean isKeeper (int r)
	{
		Simulator	s = sim;
		String		name;

		if ((r < 0) || (r >= keeper.length) || (s == null))		return false;
		if (keeper[r] != null)										return keeper[r].booleanValue ();
		name		= s.robotName (r);
		if (name == null)											return false;		// not there yet: asked again
		keeper[r]	= Boolean.FALSE;
		if (keeperNames != null)
			for (String n : keeperNames)
				if (n.equalsIgnoreCase (name))						keeper[r] = Boolean.TRUE;
		return keeper[r].booleanValue ();
	}

	/**
	 * The team of a robot: the one the settings name it in, the one its
	 * description says (V3DTEAM: RED or BLUE), or the one whose net is nearer to
	 * where it is first seen (the half of the field it starts in).
	 */
	protected int team (int robot, double x, double y)
	{
		String		name = (sim != null) ? sim.robotName (robot) : null;
		String		said = ((sim != null) && (sim.SDESC[robot] != null)) ? sim.SDESC[robot].V3DTEAM : null;

		for (int t = 0; t < 2; t++)
			if ((teamRobots[t] != null) && (name != null))
				for (String n : teamRobots[t])
					if (n.equalsIgnoreCase (name))	return t;
		if (said != null)
		{
			if (said.trim ().equalsIgnoreCase (SoccerTeam.RED))		return RED;
			if (said.trim ().equalsIgnoreCase (SoccerTeam.BLUE))	return BLUE;
		}

		WMZone		z0 = zone (netNames[0]);
		WMZone		z1 = zone (netNames[1]);

		if ((z0 == null) || (z1 == null))			return -1;

		double		d0 = Math.hypot (x - z0.area.getCenterX (), y - z0.area.getCenterY ());
		double		d1 = Math.hypot (x - z1.area.getCenterX (), y - z1.area.getCenterY ());

		return (d0 <= d1) ? 0 : 1;
	}

	/* ------------------------------------------------------------------ */
	/* What is looked at                                                   */
	/* ------------------------------------------------------------------ */

	/** The simulated ball, or null while there is none to look at. */
	protected SimObject ball ()
	{
		Simulator	s = sim;

		if ((s == null) || (s.objects == null))		return null;
		for (int i = 0; i < s.objects.numobjects; i++)
		{
			SimObject	o = s.objects.OBJS[i];

			if ((o != null) && (o.odesc != null) && ballName.equalsIgnoreCase (o.odesc.label))		return o;
		}
		return null;
	}

	/** Which of the objects of the simulator one is, or -1. */
	protected int index (SimObject o)
	{
		Simulator	s = sim;

		if ((s == null) || (s.objects == null))		return -1;
		for (int i = 0; i < s.objects.numobjects; i++)
			if (s.objects.OBJS[i] == o)				return i;
		return -1;
	}

	/** The robot that touched the ball last (its number in the simulator), or -1 for none yet. */
	protected int lastRobot (SimObject ball)
	{
		return (ball instanceof SimMobileObject) ? ((SimMobileObject) ball).touchedBy : -1;
	}

	/** The team of the robot that touched the ball last, or -1 when there is none or it is not known. */
	protected int lastTeam (SimObject ball)
	{
		int		r = lastRobot (ball);

		return (r >= 0) ? teamOf (r) : -1;
	}

	/** ", last touched by <robot> (<team>)", or nothing when no robot has touched the ball. */
	protected String toucher (SimObject ball)
	{
		int		r = lastRobot (ball);

		return (r >= 0) ? (", by " + robot (r)) : "";
	}

	/** A robot as it is named in the decisions: its name and its team. */
	/** The bare name of a robot, as its modules know it (the robot of a tuple about one player). */
	protected String name (int r)
	{
		return (sim != null) ? sim.robotName (r) : ("robot " + r);
	}

	/** A robot with its team, for the messages. */
	protected String robot (int r)
	{
		int		t = teamOf (r);

		return ((sim != null) ? sim.robotName (r) : ("robot " + r)) + ((t >= 0) ? (" (" + teamNames[t] + ")") : "");
	}

	/** A zone of the world, or null when it has no such zone. */
	protected WMZone zone (String name)
	{
		WMZone		z = (world != null) ? world.zones ().at (name) : null;

		if ((z == null) && (world != null) && (name != null) && name.equals (fieldName))		z = halves ();
		return z;
	}

	/** The halves of the field, one of each net, as the world may have it instead of a field. */
	static public final String[]	HALVES		= { "Net1Field", "Net2Field" };

	protected tc.shared.world.World	halvesOf;				// the world the field was made of its halves for
	protected WMZone				halvesField;

	/** The field as its two halves together ({@link #HALVES}), or null when the world has not got both. */
	protected WMZone halves ()
	{
		WMZone		a, b;

		if (halvesOf == world)						return halvesField;
		halvesOf	= world;
		halvesField	= null;
		a			= world.zones ().at (HALVES[0]);
		b			= world.zones ().at (HALVES[1]);
		if ((a == null) || (b == null))				return null;
		halvesField			= new WMZone ();
		halvesField.label	= fieldName;
		halvesField.area	= new java.awt.geom.Rectangle2D.Double ();
		java.awt.geom.Rectangle2D.union (a.area, b.area, halvesField.area);
		return halvesField;
	}

	/** Whether a point is in a zone of the world, or null when the world has no such zone. */
	protected Boolean in (String zone, double x, double y)
	{
		WMZone		z = zone (zone);

		if (z == null)								return null;
		return Boolean.valueOf (z.area.contains (x, y));
	}

	/** Whether any of a disc (centre, radius) is over a zone (its bounding square, near enough); null when there is no such zone. */
	protected Boolean touches (String zone, double x, double y, double r)
	{
		WMZone		z = zone (zone);

		if (z == null)								return null;
		return Boolean.valueOf (z.area.intersects (x - r, y - r, 2 * r, 2 * r));
	}

	/** Whether the whole of a disc (centre, radius) is inside a zone; null when there is no such zone. */
	protected Boolean wholeIn (String zone, double x, double y, double r)
	{
		WMZone		z = zone (zone);

		if (z == null)								return null;
		return Boolean.valueOf (z.area.contains (x - r, y - r, 2 * r, 2 * r));
	}

	/** Names given comma separated, or null when none were. */
	static private String[] names (String list)
	{
		if ((list == null) || (list.trim ().length () == 0))		return null;

		String[]	n = list.trim ().split ("[,;\\s]+");

		return (n.length > 0) ? n : null;
	}

	static private String fmt (double v)			{ return String.format (java.util.Locale.US, "%.1f", v); }

	/** How long what the referee says is at most (characters): a line of the window and of the console. */
	static public final int			MAX_TEXT	= 70;

	/** What the referee says, no longer than {@link #MAX_TEXT}: cut short, with an ellipsis, when it is (a robot with a long name). */
	static protected String brief (String text)
	{
		if ((text == null) || (text.length () <= MAX_TEXT))		return text;
		return text.substring (0, MAX_TEXT - 1) + "\u2026";
	}
}
