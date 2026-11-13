/*
 * (c) 2026 Humberto Martinez
 */

package tcrob.umu.soccer.gui;

import java.awt.*;
import java.awt.event.*;
import java.util.*;
import javax.swing.*;

import tclib.utils.pos.Position;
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
	protected boolean					showGreen		= true;			// View menu: the green of the field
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
		clear.addActionListener (_ -> { synchronized (said) { said.clear ();	when.clear (); }	view.redraw (); });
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

			synchronized (said)
			{
				items	= new ArrayList<ItemCoordination> (said.values ());
				items.sort ((p, q) -> Boolean.compare (p.robot.equals (robot), q.robot.equals (robot)));		// the robot itself last, on top
				for (ItemCoordination c : items)		times.add (when.get (c.robot));
			}

			model.clearView ();
			if (showGreen)
				model.addRawBox (-xb, -yb, xb, yb, Model2D.FILLED, Color.GREEN.darker ());
			SoccerLocalizationWindow.drawField (model);

			for (int i = 0; i < items.size (); i++)
			{
				ItemCoordination	c = items.get (i);
				Long				t = times.get (i);
				boolean				old = (t == null) || ((now - t.longValue ()) > OLD_MS);
				Color				color = old ? OLD_COLOR : (c.robot.equals (robot) ? OWN_COLOR : MATE_COLOR);
				Position			p = SoccerTeam.field (new Position (c.x, c.y, 0.0), red);		// in the field of the team, as the localisation draws it
				double				x = p.x () * 1000.0, y = p.y () * 1000.0;

				model.addRawEllipse (x, y, Math.max (1.0, SIGMAS * c.sx * 1000.0), Math.max (1.0, SIGMAS * c.sy * 1000.0), Color.ORANGE);
				model.addRawCircle (x, y, r, Model2D.FILLED, color);
				model.addRawText (x + r, y + r, c.robot, Color.WHITE);
			}

			model.setBB (-xb, -yb, xb, yb);
			repaint ();
		}
	}
}
