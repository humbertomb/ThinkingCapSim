/*
 * (c) 2026 Humberto Martinez
 */

package tcrob.umu.soccer.gui;

import java.awt.*;
import java.awt.event.*;
import java.util.*;
import javax.swing.*;

import tclib.utils.pos.Position;
import tcrob.umu.soccer.SoccerRoles;
import tcrob.umu.soccer.SoccerTeam;
import tcrob.umu.soccer.linda.ItemCoordination;
import static tcrob.umu.soccer.gm.Localisation.*;
import wucore.widgets.*;

/**
 * What the robots of a team say of themselves (COORDINATION), as the robot
 * that receives it sees it: the field drawn as the localisation draws it
 * ({@link SoccerLocalizationWindow}), in the field of the team of the robot
 * (the net it attacks at the top), and on it every robot that has said where
 * it is, with the ellipse of its uncertainty (two standard deviations in x
 * and in y) and its name.
 *
 * The robot itself is drawn as the localisation draws its estimate, and the
 * others in a colour of their own; one that has said nothing for a while is
 * drawn in grey, where it last said it was.
 *
 * The ball each robot sees well (anchoring over
 * {@link tcrob.umu.soccer.SoccerRoles#BALL_ANCHOR}) is drawn where it sees it,
 * an orange ring joined to the robot by a dashed line; the one the team
 * believes in (that of the robot surest of where it is) is filled. And the
 * parts the robot worked out for the team ({@link tcrob.umu.soccer.SoccerRoles}):
 * the part of each player written under it, and an arrow from it to where
 * its part has it be.
 */
public class SoccerCoordinationWindow extends JFrame
{
	private static final long			serialVersionUID = 1L;

	static public final int				WIN_WIDTH		= 460;
	static public final int				WIN_HEIGHT		= 640;
	static public final Color			OWN_COLOR		= SoccerLocalizationWindow.GS_COLOR;
	static public final Color			MATE_COLOR		= Color.MAGENTA;
	static public final Color			OLD_COLOR		= Color.LIGHT_GRAY;
	static public final double			SIGMAS			= 2.0;			// how many standard deviations the ellipse is
	static public final long			OLD_MS			= 3000;			// what was said longer ago than this is old [ms]

	protected String					robot;							// the robot whose window it is
	protected boolean					red;							// whether it plays in the RED team
	protected Map<String, ItemCoordination>	said	= new TreeMap<String, ItemCoordination> ();		// the last each robot said, by name
	protected Map<String, Long>			when	= new HashMap<String, Long> ();					// and when it was received [ms]
	protected Map<String, SoccerRoles.Assignment>	parts	= new HashMap<String, SoccerRoles.Assignment> ();	// the parts worked out, by name
	protected String					believed;						// the robot whose ball the team believes in (null: none)
	protected Set<String>				keepers	= new HashSet<String> ();						// the goalkeepers, by name
	protected boolean					showGreen		= true;			// View menu: the green of the field
	static public final Color			BALL_COLOR		= Color.ORANGE;
	static public final Color			ROLE_COLOR		= Color.YELLOW;
	static public final double			BALL_R			= 60.0;			// how big a ball is drawn [mm]
	protected CoordinationView			view;

	/** The window of a robot (its name), of the team it plays in. */
	public SoccerCoordinationWindow (JFrame frame, String title, String robot, boolean red)
	{
		this.robot	= robot;
		this.red	= red;

		view	= new CoordinationView ();
		getContentPane ().setLayout (new BorderLayout ());
		getContentPane ().add (view, BorderLayout.CENTER);
		setJMenuBar (menuBar ());

		setTitle (title);
		setSize (new Dimension (WIN_WIDTH, WIN_HEIGHT));
		setLocationRelativeTo (frame);
		addWindowListener (new WindowAdapter ()
		{
			public void windowClosing (WindowEvent e)		{ setVisible (false); }
		});

		// what was said goes grey as it ages, even when nothing new is said
		javax.swing.Timer	t = new javax.swing.Timer (1000, _ -> view.redraw ());
		t.start ();
		addWindowListener (new WindowAdapter ()
		{
			public void windowClosed (WindowEvent e)		{ t.stop (); }
		});
		view.redraw ();
	}

	/** The View menu: the green of the field, and forgetting the robots said so far. */
	protected JMenuBar menuBar ()
	{
		JMenuBar			mb = new JMenuBar ();
		JMenu				menu = new JMenu ("View");
		JCheckBoxMenuItem	green = new JCheckBoxMenuItem ("Show green field", showGreen);
		JMenuItem			clear = new JMenuItem ("Clear robots");

		green.addActionListener (_ -> { showGreen = green.isSelected ();	view.redraw (); });
		clear.addActionListener (_ -> { synchronized (said) { said.clear ();	when.clear ();	parts.clear ();	believed = null; }	view.redraw (); });
		menu.add (green);
		menu.add (clear);
		mb.add (menu);
		return mb;
	}

	/** The team of the robot (it may only be known once it is set up). */
	public void team (boolean red)
	{
		this.red	= red;
		SwingUtilities.invokeLater (() -> view.redraw ());
	}

	/** What a robot said. */
	public void update (ItemCoordination item)
	{
		if ((item == null) || (item.robot == null))		return;

		synchronized (said)
		{
			said.put (item.robot, item);
			when.put (item.robot, Long.valueOf (System.currentTimeMillis ()));
		}
		SwingUtilities.invokeLater (() -> view.redraw ());
	}

	/** The parts of the players, and the robot whose ball the team believes in. */
	public void roles (Map<String, SoccerRoles.Assignment> parts, String believed, Set<String> keepers)
	{
		synchronized (said)
		{
			this.parts		= new HashMap<String, SoccerRoles.Assignment> (parts);
			this.believed	= believed;
			this.keepers	= new HashSet<String> (keepers);
		}
		SwingUtilities.invokeLater (() -> view.redraw ());
	}

	/** The field, and every robot where it last said it was. */
	protected class CoordinationView extends Component2D
	{
		private static final long	serialVersionUID = 1L;

		CoordinationView ()
		{
			setClipping (false);
			setBackground (Color.GRAY);
			setOpaque (true);
			setPreferredSize (new Dimension (420, 560));
		}

		void redraw ()
		{
			double			xb = TOTAL_X_SIZE * 0.5, yb = TOTAL_Y_SIZE * 0.5, r = DOG_RADIUS;
			long			now = System.currentTimeMillis ();
			java.util.List<ItemCoordination>	items;
			java.util.List<Long>				times = new ArrayList<Long> ();
			Map<String, SoccerRoles.Assignment>	roles;
			String								best;
			Set<String>							goalies;

			synchronized (said)
			{
				items	= new ArrayList<ItemCoordination> (said.values ());
				items.sort ((p, q) -> Boolean.compare (p.robot.equals (robot), q.robot.equals (robot)));		// the robot itself last, on top
				for (ItemCoordination c : items)		times.add (when.get (c.robot));
				roles	= parts;
				best	= believed;
				goalies	= keepers;
			}

			model.clearView ();
			if (showGreen)
				model.addRawBox (-xb, -yb, xb, yb, Model2D.FILLED, Color.GREEN.darker ());
			SoccerLocalizationWindow.drawField (model);

			// the balls the robots see well, joined to them, under everything else
			for (int i = 0; i < items.size (); i++)
			{
				ItemCoordination	c = items.get (i);
				Long				t = times.get (i);
				boolean				old = (t == null) || ((now - t.longValue ()) > OLD_MS);

				if (old || c.penalized || (c.ballanchor <= SoccerRoles.BALL_ANCHOR))		continue;

				double[]			p = mm (c.x, c.y), q = mm (c.ballx, c.bally);

				model.addRawLine (p[0], p[1], q[0], q[1], Model2D.DASHED, BALL_COLOR);
				model.addRawCircle (q[0], q[1], BALL_R, c.robot.equals (best) ? Model2D.FILLED : Model2D.THICK, BALL_COLOR);
			}

			// where the parts have the players be
			for (int i = 0; i < items.size (); i++)
			{
				ItemCoordination		c = items.get (i);
				SoccerRoles.Assignment	a = roles.get (c.robot);

				if ((a == null) || !a.positioned)		continue;
				arrow (mm (c.x, c.y), mm (a.x, a.y), ROLE_COLOR);
			}

			for (int i = 0; i < items.size (); i++)
			{
				ItemCoordination	c = items.get (i);
				Long				t = times.get (i);
				boolean				old = (t == null) || ((now - t.longValue ()) > OLD_MS);
				Color				color = old ? OLD_COLOR : (c.robot.equals (robot) ? OWN_COLOR : MATE_COLOR);
				double[]			p = mm (c.x, c.y);					// in the field of the team, as the localisation draws it
				double				x = p[0], y = p[1];
				SoccerRoles.Assignment	a = roles.get (c.robot);

				model.addRawEllipse (x, y, Math.max (1.0, SIGMAS * c.sx * 1000.0), Math.max (1.0, SIGMAS * c.sy * 1000.0), Color.ORANGE);
				model.addRawCircle (x, y, r, Model2D.FILLED, color);
				model.addRawText (x + r, y + r, c.robot, Color.WHITE);
				// the part: the goalkeeper is always one, and one that has said nothing lately has none
				String		part = goalies.contains (c.robot) ? "KEEPER" : ((a != null) ? a.role.name () : null);
				if ((part != null) && c.penalized)		part += " (OUT)";
				if (part != null)
					model.addRawText (x + r, y - r - 120.0, part, ROLE_COLOR);
			}

			model.setBB (-xb, -yb, xb, yb);
			repaint ();
		}

		/** A point of the world in the field of the team, in mm. */
		protected double[] mm (double x, double y)
		{
			Position	p = SoccerTeam.field (new Position (x, y, 0.0), red);

			return new double[] { p.x () * 1000.0, p.y () * 1000.0 };
		}

		/** An arrow from one point to another (mm), its head at the second. */
		protected void arrow (double[] a, double[] b, Color color)
		{
			double		ang = Math.atan2 (b[1] - a[1], b[0] - a[0]), h = 150.0;

			if (Math.hypot (b[0] - a[0], b[1] - a[1]) < 1.0)		return;
			model.addRawLine (a[0], a[1], b[0], b[1], Model2D.THICK, color);
			model.addRawLine (b[0], b[1], b[0] - h * Math.cos (ang - 0.45), b[1] - h * Math.sin (ang - 0.45), Model2D.THICK, color);
			model.addRawLine (b[0], b[1], b[0] - h * Math.cos (ang + 0.45), b[1] - h * Math.sin (ang + 0.45), Model2D.THICK, color);
		}
	}
}
