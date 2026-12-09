/*
 * (c) 2026 Humberto Martinez Barbera
 */

package tcrob.umu.soccer;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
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

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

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
 * ({@link SoccerRefereeSimul}), when it has one, go with the team. Every match
 * of a league is played on one field: the world of the first deployment a team
 * was taken from (said under the drop area, and kept with the league).
 *
 * A team may also be dropped as the folder a student hands in, with the
 * behaviours, the machines of states and the deployment the student changed
 * (programs/lua/aibo-soccer, an hfsm folder, a deploy folder): the deployment is
 * the one of the folder, and the files it names are the ones of the folder, or
 * the ones of the project when the folder does not have them, put together in a
 * folder of the team so that two versions of the same files can meet in a
 * match ({@link SoccerTeamFolder}).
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
 *
 * A league -- the mode, the duration of the matches, the teams and the matches
 * drawn up, with how they went -- is kept in a <code>.league</code> file (JSON,
 * {@link LeagueFile}), in {@link #DEPLOY_DIR} unless said otherwise. The robots
 * of every team go in it whole; the files a team dropped as a folder runs
 * ({@link SoccerTeamFolder}) are kept beside it, in a folder named after it
 * (<code>name.teams</code>), so that the league can be played again, and moved,
 * with them.
 */
public final class SoccerChampionship extends JFrame
{
	private static final long		serialVersionUID = 1L;

	static public final String		TITLE			= "ThinkingCap Soccer Championship";
	static public final String		DEPLOY_DIR		= "./conf/deploy";
	/** The extension of the files of the leagues, and of the folder of their teams (name.teams). */
	static public final String		LEAGUE_EXT		= "league";
	static public final String		TEAMS_EXT		= "teams";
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
		NOT_PLAYED ("Not played"), PLAYING ("Playing"), PLAYED ("Played"), STOPPED ("Not played (stopped)"), ERROR ("Not played (error)");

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
		public SoccerTeamFolder			folder;				// the folder of the team, when it was dropped as one (null: a deployment alone)
		public String					world;				// its world (null: none)
		public DeployArch.Module		referee;			// its referee (null: none)
		public List<DeployArch.Robot>	robots	= new ArrayList<DeployArch.Robot> ();

		public String toString ()
		{
			return name + "  (" + robots.size () + " robots, " + color + " of " + deployName () + ")";
		}

		/** The deployment the robots of the team were taken from (the one of the deploy folder, for a folder). */
		public String deployFile ()					{ return (source != null) ? source.getName () : "?"; }

		/** What the team was taken from: the folder of the student, or the deployment. */
		public String deployName ()
		{
			if (folder != null)		return folder.folder ().getName () + "/";
			return (source != null) ? source.getName () : "?";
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
	protected transient List<Match>					matches		= new ArrayList<Match> ();
	protected transient DeployArch					dropped;					// the deployment dropped last (null: none)
	protected File							droppedFile;
	protected File							droppedFolder;				// the folder it was taken from, when a folder was dropped (null: a .deploy)
	protected transient Match							playing;					// the match being played (null: none)
	protected SoccerMatchWindow				matchWindow;
	protected boolean						stopping;					// the match being played is being ended (its threads and ports not yet free)
	protected JButton						generateButton, removeButton;	// not while a match is played
	protected JButton						playAllButton;				// Play All, and Stop while the matches are played one after another
	protected boolean						sequence;					// the matches are being played one after another (Play All)
	protected final transient java.util.Set<Match>	tried	= new java.util.HashSet<Match> ();	// the matches the sequence has started (each once)
	protected transient javax.swing.Timer	nextTimer;					// ends a match the sequence finished, a little after, for its score to be seen
	/** How long the final score of a match the sequence plays is shown before it goes on [ms]. */
	static public final int					SEQUENCE_PAUSE	= 3000;
	protected JMenuItem						removeItem, newItem, loadItem;
	protected int							played;						// matches started in this session (for the ports and the files)
	protected File							sessionDir;					// where this session saves its matches
	protected File							leagueFile;					// the league loaded or saved last (null: none)
	protected boolean						modified;					// changed since it was loaded or saved
	protected final transient Map<Mode, JToggleButton>	modeButtons	= new EnumMap<Mode, JToggleButton> (Mode.class);

	/* GUI */
	protected JLabel						dropLabel;
	protected JComboBox<String>				colorBox;
	protected JTextField					nameField;
	protected JTable						teamTable;					// the teams, one a row (see TeamModel)
	protected TeamModel						teamModel;
	protected JLabel						worldLabel;					// the field of the league, under the drop area
	protected String						world;						// the field of the league: the world of the first deployment taken (null: none yet)
	protected MatchModel					matchModel;
	protected JTable						matchTable;
	protected JSpinner						durationSpinner;
	protected JLabel						statusLabel;

	public SoccerChampionship ()
	{
		super (TITLE);
		buildGUI ();
		setJMenuBar (buildMenuBar ());
		updateTitle ();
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

		teamModel	= new TeamModel ();
		teamTable	= new JTable (teamModel);
		teamTable.setSelectionMode (ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		teamTable.getTableHeader ().setReorderingAllowed (false);
		teamTable.setFillsViewportHeight (true);
		teamTable.getColumnModel ().getColumn (TeamModel.C_PLAYERS).setPreferredWidth (55);
		teamTable.getColumnModel ().getColumn (TeamModel.C_PLAYERS).setMaxWidth (70);
		teamTable.getColumnModel ().getColumn (TeamModel.C_COLOR).setPreferredWidth (50);
		teamTable.getColumnModel ().getColumn (TeamModel.C_COLOR).setMaxWidth (70);
		teamTable.setToolTipText ("Teams added. Select one for the reference of an evaluation, two for a match; Delete removes the selected ones");
		teamTable.getInputMap (JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put (KeyStroke.getKeyStroke (KeyEvent.VK_DELETE, 0), "removeTeams");
		teamTable.getInputMap (JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put (KeyStroke.getKeyStroke (KeyEvent.VK_BACK_SPACE, 0), "removeTeams");
		teamTable.getActionMap ().put ("removeTeams", new javax.swing.AbstractAction ()
		{
			private static final long serialVersionUID = 1L;
			public void actionPerformed (java.awt.event.ActionEvent e)		{ removeTeams (); }
		});
		JPopupMenu	popup = new JPopupMenu ();
		removeItem	= new JMenuItem ("Remove");
		removeItem.addActionListener (_ -> removeTeams ());
		popup.add (removeItem);
		teamTable.addMouseListener (new MouseAdapter ()
		{
			public void mousePressed (MouseEvent e)		{ popup (e); }
			public void mouseReleased (MouseEvent e)	{ popup (e); }

			private void popup (MouseEvent e)
			{
				if (!e.isPopupTrigger ())		return;
				int		i = teamTable.rowAtPoint (e.getPoint ());
				if ((i >= 0) && !teamTable.isRowSelected (i))		teamTable.setRowSelectionInterval (i, i);
				if (teamTable.getSelectedRowCount () > 0)			popup.show (teamTable, e.getX (), e.getY ());
			}
		});
		JButton		remove = removeButton = new JButton ("Remove");
		remove.setToolTipText ("Removes the teams selected, and their matches  [Delete]");
		remove.addActionListener (_ -> removeTeams ());
		JPanel		left = new JPanel (new BorderLayout ());
		JPanel		lbar = new JPanel (new FlowLayout (FlowLayout.RIGHT, 4, 2));
		lbar.add (remove);
		left.add (new JScrollPane (teamTable), BorderLayout.CENTER);
		left.add (lbar, BorderLayout.SOUTH);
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

		// the teams and the matches, as wide the one as the other
		left.setPreferredSize (new Dimension (480, 400));
		right.setPreferredSize (new Dimension (480, 400));
		left.setMinimumSize (new Dimension (150, 100));
		right.setMinimumSize (new Dimension (150, 100));
		JSplitPane	split = new JSplitPane (JSplitPane.HORIZONTAL_SPLIT, left, right);
		split.setResizeWeight (0.5);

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
		durationSpinner.addChangeListener (_ -> changed ());
		tb.add (new JLabel ("Duration [s] "));
		tb.add (durationSpinner);
		tb.addSeparator ();

		JButton			gen = generateButton = new JButton ("Generate");
		gen.setToolTipText ("Draws up the matches of the teams, as the mode says");
		gen.addActionListener (_ -> generate ());
		tb.add (gen);
		playAllButton	= new JButton ("Play All");
		playAllButton.setToolTipText ("Plays the matches not played yet, one after another (Stop ends the one being played and the rest)");
		playAllButton.addActionListener (_ -> playAll ());
		tb.add (playAllButton);
		return tb;
	}

	private JToggleButton modeButton (String text, final Mode m, String tip, ButtonGroup group)
	{
		JToggleButton	b = new JToggleButton (text, m == mode);

		b.setToolTipText (tip);
		b.addActionListener (_ -> { if (mode != m)	{ mode = m;	changed (); } });
		group.add (b);
		modeButtons.put (m, b);
		return b;
	}

	private JPanel buildTeamBar ()
	{
		JPanel		p = new JPanel (new BorderLayout (8, 0));

		p.setBorder (BorderFactory.createEmptyBorder (6, 6, 6, 6));
		dropLabel	= new JLabel ("Drop a .deploy file or a team folder here (or click to choose one)", SwingConstants.CENTER);
		dropLabel.setBorder (BorderFactory.createCompoundBorder (
				BorderFactory.createDashedBorder (Color.GRAY, 4, 4),
				BorderFactory.createEmptyBorder (10, 10, 10, 10)));
		dropLabel.setPreferredSize (new Dimension (380, 44));
		dropLabel.setTransferHandler (new DeployDrop ());
		dropLabel.addMouseListener (new MouseAdapter ()
		{
			public void mouseClicked (MouseEvent e)		{ chooseDeployment (); }
		});
		worldLabel	= new JLabel (" ", SwingConstants.CENTER);
		worldLabel.setBorder (BorderFactory.createEmptyBorder (3, 0, 0, 0));
		worldLabel.setFont (worldLabel.getFont ().deriveFont (java.awt.Font.PLAIN));
		JPanel		drop = new JPanel (new BorderLayout ());
		drop.add (dropLabel, BorderLayout.CENTER);
		drop.add (worldLabel, BorderLayout.SOUTH);
		p.add (drop, BorderLayout.CENTER);
		updateWorld ();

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

	/**
	 * Takes a .deploy or the folder of a team dropped or chosen: the teams of it
	 * are added with Add. Of a folder, the deployment it has
	 * ({@link SoccerTeamFolder#findDeployments}; which one, when it has more than
	 * one), and the files the deployment names are taken from the folder when it
	 * has them.
	 */
	public void setDeployment (File f)
	{
		File		folder = null;

		if (f.isDirectory ())
		{
			List<File>	l = SoccerTeamFolder.findDeployments (f);

			if (l.isEmpty ())
			{
				JOptionPane.showMessageDialog (this, "The folder " + f.getName () + " has no deployment (*." + DeployArch.EXTENSION + ").", TITLE, JOptionPane.WARNING_MESSAGE);
				return;
			}
			folder	= f;
			f		= l.get (0);
			if (l.size () > 1)
			{
				String[]	names = new String[l.size ()];
				String		base = folder.getAbsolutePath ();

				for (int i = 0; i < names.length; i++)
				{
					String	p = l.get (i).getAbsolutePath ();
					names[i]	= p.startsWith (base) ? p.substring (base.length () + 1) : p;
				}
				Object		o = JOptionPane.showInputDialog (this, "The folder " + folder.getName () + " has several deployments. Which one is the team's?", TITLE,
														   JOptionPane.QUESTION_MESSAGE, null, names, names[0]);
				if (o == null)		return;
				for (int i = 0; i < names.length; i++)		if (names[i].equals (o))		f = l.get (i);
			}
		}
		try
		{
			DeployArch	d = DeployArch.load (f);
			int			red = robotsOf (d, SoccerTeam.RED).size (), blue = robotsOf (d, SoccerTeam.BLUE).size ();

			if (red + blue == 0)
			{
				JOptionPane.showMessageDialog (this, f.getName () + " has no RED nor BLUE robots (by their names or descriptions).", TITLE, JOptionPane.WARNING_MESSAGE);
				return;
			}
			dropped			= d;
			droppedFile		= f;
			droppedFolder	= folder;
			dropLabel.setText (((folder != null) ? folder.getName () + "/" : "") + f.getName () + ":  " + red + " RED, " + blue + " BLUE");
			dropLabel.setToolTipText (f.getPath ());
			if ((red == 0) || (blue == 0))		colorBox.setSelectedItem ((red > 0) ? SoccerTeam.RED : SoccerTeam.BLUE);
			if (nameField.getText ().trim ().length () == 0)
			{
				String	n = (folder != null) ? folder.getName () : f.getName ();
				nameField.setText (n.endsWith ("." + DeployArch.EXTENSION) ? n.substring (0, n.length () - DeployArch.EXTENSION.length () - 1) : n);
			}
			nameField.requestFocusInWindow ();
			nameField.selectAll ();
			status ("Deployment " + f.getName () + ((folder != null) ? " of the folder " + folder.getName () : "") + " loaded: choose the colour and name the team");

			// a team that is there already, dropped again: overwritten, if it is to be
			Team	same = team (nameField.getText ().trim ());
			if (same != null)
			{
				if (JOptionPane.showConfirmDialog (this, "There is a team called " + same.name + " already. Overwrite it with the one dropped?\n\n"
						+ "Its matches are kept, and the ones it played go back to not played.", TITLE,
						JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION)
				{
					if ((same.color != null) && (robotsOf (d, same.color).size () > 0))		colorBox.setSelectedItem (same.color);
					addTeam (true);
				}
				else
					status ("There is a team called " + same.name + " already: give the one dropped another name");
			}
		} catch (Exception e)
		{
			JOptionPane.showMessageDialog (this, "The deployment " + f.getName () + " cannot be loaded:\n" + e, TITLE, JOptionPane.ERROR_MESSAGE);
		}
	}

	private void chooseDeployment ()
	{
		File			dir = (droppedFile != null) ? droppedFile.getParentFile () : new File (DEPLOY_DIR);
		JFileChooser	fc = new JFileChooser ((dir != null) && dir.isDirectory () ? dir : new File ("."));

		fc.setFileSelectionMode (JFileChooser.FILES_AND_DIRECTORIES);		// a .deploy, or the folder of a team
		fc.setFileFilter (new FileNameExtensionFilter ("Deployment architectures (*.deploy)", DeployArch.EXTENSION));
		if (fc.showOpenDialog (this) == JFileChooser.APPROVE_OPTION)		setDeployment (fc.getSelectedFile ());
	}

	/** The team of a name (the case does not matter), or null. */
	public Team team (String name)
	{
		for (int i = 0; i < teams.size (); i++)
			if (teams.get (i).name.equalsIgnoreCase (name))		return teams.get (i);
		return null;
	}

	/** Adds a team, asking whether to overwrite one of the same name. */
	public void addTeam ()					{ addTeam (false); }

	/**
	 * Adds a team: the robots of the colour chosen in the deployment dropped,
	 * with their debug settings off. A team of the same name is overwritten,
	 * asking first unless <code>overwrite</code>: it takes its place, and its
	 * matches are kept, back to not played when they were played.
	 */
	public void addTeam (boolean overwrite)
	{
		String		name = nameField.getText ().trim ();
		String		color = (String) colorBox.getSelectedItem ();

		if (dropped == null)
		{
			JOptionPane.showMessageDialog (this, "Drop a .deploy file or a team folder first: the team is taken from it.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}
		if (name.length () == 0)
		{
			JOptionPane.showMessageDialog (this, "Give the team a name.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}
		Team		old = team (name);
		if (old != null)
		{
			if ((playing != null) && ((playing.home == old) || (playing.away == old)))
			{
				JOptionPane.showMessageDialog (this, old.name + " is playing a match: end it first.", TITLE, JOptionPane.WARNING_MESSAGE);
				return;
			}
			if (!overwrite && (JOptionPane.showConfirmDialog (this, "There is a team called " + old.name + " already. Overwrite it?\n\n"
					+ "Its matches are kept, and the ones it played go back to not played.", TITLE,
					JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION))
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
		try
		{
			// a folder: what the team runs, from it (or from the project), put together in a folder of its own
			if (droppedFolder != null)
			{
				// a folder of its own, never one in use (the one of the team it overwrites, say)
				File	teamsDir = new File (sessionDir (), "teams");
				File	staging = new File (teamsDir, fileName (name));
				for (int k = 2; staging.exists (); k++)		staging = new File (teamsDir, fileName (name) + "-" + k);
				t.folder	= new SoccerTeamFolder (droppedFolder, staging);
				if (t.world != null)		t.world = t.folder.resolveFile (t.world);
			}
			for (DeployArch.Robot r : robots)
			{
				DeployArch.Robot	c = r.copy ();
				debugOff (c);
				if (t.folder != null)		t.folder.apply (c);
				t.robots.add (c);
			}
		} catch (Exception e)
		{
			e.printStackTrace ();
			JOptionPane.showMessageDialog (this, "The files of the team cannot be put together:\n" + e, TITLE, JOptionPane.ERROR_MESSAGE);
			return;
		}
		if (old != null)
		{
			// in its place, and in its matches
			teams.set (teams.indexOf (old), t);
			for (Match m : matches)
			{
				if ((m.home != old) && (m.away != old))		continue;
				if (m.home == old)		m.home = t;
				if (m.away == old)		m.away = t;
				m.status	= Status.NOT_PLAYED;
				m.red		= -1;
				m.blue		= -1;
			}
			matchModel.fireTableDataChanged ();
			dropFiles (old);
		}
		else
			teams.addElement (t);
		if ((world == null) && (t.world != null))		{ world = t.world;	updateWorld (); }
		changed ();
		nameField.setText ("");
		if (t.folder != null)
		{
			System.out.println ("[SoccerChampionship] Team " + name + " from " + droppedFolder.getPath () + ":");
			for (String n : t.folder.notes ())		System.out.println ("   " + n);
			status ("Team " + name + " added: " + t.robots.size () + " robots, files of " + droppedFolder.getName () + " in " + t.folder.staging ().getPath ());
		}
		else
			status ("Team " + name + " added: " + t.robots.size () + " robots");
	}

	/** Removes the teams selected, with their matches and the files this session put together for them. */
	public void removeTeams ()
	{
		List<Team>	sel = selectedTeams ();
		List<Match>	gone = new ArrayList<Match> ();
		int			done = 0;

		if (sel.isEmpty () || busy ())		return;
		for (Team t : new ArrayList<Team> (sel))
			if ((playing != null) && ((playing.home == t) || (playing.away == t)))
			{
				JOptionPane.showMessageDialog (this, t.name + " is playing a match: it is not removed.", TITLE, JOptionPane.WARNING_MESSAGE);
				sel.remove (t);
			}
		if (sel.isEmpty ())			return;
		for (Match m : matches)
			if (sel.contains (m.home) || sel.contains (m.away))		gone.add (m);
		for (Match m : gone)		if (m.status == Status.PLAYED)		done++;

		String		names = (sel.size () == 1) ? sel.get (0).name : (sel.size () + " teams");
		String		text = "Remove " + names + "?" + (gone.isEmpty () ? "" : "\n\n" + gone.size () + " matches go with " + ((sel.size () == 1) ? "it" : "them")
							 + ((done > 0) ? ", " + done + " of them played" : "") + ".");
		if (JOptionPane.showConfirmDialog (this, text, TITLE, JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION)
			return;
		matches.removeAll (gone);
		for (Team t : sel)
		{
			teams.removeElement (t);
			dropFiles (t);
		}
		matchModel.fireTableDataChanged ();
		changed ();
		status ("Removed " + names + (gone.isEmpty () ? "" : " and " + gone.size () + " matches"));
	}

	/**
	 * The files this session put together for a team that is gone. The ones of a
	 * league are left: the league, as it was saved, still has the team; they go
	 * when it is saved without it.
	 */
	protected void dropFiles (Team t)
	{
		if ((t.folder == null) || (sessionDir == null))		return;

		File	f = t.folder.staging (), s = sessionDir.getAbsoluteFile ();

		if (f.getPath ().startsWith (s.getPath () + File.separator))		SoccerTeamFolder.delete (f);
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
		List<Team>	sel = selectedTeams ();
		List<Match>	l = new ArrayList<Match> ();

		for (int i = 0; i < teams.size (); i++)		all.add (teams.get (i));
		if (all.size () < 2)
		{
			JOptionPane.showMessageDialog (this, "Add two teams at least.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}
		if ((playing != null) || sequence)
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
		changed ();
		status (l.size () + " matches drawn up (" + mode.name ().toLowerCase (Locale.ROOT) + ")");
	}

	/** Plays a match: its deployment made and saved, and the simulator started with it. Playing it again stops it. */
	public void play (int row)
	{
		if ((row < 0) || (row >= matches.size ()))		return;
		Match		m = matches.get (row);

		if (sequence)				return;
		if (playing != null)
		{
			if (playing == m)			{ matchWindow.end (); return; }
			JOptionPane.showMessageDialog (this, "A match is being played: " + playing.home.name + " - " + playing.away.name + ". End it first.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}
		start (m);
	}

	/**
	 * Starts a match (there is none being played). Its warnings are asked about,
	 * unless the matches are played one after another: then the match is not
	 * played, and it is marked as not played for an error, as it is when its
	 * deployment cannot be saved. Whether it was started (closed () follows once
	 * it is over, even when its simulator could not run it).
	 */
	protected boolean start (Match m)
	{

		List<String>	warnings = new ArrayList<String> ();
		int				round = played % PORT_ROUNDS;
		DeployArch		d = matchDeployment (world, m.home, m.away, GLOBAL_PORT + round, LOCAL_PORT + round * PORTS_MATCH, ((Number) durationSpinner.getValue ()).intValue (), warnings);
		if (!warnings.isEmpty () && sequence)
		{
			failed (m, String.join ("; ", warnings));
			return false;
		}
		if (!warnings.isEmpty () && (JOptionPane.showConfirmDialog (this, String.join ("\n", warnings) + "\n\nPlay it anyway?", TITLE,
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION))
			return false;

		File		f;
		try
		{
			f	= matchFile (m);
			d.save (f);
		} catch (IOException e)
		{
			if (sequence)		{ failed (m, "its deployment cannot be saved: " + e);	return false; }
			JOptionPane.showMessageDialog (this, "The deployment of the match cannot be saved:\n" + e, TITLE, JOptionPane.ERROR_MESSAGE);
			return false;
		}
		played++;
		m.deployment	= f;
		m.status		= Status.PLAYING;
		m.red			= -1;
		m.blue			= -1;
		playing			= m;
		stopping		= false;
		matchModel.fireTableDataChanged ();
		updateControls ();
		status ("Playing " + m.home.name + " (RED) - " + m.away.name + " (BLUE): " + f.getPath ());

		matchWindow	= new SoccerMatchWindow (new MatchListener (m));
		if (!matchWindow.play (f))
		{
			// closed () follows, and puts the buttons back
			m.status	= Status.ERROR;
			status ("The match " + m.home.name + " - " + m.away.name + " could not be played");
		}
		return true;
	}

	/** A match that could not be played: marked so, and the reason said. */
	protected void failed (Match m, String why)
	{
		m.status	= Status.ERROR;
		changed ();
		matchModel.fireTableDataChanged ();
		status ("Not played: " + m.home.name + " - " + m.away.name + " (" + why + ")");
		System.err.println ("SoccerChampionship: " + m.home.name + " - " + m.away.name + " not played: " + why);
	}

	/* ------------------------------------------------------------------ */
	/* Play All                                                            */
	/* ------------------------------------------------------------------ */

	/**
	 * Plays the matches not played yet (stopped, or not played for an error, too),
	 * one after another, each one started once its previous one is over for good.
	 * While they are being played it is a Stop: the match being played ends and
	 * is left not played, and so are the rest, for a later Play All to go on with.
	 */
	public void playAll ()
	{
		if (sequence)
		{
			sequence	= false;
			if (nextTimer != null)		nextTimer.stop ();
			nextTimer	= null;
			if (matchWindow != null)	matchWindow.end ();		// closed () puts the buttons back
			else						updateControls ();
			matchModel.fireTableDataChanged ();
			status ("Play All stopped");
			return;
		}
		if (busy ())				return;
		if (matches.isEmpty ())
		{
			JOptionPane.showMessageDialog (this, "There are no matches: generate them first.", TITLE, JOptionPane.WARNING_MESSAGE);
			return;
		}
		sequence	= true;
		tried.clear ();
		updateControls ();
		matchModel.fireTableDataChanged ();
		next ();
	}

	/** The next match of the sequence started, or the sequence over when there is none left. */
	protected void next ()
	{
		while (sequence)
		{
			Match	m = null;

			for (Match x : matches)
				if ((x.status != Status.PLAYED) && !tried.contains (x))		{ m = x;	break; }
			if (m == null)
			{
				int		left = 0;
				for (Match x : matches)		if (x.status != Status.PLAYED)		left++;
				sequence	= false;
				updateControls ();
				matchModel.fireTableDataChanged ();
				status ("Play All done" + ((left > 0) ? ": " + left + " match" + ((left > 1) ? "es" : "") + " not played (error)" : ": every match played"));
				return;
			}
			tried.add (m);
			if (start (m))			return;			// closed () goes on
			saveProgress ();
		}
	}

	/** The league saved, when it has a file, after each match the sequence plays (it is marked as changed anyway). */
	protected void saveProgress ()
	{
		if (modified && (leagueFile != null))		saveLeague (false);
	}

	/** What the simulator says of a match: the score, its end, and that it is gone. */
	protected class MatchListener implements SoccerMatchWindow.Listener
	{
		protected final Match		match;

		MatchListener (Match match)		{ this.match = match; }

		public void stopping (SoccerMatchWindow w)
		{
			if (playing != match)		return;
			stopping	= true;
			matchModel.fireTableDataChanged ();
			status ("Stopping " + match.home.name + " - " + match.away.name + ": waiting for its robots, referee and Linda servers to end...");
		}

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
			changed ();
			if (!sequence)
			{
				status ("Finished: " + match.home.name + " " + red + " - " + blue + " " + match.away.name + " (close the 3D view to go on)");
				return;
			}
			status ("Finished: " + match.home.name + " " + red + " - " + blue + " " + match.away.name + " (the next one follows)");
			nextTimer	= new javax.swing.Timer (SEQUENCE_PAUSE, _ -> { nextTimer = null;	w.end (); });
			nextTimer.setRepeats (false);
			nextTimer.start ();
		}

		public void closed (SoccerMatchWindow w)
		{
			if (match.status == Status.ERROR)
				changed ();
			else if (match.status != Status.PLAYED)
			{
				match.status	= Status.STOPPED;
				changed ();
				status ("Stopped: " + match.home.name + " - " + match.away.name + " (" + (match.red < 0 ? "no score" : match.result () + " when stopped") + ")");
			}
			if (playing == match)
			{
				playing		= null;
				matchWindow	= null;
				stopping	= false;
			}
			matchModel.fireTableDataChanged ();
			updateControls ();
			// the simulator took the hosting of the windows of the modules: it is gone with it
			tc.runtime.thread.StdThread.setHostFrame (null);

			// Play All: the next match, now that this one is over for good -- unless
			// it was stopped (the Stop of Play All, or its 3D view closed), which
			// stops the sequence too
			if (sequence)
			{
				if ((match.status != Status.PLAYED) && (match.status != Status.ERROR))
				{
					sequence	= false;
					updateControls ();
					matchModel.fireTableDataChanged ();
					status ("Play All stopped: " + match.home.name + " - " + match.away.name + " not played");
					return;
				}
				saveProgress ();
				next ();
			}
		}
	}

	/**
	 * The deployment of a match, after aibo-hfsm-4x4.deploy: the field of the
	 * league (or else the world of the home team, or of the away team, or
	 * {@link #DEFAULT_WORLD}), a global Linda space,
	 * the home team as the RED team and the away team as the BLUE one, every robot
	 * on a local Linda space of its own, and the referee (of the home team, or of
	 * the away team, or a new one) with the names of the teams and of their robots
	 * and the duration of the match. What may not come out right is said in
	 * <code>warnings</code>.
	 */
	static public DeployArch matchDeployment (String field, Team home, Team away, int globalPort, int localPort, int duration, List<String> warnings)
	{
		DeployArch			d = new DeployArch ();
		Set<String>			names = new LinkedHashSet<String> ();
		List<String>		red, blue;
		DeployArch.Module	ref;

		// the field of the league, whatever world each team comes from
		d.setWorldFile ((field != null) ? field : (home.world != null) ? home.world : (away.world != null) ? away.world : DEFAULT_WORLD);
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
			// (the team's, when its folder has it)
			if (r.virtualRobot != null)
			{
				String	desc = r.virtualRobot.get ("DESC");
				String	other = swap ? swapColor (desc, t.color, color) : desc;

				if ((other != null) && (t.folder != null))		other = t.folder.resolveFile (other);
				if ((other != null) && new File (other).isFile ())		r.virtualRobot.set ("DESC", other);
				else if (swap && (desc != null))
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
		return new File (sessionDir (), String.format ("%02d-%s-vs-%s.%s", played + 1, fileName (m.home.name), fileName (m.away.name), DeployArch.EXTENSION));
	}

	/** The folder of this session in {@link #RESULTS_DIR}: the matches, and the files of the teams taken from folders. */
	protected File sessionDir () throws IOException
	{
		if (sessionDir == null)
			sessionDir	= new File (RESULTS_DIR, new SimpleDateFormat ("yyyyMMdd-HHmmss").format (new Date ()));
		if (!sessionDir.isDirectory () && !sessionDir.mkdirs ())
			throw new IOException ("The folder " + sessionDir.getPath () + " cannot be made");
		return sessionDir;
	}

	static private String fileName (String s)		{ return s.replaceAll ("[^A-Za-z0-9_.-]+", "_"); }

	/* ------------------------------------------------------------------ */
	/* Leagues                                                             */
	/* ------------------------------------------------------------------ */

	/** A league as it is kept in its file (JSON). */
	static public class LeagueFile
	{
		public int					version		= 1;
		public String				mode;
		public int					duration;
		public String				world;						// the field of the league (null: the world of its first team)
		public List<TeamFile>		teams		= new ArrayList<TeamFile> ();
		public List<MatchFile>		matches		= new ArrayList<MatchFile> ();
	}

	/**
	 * A team as a league keeps it: its robots whole, and, when it was dropped as a
	 * folder, the folder it came from and the one its files were put together in
	 * (beside the league, said from it; and where that was when it was saved, to
	 * tell that it moved).
	 */
	static public class TeamFile
	{
		public String					name;
		public String					color;
		public String					source;				// the deployment
		public String					folder;				// the folder it was dropped as (null: a deployment alone)
		public String					staging;			// its files, from the folder of the league
		public String					stagingAbs;			// and where they were when it was saved
		public String					world;
		public DeployArch.Module		referee;
		public List<DeployArch.Robot>	robots		= new ArrayList<DeployArch.Robot> ();
	}

	/** A match as a league keeps it: its teams by name, how it went and the deployment it was last played with. */
	static public class MatchFile
	{
		public String				home, away;
		public String				status;
		public int					red		= -1, blue = -1;
		public String				deployment;
	}

	static private Gson gson ()
	{
		return new GsonBuilder ().setPrettyPrinting ().disableHtmlEscaping ().create ();
	}

	private JMenuBar buildMenuBar ()
	{
		int			mask = Toolkit.getDefaultToolkit ().getMenuShortcutKeyMaskEx ();
		JMenuBar	mb = new JMenuBar ();
		JMenu		mfile = new JMenu ("File");

		mfile.add (newItem = item ("New League", KeyEvent.VK_N, mask, this::newLeague));
		mfile.add (loadItem = item ("Load League...", KeyEvent.VK_O, mask, this::loadLeague));
		mfile.addSeparator ();
		mfile.add (item ("Save League", KeyEvent.VK_S, mask, this::saveLeague));
		mfile.add (item ("Save League As...", KeyEvent.VK_S, mask | KeyEvent.SHIFT_DOWN_MASK, this::saveLeagueAs));
		mfile.addSeparator ();
		mfile.add (item ("Quit", KeyEvent.VK_Q, mask, this::quit));
		mb.add (mfile);
		return mb;
	}

	private JMenuItem item (String name, int key, int mask, Runnable body)
	{
		JMenuItem	mi = new JMenuItem (name);

		mi.setAccelerator (KeyStroke.getKeyStroke (key, mask));
		mi.addActionListener (_ -> body.run ());
		return mi;
	}

	/** Something of the league changed: it is to be saved. */
	protected void changed ()
	{
		if (modified)		return;
		modified	= true;
		updateTitle ();
	}

	protected void updateTitle ()
	{
		setTitle (TITLE + " - " + ((leagueFile != null) ? leagueFile.getName () : "untitled." + LEAGUE_EXT) + (modified ? " *" : ""));
	}

	/** Whether what changed may be lost: saved first, if the user says so. False to leave it as it is. */
	protected boolean confirmDiscard ()
	{
		if (!modified)			return true;
		int		r = JOptionPane.showConfirmDialog (this, "The league has unsaved changes. Save them first?", TITLE,
												  JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
		if (r == JOptionPane.YES_OPTION)		return saveLeague (false);
		return (r == JOptionPane.NO_OPTION);
	}

	/** What cannot be done while a match is played (or is being ended) disabled, and enabled again once it is over. */
	protected void updateControls ()
	{
		boolean		idle = (playing == null) && !sequence;

		for (java.awt.Component c : new java.awt.Component[] { generateButton, removeButton, removeItem, newItem, loadItem })
			if (c != null)		c.setEnabled (idle);
		if (playAllButton != null)
		{
			playAllButton.setText (sequence ? "Stop" : "Play All");
			playAllButton.setEnabled (sequence || idle);		// not while a match is played by itself (its own Stop ends it)
		}
	}

	/**
	 * Whether the Play button of a row may be pressed: every one when no match is
	 * played; only the Stop of the match played while one is (none while it is
	 * being ended).
	 */
	protected boolean playable (int row)
	{
		if (sequence)				return false;			// Play All: its own Stop
		if (playing == null)		return true;
		return !stopping && (row >= 0) && (row < matches.size ()) && (matches.get (row) == playing);
	}

	/** Whether there is a match being played, said to the user when there is. */
	private boolean busy ()
	{
		if ((playing == null) && !sequence)		return false;
		JOptionPane.showMessageDialog (this, "A match is being played: end it first.", TITLE, JOptionPane.WARNING_MESSAGE);
		return true;
	}

	/** An empty league. */
	public void newLeague ()
	{
		if (busy () || !confirmDiscard ())		return;
		setLeague (new ArrayList<Team> (), new ArrayList<Match> (), Mode.CHAMPIONSHIP, tc.modules.Supervisor.DURATION, null, null);
		status ("New league");
	}

	public void loadLeague ()
	{
		if (busy () || !confirmDiscard ())		return;
		JFileChooser	fc = leagueChooser ();
		fc.setDialogTitle ("Load League");
		if (fc.showOpenDialog (this) != JFileChooser.APPROVE_OPTION)		return;
		loadLeague (fc.getSelectedFile ());
	}

	public void saveLeague ()				{ saveLeague (false); }
	public void saveLeagueAs ()				{ saveLeague (true); }

	private JFileChooser leagueChooser ()
	{
		File			dir = (leagueFile != null) ? leagueFile.getAbsoluteFile ().getParentFile () : new File (DEPLOY_DIR);
		JFileChooser	fc = new JFileChooser ((dir != null) && dir.isDirectory () ? dir : new File ("."));

		fc.setFileFilter (new FileNameExtensionFilter ("Leagues (*." + LEAGUE_EXT + ")", LEAGUE_EXT));
		return fc;
	}

	/** Saves the league: in its file, or in one the user chooses (as, or when it has none). Whether it was saved. */
	public boolean saveLeague (boolean as)
	{
		File	f = leagueFile;

		if (as || (f == null))
		{
			JFileChooser	fc = leagueChooser ();
			fc.setDialogTitle (as ? "Save League As" : "Save League");
			if (f != null)		fc.setSelectedFile (f);
			if (fc.showSaveDialog (this) != JFileChooser.APPROVE_OPTION)		return false;
			f	= fc.getSelectedFile ();
			if (!f.getName ().toLowerCase (Locale.ROOT).endsWith ("." + LEAGUE_EXT))		f = new File (f.getPath () + "." + LEAGUE_EXT);
			if (f.exists () && !f.equals (leagueFile) && (JOptionPane.showConfirmDialog (this, f.getName () + " exists already. Overwrite it?", TITLE,
					JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION))
				return false;
		}
		try
		{
			saveLeague (f);
			status ("League saved in " + f.getPath ());
			return true;
		} catch (Exception e)
		{
			e.printStackTrace ();
			JOptionPane.showMessageDialog (this, "The league cannot be saved in " + f.getPath () + ":\n" + e, TITLE, JOptionPane.ERROR_MESSAGE);
			return false;
		}
	}

	/** The folder the files of the teams of a league are kept in: beside it, named after it (name.teams). */
	static public File teamsDir (File league)
	{
		File	a = league.getAbsoluteFile ();
		String	n = a.getName ();
		int		k = n.lastIndexOf ('.');

		return new File (a.getParentFile (), ((k > 0) ? n.substring (0, k) : n) + "." + TEAMS_EXT);
	}

	/**
	 * Saves the league in a file. The files of every team dropped as a folder are
	 * copied first to the folder of the league ({@link #teamsDir}), when they are
	 * not there yet, and the team made to run them from there; the ones of teams
	 * the league no longer has go away from it.
	 */
	public void saveLeague (File f) throws IOException
	{
		File			dir = teamsDir (f);
		File			base = dir.getParentFile ();
		LeagueFile		lf = new LeagueFile ();
		java.util.Set<String>	kept = new java.util.HashSet<String> ();

		lf.mode		= mode.name ();
		lf.duration	= ((Number) durationSpinner.getValue ()).intValue ();
		for (int i = 0; i < teams.size (); i++)
		{
			Team		t = teams.get (i);
			TeamFile	tf = new TeamFile ();

			if (t.folder != null)
			{
				File	to = new File (dir, fileName (t.name));
				File	from = t.folder.staging ();

				if (!to.getAbsoluteFile ().equals (from))
				{
					if (to.exists ())		SoccerTeamFolder.delete (to);		// what an earlier team of the name left
					t.folder.copyTo (to);
					rebase (t, from.getPath (), t.folder.staging ().getPath ());
					world	= SoccerTeamFolder.rebase (world, from.getPath (), t.folder.staging ().getPath ());
				}
				kept.add (to.getName ());
				tf.folder		= t.folder.folder ().getPath ();
				tf.staging		= relative (base, t.folder.staging ());
				tf.stagingAbs	= t.folder.staging ().getPath ();
			}
			tf.name		= t.name;
			tf.color	= t.color;
			tf.source	= (t.source != null) ? t.source.getPath () : null;
			tf.world	= t.world;
			tf.referee	= t.referee;
			tf.robots	= t.robots;
			lf.teams.add (tf);
		}
		lf.world	= world;
		for (Match m : matches)
		{
			MatchFile	mf = new MatchFile ();

			mf.home			= m.home.name;
			mf.away			= m.away.name;
			mf.status		= ((m.status == Status.PLAYING) ? Status.NOT_PLAYED : m.status).name ();
			mf.red			= m.red;
			mf.blue			= m.blue;
			mf.deployment	= (m.deployment != null) ? m.deployment.getPath () : null;
			lf.matches.add (mf);
		}

		Files.write (f.toPath (), (gson ().toJson (lf) + "\n").getBytes (StandardCharsets.UTF_8));

		// the files of the teams that are no longer in it
		File[]	l = dir.listFiles ();
		if (l != null)
			for (File x : l)
				if (x.isDirectory () && !kept.contains (x.getName ()))		SoccerTeamFolder.delete (x);
		if (kept.isEmpty () && dir.isDirectory ())
		{
			String[]	left = dir.list ();
			if ((left != null) && (left.length == 0))		dir.delete ();
		}

		leagueFile	= f;
		modified	= false;
		updateTitle ();
	}

	/** Loads a league: its teams, its matches (the ones not played can be played), its mode and the duration of its matches. */
	public void loadLeague (File f)
	{
		List<String>	warnings = new ArrayList<String> ();

		try
		{
			LeagueFile		lf = gson ().fromJson (new String (Files.readAllBytes (f.toPath ()), StandardCharsets.UTF_8), LeagueFile.class);
			File			base = f.getAbsoluteFile ().getParentFile ();
			List<Team>		ts = new ArrayList<Team> ();
			Map<String, Team>	byName = new HashMap<String, Team> ();
			List<Match>		ms = new ArrayList<Match> ();
			Mode			md = Mode.CHAMPIONSHIP;

			if (lf == null)		throw new IOException ("Empty league file");
			try { if (lf.mode != null)		md = Mode.valueOf (lf.mode); } catch (IllegalArgumentException e) { }
			if (lf.teams != null)
				for (TeamFile tf : lf.teams)
				{
					if ((tf == null) || (tf.name == null))		continue;
					Team	t = new Team ();

					t.name		= tf.name;
					t.color		= (tf.color != null) ? tf.color : SoccerTeam.BLUE;
					t.source	= (tf.source != null) ? new File (tf.source) : null;
					t.world		= tf.world;
					t.referee	= tf.referee;
					if (tf.robots != null)
						for (DeployArch.Robot r : tf.robots)		if (r != null)		t.robots.add (normalise (r));
					if (tf.staging != null)
					{
						File	at = new File (tf.staging);
						if (!at.isAbsolute ())		at = new File (base, tf.staging);
						at	= at.getAbsoluteFile ();
						t.folder	= new SoccerTeamFolder (new File ((tf.folder != null) ? tf.folder : tf.staging), at);
						if (!at.isDirectory ())
							warnings.add ("The files of " + t.name + " are not in " + at.getPath () + ": its matches cannot be played.");
						else if ((tf.stagingAbs != null) && !tf.stagingAbs.equals (at.getPath ()))
						{
							// the league moved: its files say where they were
							SoccerTeamFolder.rewrite (at, tf.stagingAbs, at.getPath ());
							rebase (t, tf.stagingAbs, at.getPath ());
							lf.world	= SoccerTeamFolder.rebase (lf.world, tf.stagingAbs, at.getPath ());
						}
					}
					if (byName.containsKey (t.name.toLowerCase (Locale.ROOT)))
					{
						warnings.add ("There are two teams called " + t.name + ": the second one is left out.");
						continue;
					}
					byName.put (t.name.toLowerCase (Locale.ROOT), t);
					ts.add (t);
				}
			if (lf.matches != null)
				for (MatchFile mf : lf.matches)
				{
					Team	h = (mf.home != null) ? byName.get (mf.home.toLowerCase (Locale.ROOT)) : null;
					Team	a = (mf.away != null) ? byName.get (mf.away.toLowerCase (Locale.ROOT)) : null;

					if ((h == null) || (a == null))
					{
						warnings.add ("The match " + mf.home + " - " + mf.away + " names a team the league does not have: it is left out.");
						continue;
					}
					Match	m = new Match (h, a);
					try { m.status = Status.valueOf (mf.status); } catch (Exception e) { m.status = Status.NOT_PLAYED; }
					if (m.status == Status.PLAYING)		m.status = Status.STOPPED;
					m.red			= mf.red;
					m.blue			= mf.blue;
					m.deployment	= (mf.deployment != null) ? new File (mf.deployment) : null;
					ms.add (m);
				}
			// the field it was played on, or the world of its first team (a league of before)
			String		w = lf.world;
			if ((w == null) || !new File (w).isFile ())
				for (Team t : ts)		if (t.world != null)		{ w = t.world;	break; }
			setLeague (ts, ms, md, (lf.duration > 0) ? lf.duration : tc.modules.Supervisor.DURATION, f, w);
			status ("League " + f.getName () + " loaded: " + ts.size () + " teams, " + ms.size () + " matches");
		} catch (Exception e)
		{
			e.printStackTrace ();
			JOptionPane.showMessageDialog (this, "The league " + f.getName () + " cannot be loaded:\n" + e, TITLE, JOptionPane.ERROR_MESSAGE);
			return;
		}
		if (!warnings.isEmpty ())
			JOptionPane.showMessageDialog (this, String.join ("\n", warnings), TITLE, JOptionPane.WARNING_MESSAGE);
	}

	/** Puts a league on the window. */
	protected void setLeague (List<Team> ts, List<Match> ms, Mode md, int duration, File f, String field)
	{
		teams.clear ();
		for (Team t : ts)		teams.addElement (t);
		world		= field;
		updateWorld ();
		matches		= ms;
		mode		= md;
		JToggleButton	b = modeButtons.get (md);
		if (b != null)			b.setSelected (true);
		durationSpinner.setValue (Math.max (10, Math.min (7200, duration)));
		matchModel.fireTableDataChanged ();
		leagueFile	= f;
		modified	= false;
		updateTitle ();
	}

	/** What Gson may have left null in a robot of a hand-written league. */
	static private DeployArch.Robot normalise (DeployArch.Robot r)
	{
		if (r.name == null)				r.name = DeployArch.DEFAULT_ROBOT;
		if (r.linda == null)			r.linda = new DeployArch.Linda ();
		if (r.modules == null)			r.modules = new ArrayList<DeployArch.Module> ();
		if (r.virtualRobot == null)		r.virtualRobot = DeployArch.newVirtualRobot ();
		if (r.properties == null)		r.properties = new java.util.LinkedHashMap<String, String> ();
		List<DeployArch.Module>	all = new ArrayList<DeployArch.Module> (r.modules);
		all.add (r.virtualRobot);
		if (r.router != null)			all.add (r.router);
		for (DeployArch.Module m : all)
		{
			if (m.properties == null)	m.properties = new java.util.LinkedHashMap<String, String> ();
			if (m.events == null)		m.events = new ArrayList<DeployArch.Event> ();
		}
		return r;
	}

	/** The files of a team are under another folder: every path of its robots (and its world) under the one they were in, under that one. */
	static protected void rebase (Team t, String from, String to)
	{
		t.world	= SoccerTeamFolder.rebase (t.world, from, to);
		for (DeployArch.Robot r : t.robots)
		{
			List<DeployArch.Module>	all = new ArrayList<DeployArch.Module> (r.modules);

			if (r.router != null)			all.add (r.router);
			if (r.virtualRobot != null)		all.add (r.virtualRobot);
			for (DeployArch.Module m : all)
				for (Map.Entry<String, String> e : m.properties.entrySet ())
					e.setValue (SoccerTeamFolder.rebase (e.getValue (), from, to));
		}
	}

	/** A file as it is seen from a folder (with / as separator), or its absolute path when it is not under it. */
	static private String relative (File base, File f)
	{
		try { return base.getAbsoluteFile ().toPath ().relativize (f.getAbsoluteFile ().toPath ()).toString ().replace (File.separatorChar, '/'); }
		catch (Exception e) { return f.getAbsolutePath (); }
	}

	/* ------------------------------------------------------------------ */
	/* Table of matches                                                    */
	/* ------------------------------------------------------------------ */

	/** The teams, as the table of teams has them: name, players, colour, what they were taken from (the folder of the student, or a deployment) and the deployment used. */
	protected class TeamModel extends AbstractTableModel implements javax.swing.event.ListDataListener
	{
		private static final long		serialVersionUID = 1L;

		static public final int		C_NAME = 0, C_PLAYERS = 1, C_COLOR = 2, C_DISTRIBUTION = 3, C_DEPLOY = 4;
		private final String[]		COLS = { "Team", "Players", "Color", "Distribution", "Deploy" };

		TeamModel ()										{ teams.addListDataListener (this); }

		public int		getRowCount ()						{ return teams.size (); }
		public int		getColumnCount ()					{ return COLS.length; }
		public String	getColumnName (int c)				{ return COLS[c]; }
		public Class<?>	getColumnClass (int c)				{ return (c == C_PLAYERS) ? Integer.class : String.class; }

		public Object getValueAt (int r, int c)
		{
			Team	t = teams.get (r);

			switch (c)
			{
			case C_NAME:		return t.name;
			case C_PLAYERS:		return t.robots.size ();
			case C_COLOR:		return t.color;
			case C_DISTRIBUTION:	return t.deployName ();
			default:			return t.deployFile ();
			}
		}

		public void intervalAdded (javax.swing.event.ListDataEvent e)		{ fireTableDataChanged (); }
		public void intervalRemoved (javax.swing.event.ListDataEvent e)		{ fireTableDataChanged (); }
		public void contentsChanged (javax.swing.event.ListDataEvent e)		{ fireTableDataChanged (); }
	}

	/** The teams selected in the table, in its order. */
	protected List<Team> selectedTeams ()
	{
		List<Team>	l = new ArrayList<Team> ();

		for (int r : teamTable.getSelectedRows ())
			if ((r >= 0) && (r < teams.size ()))		l.add (teams.get (r));
		return l;
	}

	/** The field of the league said under the drop area. */
	protected void updateWorld ()
	{
		if (worldLabel == null)		return;
		if (world == null)
		{
			worldLabel.setText ("Field: the world of the first deployment taken");
			worldLabel.setToolTipText (null);
		}
		else
		{
			worldLabel.setText ("Field: " + new File (world).getName ());
			worldLabel.setToolTipText ("Every match is played on " + world);
		}
	}

	protected class MatchModel extends AbstractTableModel
	{
		private static final long		serialVersionUID = 1L;

		static public final int		C_HOME = 0, C_AWAY = 1, C_STATUS = 2, C_RESULT = 3, C_PLAY = 4;
		private final String[]		COLS = { "Home (RED)", "Away (BLUE)", "Status", "Result", "" };

		public int		getRowCount ()						{ return matches.size (); }
		public int		getColumnCount ()					{ return COLS.length; }
		public String	getColumnName (int c)				{ return COLS[c]; }
		public boolean	isCellEditable (int r, int c)		{ return (c == C_PLAY) && playable (r); }

		public Object getValueAt (int r, int c)
		{
			Match	m = matches.get (r);

			switch (c)
			{
			case C_HOME:		return m.home.name;
			case C_AWAY:		return m.away.name;
			case C_STATUS:		return m.status.label;
			case C_RESULT:		return m.result ();
			default:			return (m != playing) ? "Play" : stopping ? "Stopping\u2026" : "Stop";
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
			renderer.setEnabled (playable (r));
			return renderer;
		}

		public Component getTableCellEditorComponent (JTable t, Object value, boolean sel, int r, int c)
		{
			row	= r;
			editor.setText (String.valueOf (value));
			editor.setEnabled (playable (r));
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
					if (f.isDirectory () || f.getName ().toLowerCase (Locale.ROOT).endsWith ("." + DeployArch.EXTENSION))
					{
						final File	g = f;
						SwingUtilities.invokeLater (() -> setDeployment (g));		// not inside the drop: it may ask which deployment
						return true;
					}
				JOptionPane.showMessageDialog (SoccerChampionship.this, "Drop a deployment (*." + DeployArch.EXTENSION + ") or the folder of a team.", TITLE, JOptionPane.WARNING_MESSAGE);
			} catch (Exception e) { e.printStackTrace (); }
			return false;
		}
	}

	/* ------------------------------------------------------------------ */

	protected void status (String text)		{ statusLabel.setText (text); }

	/** Ends the match being played, if any, and the application (the league saved first, if it is to be). */
	public void quit ()
	{
		if ((playing != null) && (JOptionPane.showConfirmDialog (this, "A match is being played. Stop it and quit?", TITLE,
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION))
			return;
		if (!confirmDiscard ())			return;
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
			// a league to load, or deployments (and folders) to take teams from, as if dropped
			for (String a : args)
			{
				if (a.toLowerCase (Locale.ROOT).endsWith ("." + LEAGUE_EXT))		win.loadLeague (new File (a));
				else															win.setDeployment (new File (a));
			}
		});
	}
}
