/*
 * (c) 2026 Humberto Martinez
 */

package tcrob.umu.soccer.linda;

import java.io.*;

import tc.shared.linda.*;

/**
 * The part a soccer robot is to play in its team (tuple ROLE): what the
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

	// Constructors
	public ItemRole ()
	{
		this.set (0);
	}

	public ItemRole (PlayerRole role, long timestamp)
	{
		set (role, timestamp);
	}

	// Instance methods
	public void set (PlayerRole role, long timestamp)
	{
		this.role	= (role != null) ? role : PlayerRole.ATTACKER;
		set (timestamp);
	}

	public String toString ()
	{
		return "ROLE [" + role + "]";
	}
}
