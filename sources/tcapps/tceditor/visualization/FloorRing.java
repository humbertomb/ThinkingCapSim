/*
 * (c) 2026 Humberto Martinez Barbera
 */

package tcapps.tceditor.visualization;

import javax.media.j3d.*;
import javax.vecmath.*;

/**
 * A ring drawn flat on the floor round a robot, in a colour of its own and
 * unfilled (only its outline): something to tell the robot by on the field (the
 * part it plays, say). It lies just over the floor, under the names
 * ({@link FloorName#Z}), so that it is not lost in the floor, and it is placed
 * again with {@link #place} as the robot moves.
 */
public final class FloorRing extends BranchGroup
{
	/** How far over the floor the ring lies (m): over the floor, under the names. */
	static public final double		Z		= 0.6 * FloorName.Z;
	/** How many sides the circle is drawn with. */
	static public final int			SIDES	= 48;

	protected TransformGroup		tg;
	protected Transform3D			t		= new Transform3D ();
	protected final double			radius, width;

	/** @param radius  of the circle (m, to the middle of the line)	@param width  of its line (m) */
	public FloorRing (Color3f color, double radius, double width)
	{
		TriangleStripArray	strip = new TriangleStripArray (2 * (SIDES + 1), GeometryArray.COORDINATES, new int[] { 2 * (SIDES + 1) });
		double				ri = radius - 0.5 * width, ro = radius + 0.5 * width;

		this.radius	= radius;
		this.width	= width;
		for (int i = 0; i <= SIDES; i++)
		{
			double	a = 2.0 * Math.PI * i / SIDES, c = Math.cos (a), s = Math.sin (a);

			strip.setCoordinate (2 * i, new Point3d (ro * c, ro * s, 0.0));
			strip.setCoordinate (2 * i + 1, new Point3d (ri * c, ri * s, 0.0));
		}

		Appearance			app = new Appearance ();
		PolygonAttributes	pa = new PolygonAttributes ();
		pa.setCullFace (PolygonAttributes.CULL_NONE);
		pa.setPolygonOffset (-1.0f);						// drawn over the floor, even when seen grazing it
		pa.setPolygonOffsetFactor (-1.0f);
		app.setPolygonAttributes (pa);
		app.setColoringAttributes (new ColoringAttributes (color, ColoringAttributes.SHADE_FLAT));	// no material: the colour as it is, unlit

		setCapability (BranchGroup.ALLOW_DETACH);
		tg	= new TransformGroup ();
		tg.setCapability (TransformGroup.ALLOW_TRANSFORM_WRITE);
		tg.addChild (new Shape3D (strip, app));
		addChild (tg);
		place (0.0, 0.0);
	}

	public double radius ()			{ return radius; }

	/** Centred on (x, y), on the floor. */
	public void place (double x, double y)
	{
		t.setIdentity ();
		t.setTranslation (new Vector3d (x, y, Z));
		tg.setTransform (t);
	}
}
