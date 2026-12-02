/*
 * (c) 2026 Humberto Martinez
 */

package tcrob.umu.soccer.linda;

import java.io.*;

import tc.shared.linda.*;

/**
 * What a soccer robot tells the robots of its team (tuple COORDINATION): who
 * it is, which team it plays in, where it believes it is and how sure it is of
 * it, and where it sees the ball and how well anchored the ball is. Everything
 * is in the coordinates of the world (m), the same for every robot whatever
 * its team, so that one robot can use what another one says as it is.
 *
 * The navigation of every robot writes one every second; the router of the
 * robot takes it to the global space, and brings in only the ones of the
 * robots of its own team (see {@link tcrob.umu.soccer.SoccerLindaRouter}).
 */
public class ItemCoordination extends Item implements Serializable
{
	private static final long		serialVersionUID = 1L;

	public String					robot;						// who says it (the name of the robot)
	public String					team;						// the team it plays in (BLUE, RED)

	public double					x;							// where the robot is, in the world [m]
	public double					y;
	public double					sx;							// and how sure it is of it: the standard deviations of x and y [m]
	public double					sy;
	public double					quality;					// how good the position is, as the localisation has it [0..1]

	public double					ballx;						// where it sees the ball, in the world [m]
	public double					bally;
	public double					ballanchor;					// how well anchored the ball is [0..1] (0: not seen, or seen too long ago)

	public boolean					penalized;					// whether the referee has it out of the game (PENALIZED)
	public long						penalizedAt	= -1;			// and since when, in the time of the match as the referee says it [ms] (-1: it is not)

	// Constructors
	public ItemCoordination ()
	{
		this.set (0);
	}

	// Instance methods
	/** Who says it, and the team it plays in. */
	public void setRobot (String robot, String team)
	{
		this.robot		= robot;
		this.team		= team;
	}

	/** Where the robot is and the standard deviations of it [m]. */
	public void setPosition (double x, double y, double sx, double sy)
	{
		this.x			= x;
		this.y			= y;
		this.sx			= sx;
		this.sy			= sy;
	}

	/** Where the robot sees the ball [m], and how well anchored it is [0..1]. */
	public void setBall (double x, double y, double anchor)
	{
		this.ballx		= x;
		this.bally		= y;
		this.ballanchor	= anchor;
	}

	/** Whether the referee has the robot out of the game, and since when (the time of the match, ms). */
	public void setPenalized (boolean penalized, long at)
	{
		this.penalized		= penalized;
		this.penalizedAt	= penalized ? at : -1;
	}

	public String toString ()
	{
		return robot + " (" + team + ") at (" + f (x) + ", " + f (y) + ") +-(" + f (sx) + ", " + f (sy) + ")"
			   + ", ball at (" + f (ballx) + ", " + f (bally) + ") anchor " + f (ballanchor)
			   + (penalized ? ", PENALIZED since " + penalizedAt + " ms" : "");
	}

	static private String f (double v)
	{
		return String.format (java.util.Locale.ROOT, "%.2f", v);
	}
}
