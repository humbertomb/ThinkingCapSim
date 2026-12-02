/*
 * (c) 2026 Humberto Martinez
 */

package tcrob.umu.soccer;

import java.util.*;

import tclib.utils.pos.Position;
import tcrob.umu.soccer.gm.Localisation;
import tcrob.umu.soccer.linda.ItemCoordination;
import tcrob.umu.soccer.linda.ItemRoles.PlayerRole;

/**
 * The dynamic assignment of the parts of the players of a team, from what
 * each one says of itself and of the ball (COORDINATION). Every robot works
 * it out on its own from the same messages, so they all come to the same
 * assignment, and each one takes its own part from it.
 *
 * <ul>
 * <li>The ball is the one seen with the best anchoring (more than
 *     {@link #BALL_ANCHOR}) by the robot that is surest of where it is
 *     itself: the smallest uncertainty of its position.</li>
 * <li>There is always a DEFENDER, in its own half: half way between the
 *     ball and its own net, on the line that joins them (so that it covers
 *     the way of the ball to the net), and out of the penalty area, where a
 *     field player may not be. It is the player nearest that spot.</li>
 * <li>Of the rest, the nearest to the ball is the ATTACKER, which goes for
 *     the ball and has no position of its own.</li>
 * <li>The next one is the SUPPORTER, which moves aside to a free spot near
 *     the ball: the one, of a few round it, furthest from the ball, the
 *     defence and the other players, and about a metre from the ball.</li>
 * </ul>
 *
 * A player the referee has out of the game (penalized) takes no part in the
 * play, but it still takes a part, so that the others take the rest: the
 * first one penalized is the SUPPORTER and the second one the DEFENDER (a
 * third one, the ATTACKER), with no position. The players in the game take
 * the parts left in the same way: the defence first, if it is left, then the
 * attacker, then the supporter.
 *
 * The goalkeepers take no part. The work is done in the field of the team
 * (its own net at -y) and the positions are given back in the world, as the
 * messages are.
 */
public class SoccerRoles
{
	static public final double		BALL_ANCHOR		= 0.8;		// how well anchored a ball is to be believed [0..1]
	static public final double		AREA_MARGIN		= 0.15;		// how far out of the penalty area the defence keeps [m]
	static public final double		FIELD_MARGIN	= 0.25;		// how far inside the lines the supporter keeps [m]
	static public final double		SUPPORT_DIST	= 1.0;		// how far from the ball the supporter would rather be [m]

	/** The parts the players out of the game take, in the order they went out. */
	static public final PlayerRole[]	PENALIZED_PARTS	= { PlayerRole.SUPPORTER, PlayerRole.DEFENDER, PlayerRole.ATTACKER };

	static protected final double	FX		= Localisation.FIELD_X_SIZE / 2000.0;		// half the width of the field [m]
	static protected final double	FY		= Localisation.FIELD_Y_SIZE / 2000.0;		// half the length [m]
	static protected final double	AX		= Localisation.AREA_WIDTH / 2000.0;			// half the width of a penalty area [m]
	static protected final double	AY		= Localisation.AREA_HEIGHT / 1000.0;		// its depth [m]

	/** The part of a player: the role and, but for the attacker, where it is to be (in the world, m). */
	static public class Assignment
	{
		public String				robot;
		public PlayerRole			role;
		public boolean				positioned;
		public double				x, y;

		Assignment (String robot, PlayerRole role)								{ this.robot = robot; this.role = role; }
		Assignment (String robot, PlayerRole role, double x, double y)		{ this (robot, role); positioned = true; this.x = x; this.y = y; }

		public String toString ()
		{
			return robot + "=" + role + (positioned ? String.format (Locale.ROOT, " (%.2f, %.2f)", x, y) : "");
		}
	}

	/**
	 * The ball the team believes in: of the ones seen with an anchoring over
	 * BALL_ANCHOR, the one of the robot surest of its own position. Null when
	 * no one sees it well enough.
	 */
	static public ItemCoordination bestBall (Collection<ItemCoordination> said)
	{
		ItemCoordination	best = null;

		for (ItemCoordination c : said)
			if ((c != null) && !c.penalized && (c.ballanchor > BALL_ANCHOR))		// one out of the game is not looking at it
				if ((best == null) || (uncertainty (c) < uncertainty (best)))		best = c;
		return best;
	}

	/** How unsure a robot is of where it is: the trace of its covariance in x and y [m2]. */
	static public double uncertainty (ItemCoordination c)
	{
		return c.sx * c.sx + c.sy * c.sy;
	}

	/**
	 * The parts of the field players (the goalkeepers left out), by name, for
	 * the ball where it is (in the world, m), the team being RED or not.
	 */
	static public Map<String, Assignment> assign (Collection<ItemCoordination> players, double ballx, double bally, boolean red)
	{
		Map<String, Assignment>		out = new TreeMap<String, Assignment> ();
		List<ItemCoordination>		left = new ArrayList<ItemCoordination> ();
		Map<String, double[]>		at = new HashMap<String, double[]> ();		// where each one is, in the field of the team
		double[]					ball = field (ballx, bally, red);
		double[]					def;

		List<ItemCoordination>		gone = new ArrayList<ItemCoordination> ();		// the ones out of the game
		List<PlayerRole>			parts = new ArrayList<PlayerRole> (Arrays.asList (PlayerRole.DEFENDER, PlayerRole.ATTACKER, PlayerRole.SUPPORTER));

		for (ItemCoordination c : players)
			if ((c != null) && (c.robot != null))
			{
				if (c.penalized)		gone.add (c);
				else					left.add (c);
				at.put (c.robot, field (c.x, c.y, red));
			}

		// the ones out of the game, in the order they went out: the parts the others will not play
		gone.sort ((a, b) -> (a.penalizedAt != b.penalizedAt) ? Long.compare (a.penalizedAt, b.penalizedAt) : a.robot.compareTo (b.robot));
		for (int i = 0; i < gone.size (); i++)
		{
			PlayerRole		r = (i < PENALIZED_PARTS.length) ? PENALIZED_PARTS[i] : PlayerRole.SUPPORTER;

			out.put (gone.get (i).robot, new Assignment (gone.get (i).robot, r));
			parts.remove (r);
		}

		if (left.isEmpty ())					return out;
		left.sort ((a, b) -> a.robot.compareTo (b.robot));						// the same order for every robot that works it out

		// the defence, if it is left: half way between the ball and the own net, out of the area
		def		= defence (ball);
		List<double[]>		taken = new ArrayList<double[]> ();
		taken.add (ball);
		if (parts.remove (PlayerRole.DEFENDER))
		{
			ItemCoordination	d = nearest (left, at, def);
			left.remove (d);
			out.put (d.robot, positioned (d.robot, PlayerRole.DEFENDER, def, red));
			taken.add (def);
		}

		// the attacker, if it is left, and the supporters, by how near the ball they are
		left.sort ((a, b) -> Double.compare (dist (at.get (a.robot), ball), dist (at.get (b.robot), ball)));
		boolean			attacker = parts.remove (PlayerRole.ATTACKER);
		for (int i = 0; i < left.size (); i++)
		{
			ItemCoordination	c = left.get (i);

			if ((i == 0) && attacker)
			{
				out.put (c.robot, new Assignment (c.robot, PlayerRole.ATTACKER));
				taken.add (at.get (c.robot));
				continue;
			}

			double[]			spot = free (ball, taken, at, c.robot);
			out.put (c.robot, positioned (c.robot, PlayerRole.SUPPORTER, spot, red));
			taken.add (spot);
		}
		return out;
	}

	/** The spot of the defence for a ball (in the field of the team). */
	static public double[] defence (double[] ball)
	{
		double		nx = 0.0, ny = -FY;							// the own net
		double		x = (ball[0] + nx) * 0.5, y = (ball[1] + ny) * 0.5;
		double		edge = -FY + AY + AREA_MARGIN;				// in front of the penalty area

		y	= Math.min (y, 0.0);								// in its own half
		if ((Math.abs (x) <= AX + AREA_MARGIN) && (y < edge))
		{
			// on the line from the ball to the net, where it crosses the front of the area
			if (ball[1] > edge + 1e-6)		x = nx + (ball[0] - nx) * (edge - ny) / (ball[1] - ny);
			else							x = ball[0];
			y	= edge;
		}
		x	= Math.max (-FX, Math.min (FX, x));
		return new double[] { x, y };
	}

	/**
	 * A free spot for a supporter: of a few round the ball, inside the field
	 * and out of both penalty areas, the one furthest from what is taken (the
	 * ball, the defence, the attacker, the other supporters) and from the other
	 * players, and about SUPPORT_DIST from the ball.
	 */
	static protected double[] free (double[] ball, List<double[]> taken, Map<String, double[]> at, String me)
	{
		double[]	best = null;
		double		score = -Double.MAX_VALUE;

		for (double dx : new double[] { -1.2, -0.6, 0.6, 1.2 })
			for (double dy : new double[] { -1.0, -0.5, 0.0, 0.5 })
			{
				double[]	p = { Math.max (-FX + FIELD_MARGIN, Math.min (FX - FIELD_MARGIN, ball[0] + dx)),
								  Math.max (-FY + FIELD_MARGIN, Math.min (FY - FIELD_MARGIN, ball[1] + dy)) };
				double		m = Double.MAX_VALUE;

				if (inArea (p))							continue;
				for (double[] t : taken)				m = Math.min (m, dist (p, t));
				for (Map.Entry<String, double[]> e : at.entrySet ())
					if (!e.getKey ().equals (me))		m = Math.min (m, dist (p, e.getValue ()));

				double		s = m - 0.5 * Math.abs (dist (p, ball) - SUPPORT_DIST);
				if (s > score)							{ score = s;	best = p; }
			}
		return (best != null) ? best : new double[] { ball[0], Math.max (-FY + AY + AREA_MARGIN, ball[1] - SUPPORT_DIST) };
	}

	/** Whether a spot (in the field of the team) is in either penalty area, or near it. */
	static protected boolean inArea (double[] p)
	{
		return (Math.abs (p[0]) <= AX + AREA_MARGIN) && (Math.abs (p[1]) >= FY - AY - AREA_MARGIN);
	}

	static protected ItemCoordination nearest (List<ItemCoordination> l, Map<String, double[]> at, double[] p)
	{
		ItemCoordination	best = null;

		for (ItemCoordination c : l)
			if ((best == null) || (dist (at.get (c.robot), p) < dist (at.get (best.robot), p)))		best = c;
		return best;
	}

	static protected Assignment positioned (String robot, PlayerRole role, double[] p, boolean red)
	{
		double[]	w = field (p[0], p[1], red);				// back to the world: the turn is its own inverse

		return new Assignment (robot, role, w[0], w[1]);
	}

	/** A point of the world in the field of the team, or the other way round. */
	static protected double[] field (double x, double y, boolean red)
	{
		Position	p = SoccerTeam.field (new Position (x, y, 0.0), red);

		return new double[] { p.x (), p.y () };
	}

	static protected double dist (double[] a, double[] b)
	{
		return Math.hypot (a[0] - b[0], a[1] - b[1]);
	}
}
