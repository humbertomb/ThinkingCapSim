/*
 * (c) 2026 Humberto Martinez
 */

package tcrob.umu.soccer.linda;

import java.io.*;

import tc.shared.linda.*;

/**
 * The parts of a soccer robot and its two mates (tuple ROLES), what the
 * coordination of the robot ({@link tcrob.umu.soccer.SoccerCoordination})
 * tells its controller, which the scripts read (chaos.getRole,
 * chaos.getRolePos, chaos.getMateRole, chaos.getMatePos). It stays in the
 * robot: the router does not take it out. Everything is in the world, in m,
 * the same for every robot whatever its team.
 *
 * <ul>
 * <li>own: the part the robot is to play, and where it is to be to play it
 *     (none for the attacker, which goes for the ball).</li>
 * <li>mate1, mate2: the other two field players (the goalkeeper is not one),
 *     by name: the part each is to play, and where it says it is and how
 *     good that position is [0..1] (0, and no part, when it has said nothing
 *     lately).</li>
 * </ul>
 */
public class ItemRoles extends Item implements Serializable
{
	private static final long		serialVersionUID = 1L;

	/** The parts a robot can play. */
	public enum PlayerRole			{ ATTACKER, SUPPORTER, DEFENDER }

	public PlayerRole				ownRole			= PlayerRole.ATTACKER;
	public double					ownPosX;					// where the robot is to be to play it, in the world [m]
	public double					ownPosY;
	public boolean					ownPositioned	= true;		// whether its part has a position at all (the attacker has none)

	public String					mate1Name;					// the first mate (null: none)
	public PlayerRole				mate1Role;					// its part (null: it has said nothing lately)
	public double					mate1PosX;					// where it says it is, in the world [m]
	public double					mate1PosY;
	public double					mate1PosQ;					// and how good that position is [0..1]

	public String					mate2Name;					// the same of the second mate
	public PlayerRole				mate2Role;
	public double					mate2PosX;
	public double					mate2PosY;
	public double					mate2PosQ;

	// Constructors
	public ItemRoles ()
	{
		this.set (0);
	}

	// Instance methods
	/** The part the robot is to play, and where it is to be to play it (in the world, m). */
	public void setOwn (PlayerRole role, double x, double y)
	{
		ownRole			= (role != null) ? role : PlayerRole.ATTACKER;
		ownPosX			= x;
		ownPosY			= y;
		ownPositioned	= true;
	}

	/** A part with no position of its own (the attacker). */
	public void setOwn (PlayerRole role)
	{
		setOwn (role, 0.0, 0.0);
		ownPositioned	= false;
	}

	/** One of the mates (1 or 2): its name, its part, where it says it is (world, m) and how good that is [0..1]. */
	public void setMate (int i, String name, PlayerRole role, double x, double y, double q)
	{
		if (i == 1)		{ mate1Name = name;	mate1Role = role;	mate1PosX = x;	mate1PosY = y;	mate1PosQ = q; }
		else if (i == 2){ mate2Name = name;	mate2Role = role;	mate2PosX = x;	mate2PosY = y;	mate2PosQ = q; }
	}

	public String toString ()
	{
		return "ROLES [" + ownRole + "]" + (ownPositioned ? " at (" + f (ownPosX) + ", " + f (ownPosY) + ")" : "")
			   + ", " + mate1Name + " " + mate1Role + " at (" + f (mate1PosX) + ", " + f (mate1PosY) + ") q " + f (mate1PosQ)
			   + ", " + mate2Name + " " + mate2Role + " at (" + f (mate2PosX) + ", " + f (mate2PosY) + ") q " + f (mate2PosQ);
	}

	static private String f (double v)
	{
		return String.format (java.util.Locale.ROOT, "%.2f", v);
	}
}
