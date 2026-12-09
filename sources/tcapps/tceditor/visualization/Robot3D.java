/*
 * Created on 07-dic-2004
 *
 * To change the template for this generated file go to
 * Window - Preferences - Java - Code Generation - Code and Comments
 */
package tcapps.tceditor.visualization;

import javax.media.j3d.*;
import javax.vecmath.*;

import tc.vrobot.*;
import wucore.utils.geom.*;

/**
 * @author Humberto Martinez Barbera
 *
 * To change the template for this generated type comment go to
 * Window - Preferences - Java - Code Generation - Code and Comments
 */
public class Robot3D extends BranchGroup
{
	protected TransformGroup			robot;
	protected TransformGroup			lift;
	protected Transform3D				trobot;
	protected Transform3D				tlift;

	protected Range3D				irs;
	protected Range3D				sonars;
	protected Scan3D					lasers;
	protected Camera3D				cameras;			// what its cameras see, turned as they are (null: it has none)
	protected Profiles3D			profiles;			// what its sensors measure now, where they measure it
	protected boolean				profilesShown	= false;
	protected VirtualProfiles3D		virtuals;			// what its virtual sensors read now (null: it has none, or no fusion was given)
	protected boolean				virtualsShown	= false;

	protected boolean				camerasShown = true;	// whether the prisms of the cameras are on the scene
	protected boolean 				sonarActive = false;
	protected boolean 				irActive = false;
	protected boolean 				laserActive = false;

	protected Vector3d				pos;
	protected Vector3d				lpos;
	protected FloorName				label;				// robot name on the floor under the robot (null when unnamed)
	protected boolean				nameShown		= true;
	protected FloorName				caption;			// what is said of the robot, under its name (null: nothing)
	protected String				captionText;
	protected double				px, py;				// where the robot is (for the caption)
	protected FloorRing				marker;				// a ring on the floor round the robot (null: none)
	protected Color3f				markerColor;
	/** The radius of the ring round a robot, as a share of how big it is seen from above (and at least {@link #MARKER_MIN}). */
	static public final double		MARKER_SHARE	= 0.375;
	static public final double		MARKER_MIN		= 0.1;		// m
	static public final double		MARKER_WIDTH	= 0.025;	// m, the line of the ring
	/** The colour of the caption: a lighter blue than the one of the name. */
	static public final Color3f		C_CAPTION		= new Color3f (0.25f, 0.45f, 0.95f);
	static public final int			CAPTION_SIZE	= 110;	// a little smaller than the name
	protected double				across;				// how big the robot is seen from above (m)
	static public final double		LABEL_GAP		= 0.25;	// m between the top of the object and its name
	static public final double		LABEL_HEIGHT	= 2.2;	// m above the floor when the model height is unknown
	protected double				labelHeight		= LABEL_HEIGHT;
	private Matrix3d					rot = new Matrix3d ();
	private Transform3D				mov = new Transform3D ();

	// Constructors
	public Robot3D (RobotDesc rdesc, TransformGroup ro, TransformGroup rl, Point3 pt, double fhgt, double a)
	{
		this (rdesc, ro, rl, pt, fhgt, a, null);
	}

	/** Height at which a name floats over a 3D object: just above its top ({@link Scene3D#height}). */
	static public double labelHeight (Node... parts)
	{
		double	h = 0.0;
		for (Node n : parts)
			if (n != null)		h = Math.max (h, Scene3D.height (n));
		return (h > 0.0) ? h + LABEL_GAP : LABEL_HEIGHT;
	}

	/** @param name  robot name shown above the robot (null: none) */
	public Robot3D (RobotDesc rdesc, TransformGroup ro, TransformGroup rl, Point3 pt, double fhgt, double a, String name)
	{
		pos		= new Vector3d (pt.x(), pt.y(), pt.z());
		lpos		= new Vector3d (pt.x(), pt.y(), fhgt);

		setCapability (BranchGroup.ALLOW_DETACH);
		setCapability (BranchGroup.ALLOW_CHILDREN_EXTEND);
		setCapability (BranchGroup.ALLOW_CHILDREN_READ);	
		setCapability (BranchGroup.ALLOW_CHILDREN_WRITE);

		// how big the robot is seen from above, while its parts are still in its own frame
		double	foot = FloorName.footprint (ro, rl);

		// Create robot's frame structures
		trobot 	= new Transform3D ();
		trobot.setIdentity ();
		trobot.rotZ (a);
		trobot.set (pos);
		
		robot	= ro;
		robot.setTransform (trobot);
		addChild (robot);

		// Create robot's lift structures
		if (rl != null)
		{
			tlift 	= new Transform3D ();
			tlift.setIdentity ();
			tlift.rotZ (a);
			tlift.set (pos);
			
			lift		= rl;
			lift.setTransform (tlift);
			addChild (lift);
		}

		// Robot name: flat text on the floor under the robot, centred on it, in the
		// size of letter the scene takes from its robots (FloorName)
		across	= (foot > 0.0) ? foot : 2.0 * Math.max (0.05, rdesc.RADIUS);
		if ((name != null) && (name.length () > 0))
		{
			labelHeight	= labelHeight (ro, rl);
			label	= new FloorName (name);
			label.place (pt.x (), pt.y (), 0.0);
			addChild (label);
		}
		px	= pt.x ();
		py	= pt.y ();

		// Create sensors structures
		sonars	= new Range3D (rdesc.sonfeat, rdesc.CONESON, Color3D.yellow, rdesc.MAXSONAR);
		irs		= new Range3D (rdesc.irfeat, rdesc.CONEIR, Color3D.orange, rdesc.MAXIR);
		lasers	= new Scan3D (rdesc.lrffeat, rdesc.CONELRF, rdesc.RAYLRF, Color3D.blue, rdesc.MAXLRF);

		// what the sensors measure, when it is asked for (showProfiles)
		profiles	= new Profiles3D (rdesc);

		// and what the cameras see, always shown: the prism of each one, turned with it
		if (rdesc.MAXCAMERA > 0)
		{
			cameras	= new Camera3D (rdesc, pt, a);
			if (cameras.count () > 0)		addChild (cameras);
			else							cameras = null;
		}
	}
	
	/** The name on the floor, or null when the robot has none. */
	public FloorName name ()						{ return label; }

	/** The size of letter at which the name of this robot fits it (see FloorName.fit); 1 when it has no name. */
	public double nameFit ()
	{
		return (label != null) ? label.fit (across) : 1.0;
	}

	/** Whether the name of the robot is drawn on the floor (and its caption under it). */
	public void showName (boolean show)
	{
		if ((label == null) || (nameShown == show))		return;
		nameShown	= show;
		if (show)		addChild (label);
		else			label.detach ();
		if (caption != null)
		{
			if (show)	addChild (caption);
			else		caption.detach ();
		}
	}

	/** The size of letter of the name of the robot, and of its caption (see FloorName.setScale). */
	public void setNameScale (double s)
	{
		if (label != null)		label.setScale (s);
		if (caption != null)	{ caption.setScale (s);	placeCaption (); }
	}

	/**
	 * What is said of the robot (the part it plays in a team, say), written on the
	 * floor under its name, in a lighter blue; null or empty for nothing. Only a
	 * robot with a name has a caption.
	 */
	public void setCaption (String text)
	{
		if ((text != null) && (text.trim ().length () == 0))		text = null;
		if ((label == null) || java.util.Objects.equals (text, captionText))		return;
		captionText	= text;
		if (caption != null)		caption.detach ();
		caption		= null;
		if (text == null)			return;
		caption		= new FloorName (text, C_CAPTION, CAPTION_SIZE);
		caption.setScale (label.getScale ());
		placeCaption ();
		if (nameShown)				addChild (caption);
	}

	public String getCaption ()						{ return captionText; }

	/** The caption just under the name, centred as it is. */
	protected void placeCaption ()
	{
		if ((caption == null) || (label == null))		return;
		double	s = label.getScale ();
		// close under it: the base line of the name just over the capitals of the
		// caption (a flat text is drawn with room for the descent below the base
		// line and over the capitals, which is left out)
		caption.place (px, py - s * (0.35 * label.height () + 0.25 * caption.height ()), 0.0);
	}

	/**
	 * A ring on the floor round the robot, unfilled, in a colour (the part it
	 * plays, say); null for none. It follows the robot as it moves.
	 */
	public void setMarker (Color3f color)
	{
		if (java.util.Objects.equals (color, markerColor))		return;
		markerColor	= (color == null) ? null : new Color3f (color);
		if (marker != null)			marker.detach ();
		marker		= null;
		if (color == null)			return;
		marker		= new FloorRing (color, markerRadius (), MARKER_WIDTH);
		marker.place (px, py);
		addChild (marker);
	}

	public Color3f getMarker ()						{ return (markerColor == null) ? null : new Color3f (markerColor); }

	/** The radius of the ring round the robot (m): a little more than the robot seen from above. */
	public double markerRadius ()					{ return Math.max (MARKER_MIN, MARKER_SHARE * across); }

	// Instance methods
	public void move (RobotData data, Point3 pt, double hl, double a)
	{
		move (data, pt, hl, a, null, null);
	}

	/**
	 * Moves the robot to a pose, with its cameras turned as they are now: pan
	 * and tilt of each (rad), or null to leave them as they were.
	 */
	public void move (RobotData data, Point3 pt, double hl, double a, double[] pans, double[] tilts)
	{
		mov.setIdentity ();
		mov.rotZ (a);	
		mov.get (rot);
		pos.set (pt.x(), pt.y(), pt.z());
		lpos.set (pt.x(), pt.y(), hl);
		
		trobot.setIdentity ();
		trobot.set (rot, pos, trobot.getScale ());
		robot.setTransform (trobot);
		
		if (lift != null)
		{
			tlift.setIdentity ();
			tlift.set (rot, lpos, tlift.getScale ());
			lift.setTransform (tlift);
		}
		if (label != null)		label.place (pt.x (), pt.y (), 0.0);
		px	= pt.x ();
		py	= pt.y ();
		placeCaption ();
		if (marker != null)		marker.place (px, py);
		
		if (sonarActive)		sonars.move (data.sonars, pt, a);
		if (irActive)		irs.move (data.irs, pt, a);
		if (laserActive)		lasers.move (data.lrfs, pt, a);
		if (cameras != null)	cameras.move (pt, a, pans, tilts);
		if (profilesShown)		profiles.update (data, pt.x (), pt.y (), a);
		if (virtualsShown && (virtuals != null))		virtuals.update (data, pt.x (), pt.y (), a);
	}	

	/** Whether what the sensors measure now (the profile of each, see Profiles3D) is drawn. */
	public void showProfiles (boolean show)
	{
		if (profilesShown == show)		return;
		profilesShown	= show;
		if (show)		addChild (profiles);
		else			profiles.detach ();
	}

	/**
	 * The fusion of the robot (its virtual sensors, as its description says them),
	 * which what its virtual sensors read is worked out with (see VirtualProfiles3D).
	 */
	public void setFusion (tclib.utils.fusion.FusionDesc fdesc)
	{
		boolean		shown = virtualsShown;

		showVirtualProfiles (false);
		virtuals	= null;
		if (fdesc != null)
		{
			virtuals	= new VirtualProfiles3D (profiles.rdesc, fdesc);		// the description the real profiles are drawn with
			if (!virtuals.any ())		virtuals = null;
		}
		showVirtualProfiles (shown);
	}

	/** Whether what the virtual sensors read now (fused sensors, reduced scans, sensors of an area) is drawn. */
	public void showVirtualProfiles (boolean show)
	{
		boolean		was = virtualsShown && (virtuals != null) && (virtuals.getParent () != null);

		virtualsShown	= show;
		if (virtuals == null)			return;
		if (show && !was)				addChild (virtuals);
		else if (!show && was)			virtuals.detach ();
	}

		
	/** Whether what the cameras see (the prism of each) is drawn. */
	public void showCameras (boolean show)
	{
		if ((cameras == null) || (camerasShown == show))		return;
		camerasShown	= show;
		if (show)		addChild (cameras);
		else			cameras.detach ();
	}

	/** The outer walls of the world the prisms of the cameras are cut at (xmin, ymin, xmax, ymax; null: none). */
	public void setCameraBounds (double[] bounds)
	{
		if (cameras != null)		cameras.setBounds (bounds);
	}

	public void showLaser (boolean show)
	{
		laserActive = show;
		
		if (laserActive)
			addChild (lasers);
		else
			lasers.detach ();
	}
	
	public void showSonar (boolean show)
	{
		sonarActive = show;
		
		if (sonarActive)
			addChild (sonars);
		else
			sonars.detach ();
	}

	public void showIr (boolean show)
	{
		irActive = show;
		
		if (irActive)
			addChild (irs);
		else
			irs.detach ();
	}
}
