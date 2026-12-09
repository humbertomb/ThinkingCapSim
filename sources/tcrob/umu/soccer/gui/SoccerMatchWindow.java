/*
 * (c) 2026 Humberto Martinez Barbera
 */

package tcrob.umu.soccer.gui;

import java.awt.Rectangle;
import java.io.File;

import javax.swing.Timer;

import tc.ExecArch;
import tc.runtime.thread.ThreadDesc;
import tc.shared.linda.ItemExecution;
import tc.shared.linda.Linda;
import tc.shared.linda.Tuple;
import tcapps.tcsimulator.SimulatorWindow;
import tcrob.umu.soccer.SoccerRefereeSimul;
import tcrob.umu.soccer.linda.ItemRoles;
import tcrob.umu.soccer.linda.SoccerTuple;
import tcrob.umu.soccer.linda.ItemReferee.GameStates;

/**
 * A match of the soccer championship ({@link tcrob.umu.soccer.SoccerChampionship}):
 * the simulator executing the deployment of the match, which has nothing to
 * show but the game itself. The window of the simulator is never shown: only
 * its 3D view, with neither what the cameras see nor what the sensors measure,
 * and the window of the referee (the one supervisor with local graphics).
 *
 * The robots are told to run as soon as they are all set up, and the referee is
 * looked at every {@link #PERIOD}: the score, as it goes, and the end of the
 * match, when its clock runs out (FINISHED). Closing the 3D view ends the
 * match, finished or not, and so does {@link #end}; the simulator is then
 * terminated and disposed of, without leaving the application, as the
 * simulator does when it quits.
 *
 * The part each robot plays (ROLES, {@link ItemRoles}), when its team plays with
 * the soccer coordination ({@link tcrob.umu.soccer.SoccerCoordination}), is
 * read from its local Linda space and written under its name on the 3D view
 * ({@link SimulatorWindow#setRobotCaption}); a robot with no coordination (or a
 * goalkeeper, which it gives no part) has nothing written.
 */
public final class SoccerMatchWindow extends SimulatorWindow
{
	private static final long		serialVersionUID = 1L;

	/** How often the referee and the 3D view are looked at [ms]. */
	static public final int			PERIOD		= 500;

	/** What the championship is told of the match. */
	public interface Listener
	{
		/** The score as it goes (the red team, the blue team), every time it changes. */
		void	score (SoccerMatchWindow match, int red, int blue);
		/** The clock of the referee ran out: the final score. */
		void	finished (SoccerMatchWindow match, int red, int blue);
		/** The match is over and the simulator gone (finished or not). */
		void	closed (SoccerMatchWindow match);
	}

	protected transient Listener	listener;
	protected Timer					timer;
	protected boolean				started;				// the robots were told to run
	protected boolean				shown;					// the 3D view was shown (closing it ends the match)
	protected boolean				finished;				// the referee said FINISHED
	protected boolean				ended;					// end () was done
	protected int					lastRed = -1, lastBlue = -1;
	protected final transient java.util.Set<ExecArch>	listened = new java.util.HashSet<ExecArch> ();	// robots whose parts are listened to

	public SoccerMatchWindow (Listener listener)
	{
		super ();
		this.listener	= listener;
		setTitle (TITLE + " - match");
	}

	/**
	 * Loads the deployment of the match, executes it and shows the 3D view (the
	 * window of the simulator stays hidden). Returns false when it could not be
	 * loaded or executed (the simulator said why), and the match is over.
	 */
	public boolean play (File deployment)
	{
		loadDeployment (deployment);
		if ((getDeploy ().getFile () == null) || !getDeploy ().getFile ().equals (deployment))
		{
			end ();
			return false;
		}
		execute ();
		if (running == null)
		{
			end ();
			return false;
		}

		// the game and nothing else: neither cameras nor sensors on the 3D view
		view3d.setSensorViews (false, false);
		view3d.show (true);
		placeView3D ();
		shown	= view3d.isVisible ();

		timer	= new Timer (PERIOD, new java.awt.event.ActionListener ()
		{
			public void actionPerformed (java.awt.event.ActionEvent e)		{ tick (); }
		});
		timer.start ();
		return true;
	}

	/** The 3D view at the centre of the screen, as the window of the simulator is not there to be beside. */
	protected void placeView3D ()
	{
		java.awt.Window	w = null;

		for (java.awt.Window win : java.awt.Window.getWindows ())
			if ((win instanceof tcapps.tceditor.WorldView3DWindow) && win.isVisible ())		w = win;
		if (w == null)		return;
		Rectangle	scr = w.getGraphicsConfiguration ().getBounds ();
		w.setLocation (scr.x + Math.max (0, (scr.width - w.getWidth ()) / 2), scr.y + Math.max (0, (scr.height - w.getHeight ()) / 2));
		w.toFront ();
	}

	/** The referee of the match, once it runs (null until then, or when there is none). */
	public SoccerRefereeSimul referee ()
	{
		if (running == null)		return null;
		for (ExecArch r : running)
			for (ThreadDesc d : r.supdesc)
				if ((d != null) && (d.thread instanceof SoccerRefereeSimul))		return (SoccerRefereeSimul) d.thread;
		return null;
	}

	/** Every {@link #PERIOD}: the robots told to run once they are ready, the score followed, and the 3D view watched. */
	protected void tick ()
	{
		if (ended)					return;

		// the 3D view closed: the match is over
		if (shown && !view3d.isVisible ())
		{
			end ();
			return;
		}

		listenRoles ();
		if (!started && ready)
		{
			command (ItemExecution.START);
			started	= true;
		}

		SoccerRefereeSimul	ref = referee ();
		if (ref == null)			return;

		int		red = ref.score (SoccerRefereeSimul.RED), blue = ref.score (SoccerRefereeSimul.BLUE);
		if ((red != lastRed) || (blue != lastBlue))
		{
			lastRed		= red;
			lastBlue	= blue;
			if (listener != null)		listener.score (this, red, blue);
		}
		if (!finished && (ref.state () == GameStates.FINISHED))
		{
			finished	= true;
			statusBar.setStatus ("Match finished: " + red + " - " + blue);
			if (listener != null)		listener.finished (this, red, blue);
		}
	}

	/** The parts the robots play, listened to on the local Linda space of each one, once it has it. */
	protected void listenRoles ()
	{
		if (running == null)		return;
		for (ExecArch r : running)
		{
			Linda			l = r.getLocalLinda ();
			final String	robot = r.getRobotId ();

			if ((l == null) || !listened.add (r))		continue;
			l.register (new Tuple (SoccerTuple.ROLES), t ->
			{
				if ((t != null) && (t.value instanceof ItemRoles))
					setRobotCaption (robot, role (((ItemRoles) t.value).ownRole));
			});
		}
	}

	/** A part as it is written: Attacker, Supporter, Defender. */
	static public String role (ItemRoles.PlayerRole r)
	{
		if (r == null)			return null;
		String	n = r.name ();
		return n.charAt (0) + n.substring (1).toLowerCase (java.util.Locale.ROOT);
	}

	public boolean isFinished ()		{ return finished; }

	/** Ends the match: the robots and the referee terminated, the 3D view and this window disposed of. */
	public void end ()
	{
		if (ended)				return;
		ended	= true;
		if (timer != null)		timer.stop ();
		terminate ();
		view3d.dispose ();
		dispose ();
		if (listener != null)	listener.closed (this);
	}

	/** Quitting the simulator of a match ends the match, and not the application. */
	public void quit ()			{ end (); }
}
