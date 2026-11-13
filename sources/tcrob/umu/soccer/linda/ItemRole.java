/*
 * (c) 2026 Humberto Martinez
 */

package tcrob.umu.soccer.linda;

import java.io.*;

import tc.shared.linda.*;

/**
 * The part a soccer robot is to play in its team (tuple ROLE), and where in
 * the field it is to be to play it (in the world, m, the same for every robot
 * whatever its team): what the
 * coordination of the robot ({@link tcrob.umu.soccer.SoccerCoordination})
 * tells its controller, which the scripts read (chaos.getRole). It stays in
 * the robot: the router does not take it out.
 */
public class ItemRole extends Item implements Serializable
{
	private static final long		serialVersionUID = 1L;

	/** The parts a robot can play. */
	public enum PlayerRole			{ ATTACKER, SUPPORTER, DEFENDER }

	public PlayerRole				role	= PlayerRole.ATTACKER;
	public double					x;							// where the robot is to be to play it, in the world [m]
	public double					y;

	// Constructors
	public ItemRole ()
	{
		this.set (0);
	}

	public ItemRole (PlayerRole role, double x, double y, long timestamp)
	{
		set (role, x, y, timestamp);
	}

	// Instance methods
	/** The part to play, and where the robot is to be to play it (in the world, m). */
	public void set (PlayerRole role, double x, double y, long timestamp)
	{
		this.role	= (role != null) ? role : PlayerRole.ATTACKER;
		this.x		= x;
		this.y		= y;
		set (timestamp);
	}

	public String toString ()
	{
		return "ROLE [" + role + "] at (" + String.format (java.util.Locale.ROOT, "%.2f, %.2f", x, y) + ")";
	}
}
