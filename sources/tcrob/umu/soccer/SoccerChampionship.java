/*
 * (c) 2026 Humberto Martinez Barbera
 */

package tcrob.umu.soccer;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.swing.AbstractCellEditor;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;

import tc.DeployArch;
import tcrob.umu.soccer.gui.SoccerMatchWindow;

/**
 * Organises rounds of matches of the simulated soccer: a championship (every
 * team against every other), a single match or an evaluation (every team
 * against a reference one).
 *
 * A team is taken from a deployment (<code>.deploy</code>, see {@link DeployArch})
 * dropped on the window: the robots of one of its colours (RED or BLUE, by their
 * names, RED-1 ..., or else by their descriptions, aibo-red.robot ...), with
 * their modules as they are there but for the debug settings ({@link #DEBUG_KEYS}),
 * all turned off. The world of the deployment and its referee
 * ({@link SoccerRefereeSimul}), when it has one, go with the team.
 *
 * A match is a new deployment, after aibo-hfsm-4x4.deploy: a global Linda space,
 * the robots of the home team as the RED team and the ones of the away team as
 * the BLUE one -- renamed, with the descriptions of the colour they play in and
 * at the start points of its half when they came from the other colour -- each
 * on a local Linda space of its own, and the referee, the one module with local
 * graphics. It is saved in {@link #RESULTS_DIR} and played in the simulator,
 * which shows nothing but the 3D view of the game and the referee
 * ({@link SoccerMatchWindow}); the score is taken from the referee when its clock
 * runs out.
 */
public class SoccerChampionship extends JFrame
{
	private static final long		serialVersionUID = 1L;

	static public final String		TITLE			= "ThinkingCap Soccer Championship";
	static public final String		DEPLOY_DIR		= "./conf/deploy";
	/** Where the deployments of the matches are saved, one folder per session. */
	static public final String		RESULTS_DIR		= "./results/championship";
	/** The world of a match when no team brings one. */
	static public final String		DEFAULT_WORLD	= "./conf/maps/soccer_field_aibo_2007.world";
	/** Module settings that are only there to debug: turned off ("false") in every module of a team. */
	static public final String[]	DEBUG_KEYS		= { "GFX", "LOG", "DEBUG", "VERBOSE", "TRACE" };

	/** The ports of the Linda spaces of a match: they change from one match to the next, so a socket the last one left closing is never in the way. */
	static public final int			GLOBAL_PORT		= 5500;
	static public final int			LOCAL_PORT		= 3000;
	static public final int			PORT_ROUNDS		= 20;
	static public final int			PORTS_MATCH		= 40;		// local spaces of a match at most

	/** How the matches are drawn up. */
	public enum Mode				{ CHAMPIONSHIP, MATCH, EVALUATION }

	/** How a match is going. */
	public enum Status
	{
		NOT_PLAYED ("Not played"), PLAYING ("Playing"), PLAYED ("Played"), STOPPED ("Not played (stopped)");

		public final String		label;
		Status (String label)		{ this.label = label; }
	}

	/* ------------------------------------------------------------------ */
	/* Model                                                               */
	/* ------------------------------------------------------------------ */

	/** A team: a name and the robots of one colour of a deployment, with what else of it a match needs. */
	static public class Team
	{
		public String					name;
		public String					color;				// the colour the robots had in the deployment (SoccerTeam.RED, BLUE)
		public File						source;				// the deployment they come from
		public String					world;				// its world (null: none)
		public DeployArch.Module		referee;			// its referee (null: none)
		public List<DeployArch.Robot>	robots	= new ArrayList<DeployArch.Robot> ();

		public String toString ()
		{
			return name + "  (" + robots.size () + " robots, " + color + " of " + ((source != null) ? source.getName () : "?") + ")";
		}
	}

	/** A match: the home team plays as the RED team, the away team as the BLUE one. */
	static public class Match
	{
		public Team				home, away;
		public Status			status	= Status.NOT_PLAYED;
		public int				red = -1, blue = -1;		// the score (-1: none yet)
		public File				deployment;					// the last one played

		public Match (Team home, Team away)		{ this.home = home; this.away = away; }

		public String result ()		{ return (red < 0) ? "" : (red + " - " + blue); }
	}

	protected Mode							mode		= Mode.CHAMPIONSHIP;
	protected DefaultListModel<Team>		teams		= new DefaultListModel<Team> ();
	protected List<Match>					matches		= new ArrayList<Match> ();
	protected DeployArch					dropped;					// the deployment dropped last (null: none)
	protected File							droppedFile;
	protected Match							playing;					// the match being played (null: none)
	protected SoccerMatchWindow				matchWindow;
	protected int							played;						// matches started in this session (for the ports and the files)
	protected File							sessionDir;					// where this session saves its matches

	/* GUI */
	protected JLabel						dropLabel;
	protected JComboBox<String>				colorBox;
	protected JTextField					nameField;
	protected JList<Team>					teamList;
	protected MatchModel					matchModel;
	protected JTable						matchTable;
	protected JSpinner						durationSpinner;
	protected JLabel						statusLabel;

	public SoccerChampionship ()
	{
		super (TITLE);
		buildGUI ();
		setDefaultCloseOperation (DO_NOTHING_ON_CLOSE);
		addWindowListener (new WindowAdapter ()
		{
			public void windowClosing (WindowEvent e)		{ quit (); }
		});
		setSize (1000, 650);
		setLocationRelativeTo (null);
	}

	/* ------------------------------------------------------------------ */
	/* GUI construction                                                    */
	/* ------------------------------------------------------------------ */

	private void buildGUI ()
	{
		JPanel		north = new JPanel (new BorderLayout ());
		north.add (buildToolBar (), BorderLayout.NORTH);
		north.add (buildTeamBar (), BorderLayout.CENTER);

		teamList	= new JList<Team> (teams);
		teamList.setSelectionMode (ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		teamList.setToolTipText ("Teams added. Select one for the reference of an evaluation, two for a match; Delete removes the selected ones");
		teamList.getInputMap ().put (KeyStroke.getKeyStroke (KeyEvent.VK_DELETE, 0), "removeTeams");
		teamList.getInputMap ().put (KeyStroke.getKeyStroke (KeyEvent.VK_BACK_SPACE, 0), "removeTeams");
		teamList.getActionMap ().put ("removeTeams", new javax.swing.AbstractAction ()
		{
			private static final long serialVersionUID = 1L;
			public void actionPerformed (java.awt.event.ActionEvent e)		{ removeTeams (); }
		});
		JScrollPane	left = new JScrollPane (teamList);
		left.setBorder (BorderFactory.createTitledBorder ("Teams"));

		matchModel	= new MatchModel ();
		matchTable	= new JTable (matchModel);
		matchTable.setRowHeight (Math.max (matchTable.getRowHeight (), 26));
		matchTable.setSelectionMode (ListSelectionModel.SINGLE_SELECTION);
		matchTable.getTableHeader ().setReorderingAllowed (false);
		PlayButton	pb = new PlayButton ();
		matchTable.getColumnModel ().getColumn (MatchModel.C_PLAY).setCellRenderer (pb);
		matchTable.getColumnModel ().getColumn (MatchModel.C_PLAY).setCellEditor (pb);
		matchTable.getColumnModel ().getColumn (MatchModel.C_PLAY).setMaxWidth (90);
		matchTable.getColumnModel ().getColumn (MatchModel.C_PLAY).setPreferredWidth (80);
		matchTable.getColumnModel ().getColumn (MatchModel.C_RESULT).setPreferredWidth (70);
		JScrollPane	right = new JScrollPane (matchTable);
		right.setBorder (BorderFactory.createTitledBorder ("Matches"));

		JSplitPane	split = new JSplitPane (JSplitPane.HORIZONTAL_SPLIT, left, right);
		split.setResizeWeight (0.3);
		split.setDividerLocation (300);

		statusLabel	= new JLabel (" ");
		statusLabel.setBorder (BorderFactory.createEmptyBorder (3, 6, 3, 6));

		getContentPane ().setLayout (new BorderLayout ());
		getContentPane ().add (north, BorderLayout.NORTH);
		getContentPane ().add (split, BorderLayout.CENTER);
		getContentPane ().add (statusLabel, BorderLayout.SOUTH);
	}

	private JToolBar buildToolBar ()
	{
		JToolBar		tb = new JToolBar ();
		ButtonGroup		group = new ButtonGroup ();

		tb.setFloatable (false);
		tb.add (modeButton ("Championship", Mode.CHAMPIONSHIP, "Every team against every other", group));
		tb.add (modeButton ("Match", Mode.MATCH, "One match: the two teams selected, or the first two", group));
		tb.add (modeButton ("Evaluation", Mode.EVALUATION, "Every team against the reference: the team selected, or the first one", group));
		tb.add (Box.createHorizontalGlue ());

		durationSpinner	= new JSpinner (new SpinnerNumberModel (tc.modules.Supervisor.DURATION, 10, 7200, 30));
		durationSpinner.setToolTipText ("How long a match lasts, in seconds of the referee's clock (it runs only while the game is PLAYING)");
		durationSpinner.setMaximumSize (new Dimension (80, durationSpinner.getPreferredSize ().height));
		tb.add (new JLabel ("Duration [s] "));
		tb.add (durationSpinner);
		tb.addSeparator ();

		JButton			gen = new JButton ("Generate");
		gen.setToolTipText ("Draws up the matches of the teams, as the mode says");
		gen.addActionListener (_ -> generate ());
		tb.add (gen);
		return tb;
	}

	private JToggleButton modeButton (String text, final Mode m, String tip, ButtonGroup group)
	{
		JToggleButton	b = new JToggleButton (text, m == mode);

		b.setToolTipText (tip);
		b.addActionListener (_ -> mode = m);
		group.add (b);
		return b;
	}

	private JPanel buildTeamBar ()
	{
		JPanel		p = new JPanel (new BorderLayout (8, 0));

		p.setBorder (BorderFactory.createEmptyBorder (6, 6, 6, 6));
		dropLabel	= new JLabel ("Drop a .deploy file here (or click to choose one)", SwingConstants.CENTER);
		dropLabel.setBorder (BorderFactory.createCompoundBorder (
				BorderFactory.createDashedBorder (Color.GRAY, 4, 4),
				BorderFactory.createEmptyBorder (10, 10, 10, 10)));
		dropLabel.setPreferredSize (new Dimension (380, 44));
		dropLabel.setTransferHandler (new DeployDrop ());
		dropLabel.addMouseListener (new MouseAdapter ()
		{
			public void mouseClicked (MouseEvent e)		{ chooseDeployment (); }
		});
		p.add (dropLabel, BorderLayout.CENTER);

		JPanel		east = new JPanel (new FlowLayout (FlowLayout.RIGHT, 6, 0));
		colorBox	= new JComboBox<String> (new String[] { SoccerTeam.RED, SoccerTeam.BLUE });
		colorBox.setToolTipText ("The robots of the deployment that make the team: the RED ones or the BLUE ones");
		nameField	= new JTextField (16);
		nameField.setToolTipText ("The name of the team");
		nameField.addActionListener (_ -> addTeam ());
		JButton		add = new JButton ("Add");
		add.setToolTipText ("Adds the team: the robots of the colour chosen in the deployment dropped, with their debug settings off");
		add.addActionListener (_ -> addTeam ());
		east.add (colorBox);
		east.add (new JLabel ("Name"));
		east.add (nameField);
		east.add (add);
		p.add (east, BorderLayout.EAST);
		return p;
	}

	/* ------------------------------------------------------------------ */
	/* Teams                                                               */
	/* ------------------------------------------------------------------ */

	/** Takes a .deploy dropped or chosen: the teams of it are added with Add. */
	public void setDeployment (File f)
	{
		try
		{
			DeployArch	d = DeployArch.load (f);
			int			red = robotsOf (d, SoccerTeam.RED).size (), blue = robotsOf (d, SoccerTeam.BLUE).size ();

			if (red + blue == 0)
			{
				JOptionPane.showMessageDialog (this, f.getName () + " has no RED nor BLUE robots (by their names or descriptions).", TITLE, JOptionPane.WARNING_MESSAGE);
				return;
			}
			dropped		= d;
			droppedFile	= f;
			dropLabel.setText (f.getName () + ":  " + red + " RED, " + blue + " BLUE");
			dropLabel.setToolTipText (f.getPath ());
			if ((red == 0) || (blue == 0))		colorBox.setSelectedItem ((red > 0) ? SoccerTeam.RED : SoccerTeam.BLUE);
			if (nameField.getText ().trim ().length () == 0)
			{
				String	n = f.getName ();
				nameField.setText (n.endsWith ("." + DeployArch.EXTENSION) ? n.substring (0, n.length () - DeployArch.EXTENSION.length () - 1) : n);
			}
			nameField.requestFocusInWindow ();
			nameField.selectAll ();
			status ("Deployment " + f.getName () + " loaded: choose the colour and name the team");
		} catch (Exception e)
		{
			JOptionPane.showMessageDialog (this, "The deployment " + f.getName () + " cannot be loaded:\n" + e, TITLE, JOptionPane.ERROR_MESSAGE);
		}
	}

	private void chooseDeployment ()
	{
		File			dir = (droppedFile != null) ? droppedFile.getParentFile () : new File (DEPLOY_DIR);
		JFileChooser	fc = new JFileChooser ((dir != null) && dir.isDirectory () ? dir : new File ("."));

		fc.setFileFilter (new FileNameExtensionFilter ("Deployment architectures (*.deploy)", DeployArch.EXTENSION));
		if (fc.showOpenDialog (this) == JFileChooser.APPROVE_OPTION)		setDeployment (fc.getSelectedFile ());
	}

	/** Adds a team: the robots of the colour chosen in the deployment dropped, with their debug settings off. */
	public void addTeam ()
	{
		String		name = nameField.getText ().trim ();
		String		color = (String) colorBox.getSelectedItem ();

		if (dropped == null)
		{
			JOptionPane.showMessageDialog (this, "Drop a .deploy file first: the team is taken from it.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}
		if (name.length () == 0)
		{
			JOptionPane.showMessageDialog (this, "Give the team a name.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}
		for (int i = 0; i < teams.size (); i++)
			if (teams.get (i).name.equalsIgnoreCase (name))
			{
				JOptionPane.showMessageDialog (this, "There is a team called " + teams.get (i).name + " already.", TITLE, JOptionPane.WARNING_MESSAGE);
				return;
			}

		List<DeployArch.Robot>	robots = robotsOf (dropped, color);
		if (robots.isEmpty ())
		{
			JOptionPane.showMessageDialog (this, droppedFile.getName () + " has no " + color + " robots.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}

		Team		t = new Team ();
		t.name		= name;
		t.color		= color;
		t.source	= droppedFile;
		t.world		= dropped.getWorldFile ();
		t.referee	= refereeOf (dropped);
		for (DeployArch.Robot r : robots)
		{
			DeployArch.Robot	c = r.copy ();
			debugOff (c);
			t.robots.add (c);
		}
		teams.addElement (t);
		nameField.setText ("");
		status ("Team " + name + " added: " + t.robots.size () + " robots");
	}

	private void removeTeams ()
	{
		List<Team>	sel = teamList.getSelectedValuesList ();

		for (Team t : sel)
		{
			if ((playing != null) && ((playing.home == t) || (playing.away == t)))		continue;	// it is on the field
			teams.removeElement (t);
		}
	}

	/** The colour of a robot (SoccerTeam.RED, BLUE): by its name, RED-1, BLUE-2 ..., or else by its description, aibo-red.robot ...; null when neither says. */
	static public String colorOf (DeployArch.Robot r)
	{
		String		n = (r.name != null) ? r.name.trim ().toUpperCase (Locale.ROOT) : "";
		String		desc = (r.virtualRobot != null) ? r.virtualRobot.get ("DESC") : null;

		if (n.startsWith (SoccerTeam.RED))			return SoccerTeam.RED;
		if (n.startsWith (SoccerTeam.BLUE))			return SoccerTeam.BLUE;
		if (desc != null)
		{
			String	d = new File (desc).getName ().toUpperCase (Locale.ROOT);

			if (d.contains (SoccerTeam.RED))		return SoccerTeam.RED;
			if (d.contains (SoccerTeam.BLUE))		return SoccerTeam.BLUE;
		}
		return null;
	}

	/** The robots of a colour of a deployment, in its order. */
	static public List<DeployArch.Robot> robotsOf (DeployArch d, String color)
	{
		List<DeployArch.Robot>	l = new ArrayList<DeployArch.Robot> ();

		for (DeployArch.Robot r : d.robots)
			if (color.equals (colorOf (r)))		l.add (r);
		return l;
	}

	/** The referee of a deployment: its supervisor of class {@link SoccerRefereeSimul}, a copy (null when it has none). */
	static public DeployArch.Module refereeOf (DeployArch d)
	{
		for (DeployArch.Module m : d.supervisors)
			if (SoccerRefereeSimul.class.getName ().equals (m.get ("CLASS")))		return m.copy ();
		return null;
	}

	/** Every debug setting of the modules of a robot (router and virtual robot included) turned off. */
	static public void debugOff (DeployArch.Robot r)
	{
		List<DeployArch.Module>	all = new ArrayList<DeployArch.Module> (r.modules);

		if (r.router != null)			all.add (r.router);
		if (r.virtualRobot != null)		all.add (r.virtualRobot);
		for (DeployArch.Module m : all)
			for (String k : DEBUG_KEYS)
				if (m.properties.containsKey (k))		m.set (k, "false");
	}

	/** The referee of a match when no team brings one: as in aibo-hfsm-4x4.deploy. */
	static public DeployArch.Module newReferee ()
	{
		DeployArch.Module	m = new DeployArch.Module ("Supervisor");

		m.set ("TYPE", "Supervisor");
		m.set ("MODE", "shared");
		m.set ("PASSIVE", "false");
		m.set ("GFX", "true");
		m.set ("EXTIME", "100");
		m.set ("CLASS", SoccerRefereeSimul.class.getName ());
		m.set ("POLLED", "false");
		m.set ("QUEUED", "false");
		return m;
	}

	/* ------------------------------------------------------------------ */
	/* Matches                                                             */
	/* ------------------------------------------------------------------ */

	/** Draws up the matches of the teams, as the mode says. */
	public void generate ()
	{
		List<Team>	all = new ArrayList<Team> ();
		List<Team>	sel = teamList.getSelectedValuesList ();
		List<Match>	l = new ArrayList<Match> ();

		for (int i = 0; i < teams.size (); i++)		all.add (teams.get (i));
		if (all.size () < 2)
		{
			JOptionPane.showMessageDialog (this, "Add two teams at least.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}
		if (playing != null)
		{
			JOptionPane.showMessageDialog (this, "A match is being played: end it first.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}
		boolean		results = false;
		for (Match m : matches)		results |= (m.status == Status.PLAYED);
		if (results && (JOptionPane.showConfirmDialog (this, "The matches played so far and their results will be discarded. Go on?", TITLE,
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION))
			return;

		switch (mode)
		{
		case CHAMPIONSHIP:
			// every team against every other, once; who plays at home (RED) alternates
			for (int i = 0; i < all.size (); i++)
				for (int j = i + 1; j < all.size (); j++)
					l.add (((i + j) % 2 == 0) ? new Match (all.get (i), all.get (j)) : new Match (all.get (j), all.get (i)));
			break;

		case MATCH:
			// the two teams selected, or else the first two
			if (sel.size () >= 2)		l.add (new Match (sel.get (0), sel.get (1)));
			else						l.add (new Match (all.get (0), all.get (1)));
			break;

		case EVALUATION:
			// every team against the reference: the team selected, or else the first one
			Team	ref = (sel.size () == 1) ? sel.get (0) : all.get (0);
			for (Team t : all)
				if (t != ref)		l.add (new Match (t, ref));
			break;
		}
		matches	= l;
		matchModel.fireTableDataChanged ();
		status (l.size () + " matches drawn up (" + mode.name ().toLowerCase (Locale.ROOT) + ")");
	}

	/** Plays a match: its deployment made and saved, and the simulator started with it. Playing it again stops it. */
	public void play (int row)
	{
		if ((row < 0) || (row >= matches.size ()))		return;
		Match		m = matches.get (row);

		if (playing != null)
		{
			if (playing == m)			{ matchWindow.end (); return; }
			JOptionPane.showMessageDialog (this, "A match is being played: " + playing.home.name + " - " + playing.away.name + ". End it first.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}

		List<String>	warnings = new ArrayList<String> ();
		int				round = played % PORT_ROUNDS;
		DeployArch		d = matchDeployment (m.home, m.away, GLOBAL_PORT + round, LOCAL_PORT + round * PORTS_MATCH, ((Number) durationSpinner.getValue ()).intValue (), warnings);
		if (!warnings.isEmpty () && (JOptionPane.showConfirmDialog (this, String.join ("\n", warnings) + "\n\nPlay it anyway?", TITLE,
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION))
			return;

		File		f;
		try
		{
			f	= matchFile (m);
			d.save (f);
		} catch (IOException e)
		{
			JOptionPane.showMessageDialog (this, "The deployment of the match cannot be saved:\n" + e, TITLE, JOptionPane.ERROR_MESSAGE);
			return;
		}
		played++;
		m.deployment	= f;
		m.status		= Status.PLAYING;
		m.red			= -1;
		m.blue			= -1;
		playing			= m;
		matchModel.fireTableDataChanged ();
		status ("Playing " + m.home.name + " (RED) - " + m.away.name + " (BLUE): " + f.getPath ());

		matchWindow	= new SoccerMatchWindow (new MatchListener (m));
		if (!matchWindow.play (f))
		{
			// closed () put it back
			status ("The match " + m.home.name + " - " + m.away.name + " could not be played");
		}
	}

	/** What the simulator says of a match: the score, its end, and that it is gone. */
	protected class MatchListener implements SoccerMatchWindow.Listener
	{
		protected final Match		match;

		MatchListener (Match match)		{ this.match = match; }

		public void score (SoccerMatchWindow w, int red, int blue)
		{
			match.red	= red;
			match.blue	= blue;
			matchModel.fireTableDataChanged ();
		}

		public void finished (SoccerMatchWindow w, int red, int blue)
		{
			match.red		= red;
			match.blue		= blue;
			match.status	= Status.PLAYED;
			matchModel.fireTableDataChanged ();
			status ("Finished: " + match.home.name + " " + red + " - " + blue + " " + match.away.name + " (close the 3D view to go on)");
		}

		public void closed (SoccerMatchWindow w)
		{
			if (match.status != Status.PLAYED)
			{
				match.status	= Status.STOPPED;
				status ("Stopped: " + match.home.name + " - " + match.away.name + " (" + (match.red < 0 ? "no score" : match.result () + " when stopped") + ")");
			}
			if (playing == match)
			{
				playing		= null;
				matchWindow	= null;
			}
			matchModel.fireTableDataChanged ();
			// the simulator took the hosting of the windows of the modules: it is gone with it
			tc.runtime.thread.StdThread.setHostFrame (null);
		}
	}

	/**
	 * The deployment of a match, after aibo-hfsm-4x4.deploy: the world of the home
	 * team (or of the away team, or {@link #DEFAULT_WORLD}), a global Linda space,
	 * the home team as the RED team and the away team as the BLUE one, every robot
	 * on a local Linda space of its own, and the referee (of the home team, or of
	 * the away team, or a new one) with the names of the teams and of their robots
	 * and the duration of the match. What may not come out right is said in
	 * <code>warnings</code>.
	 */
	static public DeployArch matchDeployment (Team home, Team away, int globalPort, int localPort, int duration, List<String> warnings)
	{
		DeployArch			d = new DeployArch ();
		Set<String>			names = new LinkedHashSet<String> ();
		List<String>		red, blue;
		DeployArch.Module	ref;

		d.setWorldFile ((home.world != null) ? home.world : (away.world != null) ? away.world : DEFAULT_WORLD);
		if ((home.world != null) && (away.world != null) && !home.world.equals (away.world))
			warnings.add ("The teams come from different worlds: the match is played in " + home.world + ".");
		d.globalLinda	= new DeployArch.Linda ("localhost", globalPort, true);
		red		= addTeam (d, home, SoccerTeam.RED, localPort, names, warnings);
		blue	= addTeam (d, away, SoccerTeam.BLUE, localPort + red.size (), names, warnings);
		if (d.robots.size () > tcapps.tcsimulator.simulator.Simulator.MAX_ROBOTS)
			warnings.add ("The match has " + d.robots.size () + " robots, and the simulator takes " + tcapps.tcsimulator.simulator.Simulator.MAX_ROBOTS + " at most.");

		ref	= (home.referee != null) ? home.referee.copy () : (away.referee != null) ? away.referee.copy () : newReferee ();
		ref.set ("GFX", "true");											// the referee is the one window of the match
		ref.set ("TEAM1", home.name);										// the red team (Net1)
		ref.set ("TEAM2", away.name);										// the blue team (Net2)
		ref.set ("ROBOTS1", String.join (", ", red));
		ref.set ("ROBOTS2", String.join (", ", blue));
		if (duration > 0)		ref.set ("DURATION", Integer.toString (duration));
		d.supervisors.add (ref);
		return d;
	}

	/**
	 * The robots of a team into a match as the team of a colour: renamed after it
	 * (BLUE-4 plays as RED-4: the referee knows the keepers and the first robots
	 * by those names), and, when they change colour, with the description of
	 * that colour and at the start point of the half of that colour (the blue
	 * team the first {@link SoccerRefereeSimul#TEAM_STARTS} of the world, the red
	 * one the next). The names of the robots, in order.
	 */
	static protected List<String> addTeam (DeployArch d, Team t, String color, int port, Set<String> names, List<String> warnings)
	{
		List<String>	l = new ArrayList<String> ();
		boolean			swap = !color.equals (t.color);
		int				block = SoccerTeam.RED.equals (color) ? SoccerRefereeSimul.TEAM_STARTS : 0;

		for (int i = 0; i < t.robots.size (); i++)
		{
			DeployArch.Robot	r = t.robots.get (i).copy ();
			String				old = (r.name != null) ? r.name.trim () : "";
			String				up = old.toUpperCase (Locale.ROOT);
			String				n;

			// the name: the colour, and the number it had
			if (up.startsWith (t.color))		n = color + old.substring (t.color.length ());
			else								n = color + "-" + (i + 1);
			if (!names.add (n))
			{
				n	= color + "-" + (i + 1);
				for (int k = i + 1; !names.add (n); k++)		n = color + "-" + (k + 1);
			}
			r.name	= n;
			l.add (n);

			// what it looks like: the description of its colour
			if (swap && (r.virtualRobot != null))
			{
				String	desc = r.virtualRobot.get ("DESC");
				String	other = swapColor (desc, t.color, color);

				if ((other != null) && new File (other).isFile ())		r.virtualRobot.set ("DESC", other);
				else if (desc != null)
					warnings.add (n + " (" + old + " of " + t.name + ") keeps its description " + desc + ": there is no " + color + " one (" + other + ").");
			}

			// where it starts: in the half of its colour
			int		si = DeployArch.startIndex (r.start);
			if (si < 0)			si = block + i;
			else if (swap)		si = block + (si % SoccerRefereeSimul.TEAM_STARTS);
			r.start	= DeployArch.startName (si);

			// a local Linda space of its own, and a router to the global one
			r.linda	= new DeployArch.Linda ("localhost", port + i, true);
			if (r.router == null)		r.router = DeployArch.newRouter ();
			d.robots.add (r);
		}
		return l;
	}

	/** A description of a robot for the other colour: the name of its file with the colour changed (aibo-blue.robot, aibo-red.robot); null when it does not say one. */
	static protected String swapColor (String desc, String from, String to)
	{
		if (desc == null)			return null;

		int		slash = Math.max (desc.lastIndexOf ('/'), desc.lastIndexOf ('\\'));
		String	dir = desc.substring (0, slash + 1), file = desc.substring (slash + 1);
		int		k = file.toLowerCase (Locale.ROOT).indexOf (from.toLowerCase (Locale.ROOT));

		if (k < 0)					return null;
		String	rep = file.substring (k, k + from.length ());
		rep	= rep.equals (rep.toUpperCase (Locale.ROOT)) ? to.toUpperCase (Locale.ROOT) : to.toLowerCase (Locale.ROOT);
		return dir + file.substring (0, k) + rep + file.substring (k + from.length ());
	}

	/** The file a match is saved in: the folder of this session in {@link #RESULTS_DIR}, numbered as it is played. */
	protected File matchFile (Match m) throws IOException
	{
		if (sessionDir == null)
			sessionDir	= new File (RESULTS_DIR, new SimpleDateFormat ("yyyyMMdd-HHmmss").format (new Date ()));
		if (!sessionDir.isDirectory () && !sessionDir.mkdirs ())
			throw new IOException ("The folder " + sessionDir.getPath () + " cannot be made");
		return new File (sessionDir, String.format ("%02d-%s-vs-%s.%s", played + 1, fileName (m.home.name), fileName (m.away.name), DeployArch.EXTENSION));
	}

	static private String fileName (String s)		{ return s.replaceAll ("[^A-Za-z0-9_.-]+", "_"); }

	/* ------------------------------------------------------------------ */
	/* Table of matches                                                    */
	/* ------------------------------------------------------------------ */

	protected class MatchModel extends AbstractTableModel
	{
		private static final long		serialVersionUID = 1L;

		static public final int		C_HOME = 0, C_AWAY = 1, C_STATUS = 2, C_RESULT = 3, C_PLAY = 4;
		private final String[]		COLS = { "Home (RED)", "Away (BLUE)", "Status", "Result", "" };

		public int		getRowCount ()						{ return matches.size (); }
		public int		getColumnCount ()					{ return COLS.length; }
		public String	getColumnName (int c)				{ return COLS[c]; }
		public boolean	isCellEditable (int r, int c)		{ return c == C_PLAY; }

		public Object getValueAt (int r, int c)
		{
			Match	m = matches.get (r);

			switch (c)
			{
			case C_HOME:		return m.home.name;
			case C_AWAY:		return m.away.name;
			case C_STATUS:		return m.status.label;
			case C_RESULT:		return m.result ();
			default:			return (m == playing) ? "Stop" : "Play";
			}
		}
	}

	/** The Play button of a row (Stop while its match is being played). */
	protected class PlayButton extends AbstractCellEditor implements TableCellRenderer, TableCellEditor
	{
		private static final long		serialVersionUID = 1L;

		protected final JButton		renderer = new JButton ("Play");
		protected final JButton		editor = new JButton ("Play");
		protected int				row = -1;

		PlayButton ()
		{
			editor.addActionListener (_ ->
			{
				final int	r = row;
				fireEditingStopped ();
				SwingUtilities.invokeLater (() -> play (r));
			});
		}

		public Component getTableCellRendererComponent (JTable t, Object value, boolean sel, boolean focus, int r, int c)
		{
			renderer.setText (String.valueOf (value));
			return renderer;
		}

		public Component getTableCellEditorComponent (JTable t, Object value, boolean sel, int r, int c)
		{
			row	= r;
			editor.setText (String.valueOf (value));
			return editor;
		}

		public Object getCellEditorValue ()		{ return null; }
	}

	/* ------------------------------------------------------------------ */
	/* Drag and drop                                                       */
	/* ------------------------------------------------------------------ */

	/** Takes a .deploy file dropped on the drop area. */
	protected class DeployDrop extends TransferHandler
	{
		private static final long		serialVersionUID = 1L;

		public boolean canImport (TransferSupport s)
		{
			return s.isDataFlavorSupported (DataFlavor.javaFileListFlavor);
		}

		public boolean importData (TransferSupport s)
		{
			if (!canImport (s))		return false;
			try
			{
				@SuppressWarnings ("unchecked")
				List<File>	files = (List<File>) s.getTransferable ().getTransferData (DataFlavor.javaFileListFlavor);

				for (File f : files)
					if (f.getName ().toLowerCase (Locale.ROOT).endsWith ("." + DeployArch.EXTENSION))
					{
						setDeployment (f);
						return true;
					}
				JOptionPane.showMessageDialog (SoccerChampionship.this, "Drop a deployment (*." + DeployArch.EXTENSION + ").", TITLE, JOptionPane.WARNING_MESSAGE);
			} catch (Exception e) { e.printStackTrace (); }
			return false;
		}
	}

	/* ------------------------------------------------------------------ */

	protected void status (String text)		{ statusLabel.setText (text); }

	/** Ends the match being played, if any, and the application. */
	public void quit ()
	{
		if ((playing != null) && (JOptionPane.showConfirmDialog (this, "A match is being played. Stop it and quit?", TITLE,
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION))
			return;
		if (matchWindow != null)		matchWindow.end ();
		dispose ();
		System.exit (0);
	}

	static public void main (String[] args)
	{
		try
		{
			System.setProperty ("apple.laf.useScreenMenuBar", "false");
			UIManager.setLookAndFeel (UIManager.getSystemLookAndFeelClassName ());
		} catch (Exception e) { }

		SwingUtilities.invokeLater (() ->
		{
			SoccerChampionship	win = new SoccerChampionship ();
			win.setVisible (true);
			for (String a : args)		win.setDeployment (new File (a));		// a deployment to take teams from, as if dropped
		});
	}
}
