/*
 * (c) 2026 Humberto Martinez Barbera
 */

package tcrob.umu.soccer.gui;

import java.awt.Rectangle;
import java.io.File;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import tc.DeployArch;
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
	/** The colour of the ring on the floor round the attacker. */
	static public final java.awt.Color	C_ATTACKER	= new java.awt.Color (1.0f, 0.9f, 0.0f);

	/** What the championship is told of the match. */
	public interface Listener
	{
		/** The score as it goes (the red team, the blue team), every time it changes. */
		void	score (SoccerMatchWindow match, int red, int blue);
		/** The clock of the referee ran out: the final score. */
		void	finished (SoccerMatchWindow match, int red, int blue);
		/** The match is being ended: its robots, referee and Linda servers are being stopped ({@link #closed} follows once they are). */
		void	stopping (SoccerMatchWindow match);
		/** The match is over and the simulator gone (finished or not): every thread of it done, and its Linda ports free. */
		void	closed (SoccerMatchWindow match);
	}

	protected transient Listener	listener;
	protected Timer					timer;
	protected boolean				started;				// the robots were told to run
	protected boolean				shown;					// the 3D view was shown (closing it ends the match)
	protected boolean				finished;				// the referee said FINISHED
	protected boolean				ended;					// end () was done
	protected boolean				refereePlaced;			// the window of the referee was put beside the 3D view
	protected boolean				namesWritten;			// the names of the teams are on the field
	/** How much of the band by the side line the name of a team takes: of its half of the field along it, and of the band across it (its letters). */
	static public final double		NAME_LENGTH	= 0.9, NAME_DEPTH	= 0.7;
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

	/**
	 * The window of the referee, once it is open, to the right of the 3D view,
	 * level with its top and as tall as it (the ticker taking what it gains), the
	 * two of them centred on the screen as far as they fit.
	 */
	protected void placeReferee ()
	{
		if (refereePlaced)			return;
		java.awt.Window				v = null;
		SoccerRefereeWindow			rw = null;

		for (java.awt.Window win : java.awt.Window.getWindows ())
		{
			if (!win.isVisible ())		continue;
			if (win instanceof tcapps.tceditor.WorldView3DWindow)		v = win;
			if (win instanceof SoccerRefereeWindow)					rw = (SoccerRefereeWindow) win;
		}
		if ((v == null) || (rw == null))		return;
		refereePlaced	= true;

		Rectangle	scr = v.getGraphicsConfiguration ().getBounds ();
		int			w = v.getWidth () + rw.getWidth ();
		int			x = scr.x + Math.max (0, (scr.width - w) / 2);
		v.setLocation (x, v.getY ());
		rw.placeAt (v.getX () + v.getWidth (), v.getY (), v.getHeight ());
		v.toFront ();
	}

	/**
	 * The names of the teams written on the grass, in the band beyond the side line
	 * on the left as seen from the blue net, each one along its half of the field,
	 * its base towards the line, in its colour, to be read from above (see
	 * SoccerRefereeSimul.nameBand), once the referee knows the world.
	 */
	protected void writeNames (SoccerRefereeSimul ref)
	{
		if (namesWritten)			return;
		for (int t = 0; t < 2; t++)
		{
			double[]	b = ref.nameBand (t);
			if (b == null)			return;				// the world is not known yet (or says nothing of it)
			view3d.setFloorText ("team" + t, ref.teamName (t), ref.teamColor (t), b[0], b[1], NAME_LENGTH * b[2], NAME_DEPTH * b[3], b[4]);
		}
		namesWritten	= true;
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
		placeReferee ();
		if (!started && ready)
		{
			command (ItemExecution.START);
			started	= true;
		}

		SoccerRefereeSimul	ref = referee ();
		if (ref == null)			return;
		writeNames (ref);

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
				{
					ItemRoles.PlayerRole	role = ((ItemRoles) t.value).ownRole;
					setRobotCaption (robot, role (role));
					setRobotMarker (robot, (role == ItemRoles.PlayerRole.ATTACKER) ? C_ATTACKER : null);
				}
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

	/** How long the threads of the match are waited for, each one [ms]. */
	static public final int			JOIN_WAIT	= 5000;
	/** How long the Linda ports of the match are waited for to be free [ms]. */
	static public final int			PORT_WAIT	= 10000;

	/**
	 * Ends the match. The robots are told to stop at once, and the listener told
	 * it is stopping; then, apart from the event thread, their modules, referee
	 * and Linda servers are stopped, every thread of them waited for, and the
	 * Linda ports of the deployment waited for to be free, so that the next
	 * match finds none of it. Only then are the 3D view and this window disposed
	 * of, and the listener told it is closed.
	 */
	public void end ()
	{
		if (ended)				return;
		ended	= true;
		if (timer != null)		timer.stop ();
		if (listener != null)	listener.stopping (this);

		final List<ExecArch>	execs = detachRunning ();
		final List<Thread>		threads = new ArrayList<Thread> ();
		final Set<Integer>		ports = new LinkedHashSet<Integer> ();

		if (execs != null)
			for (ExecArch r : execs)
			{
				threads.add (r);
				for (ThreadDesc d : r.modules ())		runner (d, threads);
				for (ThreadDesc d : r.supdesc)			runner (d, threads);
				ports (r.getDeployment (), ports);
			}

		Thread	t = new Thread (() ->
		{
			try
			{
				if (execs != null)		shutdownAll (execs);
				for (Thread th : threads)
					try { th.join (JOIN_WAIT); } catch (InterruptedException e) { Thread.currentThread ().interrupt (); }
				for (Thread th : threads)
					if (th.isAlive ())		System.err.println ("SoccerMatchWindow: thread still running after the match: " + th.getName ());
				waitPorts (ports);
			}
			catch (RuntimeException e) { e.printStackTrace (); }
			finally
			{
				SwingUtilities.invokeLater (() ->
				{
					cleanup ();
					view3d.dispose ();
					dispose ();
					if (listener != null)	listener.closed (this);
				});
			}
		}, "TC-Match-End");
		t.setDaemon (true);
		t.start ();
	}

	/**
	 * The robots shut down as {@link #shutdown} does, but every one but the first
	 * at the same time (each one waits for its own modules, one after the other),
	 * and the first one, which hosts the global Linda space, after them.
	 */
	static protected void shutdownAll (List<ExecArch> execs)
	{
		List<Thread>	ts = new ArrayList<Thread> ();

		for (int i = execs.size () - 1; i >= 1; i--)
		{
			Thread	t = new Thread (shutdownOne (execs.get (i)), "TC-Match-End-" + execs.get (i).getRobotId ());
			ts.add (t);
			t.start ();
		}
		for (Thread t : ts)
			try { t.join (); } catch (InterruptedException e) { Thread.currentThread ().interrupt (); }
		if (!execs.isEmpty ())		shutdownOne (execs.get (0)).run ();
	}

	static private Runnable shutdownOne (ExecArch r)
	{
		return () -> { if (r.isRunning () || (r.getLocalLinda () != null))		r.terminate (); };
	}

	/** The thread a module runs on, when it has one. */
	static protected void runner (ThreadDesc d, List<Thread> threads)
	{
		Thread	th = ((d == null) || (d.thread == null)) ? null : d.thread.runner ();
		if (th != null)			threads.add (th);
	}

	/** The ports of the Linda servers a deployment creates. */
	static protected void ports (DeployArch deploy, Set<Integer> ports)
	{
		if (deploy == null)		return;
		if ((deploy.globalLinda != null) && deploy.globalLinda.instantiate && (deploy.globalLinda.port > 0))		ports.add (deploy.globalLinda.port);
		for (DeployArch.Robot r : deploy.robots)
			if ((r.linda != null) && r.linda.instantiate && (r.linda.port > 0))		ports.add (r.linda.port);
	}

	/** Waits (at most {@link #PORT_WAIT}) until nobody listens on the ports, by TCP or UDP. */
	static protected void waitPorts (Set<Integer> ports)
	{
		long	limit = System.currentTimeMillis () + PORT_WAIT;

		for (int port : ports)
			while (!free (port))
			{
				if (System.currentTimeMillis () > limit)
				{
					System.err.println ("SoccerMatchWindow: Linda port " + port + " still taken after the match");
					break;
				}
				try { Thread.sleep (100); } catch (InterruptedException e) { Thread.currentThread ().interrupt (); return; }
			}
	}

	/** Whether a server could listen on the port, by TCP and by UDP. */
	static protected boolean free (int port)
	{
		try (ServerSocket s = new ServerSocket ())
		{
			s.setReuseAddress (true);
			s.bind (new InetSocketAddress (port));
		}
		catch (IOException e) { return false; }
		try (DatagramSocket s = new DatagramSocket (port))	{ return s.getLocalPort () == port; }
		catch (IOException e) { return false; }
	}

	/** Whether the match is being ended (or has been). */
	public boolean isEnded ()			{ return ended; }

	/** Quitting the simulator of a match ends the match, and not the application. */
	public void quit ()			{ end (); }
}
