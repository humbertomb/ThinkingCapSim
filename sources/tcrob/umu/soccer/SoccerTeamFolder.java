/*
 * (c) 2026 Humberto Martinez Barbera
 */

package tcrob.umu.soccer;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import tc.DeployArch;

/**
 * The folder of a team, as a student hands it in: a copy of the part of
 * <code>conf</code> the team changed -- its behaviours (programs/lua/aibo-soccer),
 * its machines of states (an hfsm folder) and its deployment (a deploy folder)
 * -- with the files it did not change left out. The deployment is the one
 * {@link #findDeployments} finds in it, and every file it names is taken from
 * the folder when the folder has it, and from the project when it does not.
 *
 * The paths of a deployment are said from the project (<code>./conf/programs/hfsm/x.hfsm</code>),
 * and so are the ones inside the machines (the folder of the behaviours,
 * <code>behpath</code>, and the files of the extern meta states, <code>path</code>).
 * A path is looked for in the folder ({@link #studentFile}): as it is under the
 * folder (or under its <code>conf</code>, when it has one), then with the first
 * parts of it left out one at a time (<code>programs/hfsm/x.hfsm</code>,
 * <code>hfsm/x.hfsm</code>, <code>x.hfsm</code>), and at last by its name alone,
 * when only one file (or folder) of the folder is called so.
 *
 * Two teams may have different versions of the same files, and play one match:
 * what a team runs is put together in a folder of its own ({@link #staging}),
 * named in the deployment by its absolute path.
 * <ul>
 * <li>Every machine of states (PRG, .hfsm), and every machine it takes in, is
 *     copied there, the folder's or else the project's, with its behpath and its
 *     extern paths pointing at the copies.
 * <li>Every folder of behaviours (behpath, BEH; and the one of a Lua controller,
 *     ./conf/programs/lua, when it says none) the team changed is copied there:
 *     the one of the project with the files of the team over it, so a behaviour
 *     the team left out is the one of the project.
 * <li>Any other file (PRG, PARAMS, DESC, the world) the folder has is named by
 *     its absolute path in the folder; one it does not have stays the project's.
 * </ul>
 */
public class SoccerTeamFolder
{
	/** The settings of a module that name a file or a folder of the project. */
	static public final String[]	FILE_KEYS	= { "PRG", "PARAMS", "DESC" };
	static public final String		HFSM		= ".hfsm";
	static public final String		LUA			= ".lua";
	/** The folder of the behaviours of a Lua controller that says none (LuaController, BEH). */
	static public final String		LUA_BEH		= "./conf/programs/lua";

	static private final Gson		GSON		= new GsonBuilder ().setPrettyPrinting ().disableHtmlEscaping ().create ();

	protected File					folder;					// as it was dropped
	protected File					root;					// where conf would be: the folder, or its conf
	protected File					staging;				// where what the team runs is put together
	protected Map<String, List<File>>	byName	= new HashMap<String, List<File>> ();	// the files and folders of the folder, by name
	protected Map<String, String>	staged		= new HashMap<String, String> ();		// project path -> its copy (machines and folders)
	protected List<String>			notes		= new ArrayList<String> ();				// what was taken from where

	public SoccerTeamFolder (File folder, File staging)
	{
		this.folder		= folder.getAbsoluteFile ();
		this.root		= new File (this.folder, "conf").isDirectory () ? new File (this.folder, "conf") : this.folder;
		this.staging	= staging.getAbsoluteFile ();
		index (this.folder);
	}

	public File				folder ()		{ return folder; }
	public File				staging ()		{ return staging; }
	/** What was taken from the folder, and what was put together, for whoever wants to know. */
	public List<String>		notes ()		{ return notes; }

	/* ------------------------------------------------------------------ */
	/* Finding things in the folder                                        */
	/* ------------------------------------------------------------------ */

	/**
	 * The deployments of a folder: the ones in a folder called deploy, if there
	 * are any, else every one in it, at any depth.
	 */
	static public List<File> findDeployments (File folder)
	{
		List<File>	all = new ArrayList<File> (), in = new ArrayList<File> ();

		collect (folder, "." + DeployArch.EXTENSION, all);
		for (File f : all)
			if ((f.getParentFile () != null) && f.getParentFile ().getName ().equalsIgnoreCase ("deploy"))		in.add (f);
		return in.isEmpty () ? all : in;
	}

	static private void collect (File dir, String suffix, List<File> out)
	{
		File[]		l = dir.listFiles ();

		if (l == null)			return;
		java.util.Arrays.sort (l);
		for (File f : l)
		{
			if (f.getName ().startsWith ("."))										continue;
			if (f.isDirectory ())													collect (f, suffix, out);
			else if (f.getName ().toLowerCase (Locale.ROOT).endsWith (suffix))		out.add (f);
		}
	}

	private void index (File dir)
	{
		File[]		l = dir.listFiles ();

		if (l == null)			return;
		for (File f : l)
		{
			if (f.getName ().startsWith ("."))		continue;
			byName.computeIfAbsent (f.getName (), k -> new ArrayList<File> ()).add (f);
			if (f.isDirectory ())					index (f);
		}
	}

	/** A path of the project without what says where it is from: ./, ../ and conf/ (programs/hfsm/x.hfsm). */
	static protected String logical (String path)
	{
		String	p = path.trim ().replace ('\\', '/');

		while (p.startsWith ("./") || p.startsWith ("../"))		p = p.substring (p.indexOf ('/') + 1);
		if (p.startsWith ("conf/"))								p = p.substring (5);
		while (p.endsWith ("/") && (p.length () > 1))			p = p.substring (0, p.length () - 1);
		return p;
	}

	/**
	 * The file (or folder) of the folder a path of the project stands for, or
	 * null when the folder has none: the path under the folder, then with its
	 * first parts left out one at a time, then by its name alone if only one
	 * thing of the folder is called so.
	 */
	public File studentFile (String path, boolean dir)
	{
		if ((path == null) || (path.trim ().length () == 0))		return null;
		if (new File (path).isAbsolute ())						return null;		// said in full: nothing to look for

		String	p = logical (path);
		if (p.length () == 0)		return null;

		for (String s = p; s != null; s = (s.indexOf ('/') >= 0) ? s.substring (s.indexOf ('/') + 1) : null)
		{
			File	f = new File (root, s);

			if (dir ? f.isDirectory () : f.isFile ())		return f;
		}
		List<File>	l = byName.get (new File (p).getName ());
		if (l == null)				return null;
		File		found = null;
		for (File f : l)
			if (dir ? f.isDirectory () : f.isFile ())
			{
				if (found != null)		return null;				// more than one: no telling which
				found	= f;
			}
		return found;
	}

	/** A file of the project, or the one of the folder (by its absolute path) when it has it. */
	public String resolveFile (String path)
	{
		File	f = studentFile (path, false);

		if (f == null)			return path;
		note (path + " -> " + f.getPath ());
		return f.getPath ();
	}

	/* ------------------------------------------------------------------ */
	/* What the robots of the team run                                     */
	/* ------------------------------------------------------------------ */

	/**
	 * The files the modules of a robot name, as the team has them: the machines of
	 * states and the folders of behaviours put together in {@link #staging}, any
	 * other file taken from the folder when it has it. The description (DESC) of
	 * the virtual robot is left as it is: which one it is depends on the colour the
	 * robot plays in, and it is resolved ({@link #resolveFile}) when that is known.
	 */
	public void apply (DeployArch.Robot r) throws IOException
	{
		for (DeployArch.Module m : r.modules)
		{
			String		prg = m.get ("PRG");
			String		beh = m.get ("BEH");

			for (String k : FILE_KEYS)
			{
				String	v = m.get (k);

				if (v == null)															continue;
				if (k.equals ("PRG") && v.toLowerCase (Locale.ROOT).endsWith (HFSM))	m.set (k, stageMachine (v));
				else																	m.set (k, resolveFile (v));
			}
			if (beh != null)
				m.set ("BEH", stageFolder (beh));
			else if ((prg != null) && prg.toLowerCase (Locale.ROOT).endsWith (LUA) && (studentFile (LUA_BEH, true) != null))
				m.set ("BEH", stageFolder (LUA_BEH));							// the behaviours of a Lua program, as the team has them
		}
	}

	/**
	 * A machine of states copied to {@link #staging} (the one of the folder, or
	 * else the one of the project), with the folder of its behaviours and the
	 * machines it takes in pointing at their copies: the absolute path of the copy.
	 */
	public String stageMachine (String path) throws IOException
	{
		String	key = "hfsm:" + logical (path);
		String	done = staged.get (key);

		if (done != null)		return done;

		File	src = studentFile (path, false);
		boolean	mine = (src != null);
		if (src == null)		src = new File (path);
		if (!src.isFile ())
		{
			note ("machine " + path + " not found: left as it is");
			return path;
		}

		File	dst = new File (new File (staging, "hfsm"), logical (path));
		staged.put (key, dst.getPath ());							// before its machines: a machine that takes itself in is copied once

		JsonObject	o = JsonParser.parseString (new String (Files.readAllBytes (src.toPath ()), StandardCharsets.UTF_8)).getAsJsonObject ();
		String		beh = o.has ("behpath") && o.get ("behpath").isJsonPrimitive () ? o.get ("behpath").getAsString () : null;
		String		parent = parentOf (path);

		// the behaviours: where it says, else beside it (as HFSM has it), beside the file it was copied from
		if ((beh == null) || (beh.trim ().length () == 0))		o.addProperty ("behpath", src.getAbsoluteFile ().getParent ());
		else													o.addProperty ("behpath", stageFolder (beh));
		if (o.has ("machine") && o.get ("machine").isJsonObject ())		externs (o.getAsJsonObject ("machine"), parent);

		Files.createDirectories (dst.getParentFile ().toPath ());
		Files.write (dst.toPath (), (GSON.toJson (o) + "\n").getBytes (StandardCharsets.UTF_8));
		note ("machine " + path + " (" + (mine ? "team's" : "project's") + ") -> " + dst.getPath ());
		return dst.getPath ();
	}

	/** The extern meta states of a machine, at any depth, pointing at the copies of their machines. */
	protected void externs (JsonObject state, String parent) throws IOException
	{
		JsonElement		e = state.get ("path");

		if (state.has ("extern") && state.get ("extern").isJsonPrimitive () && state.get ("extern").getAsBoolean ()
			&& (e != null) && e.isJsonPrimitive ())
		{
			String	p = e.getAsString ().trim ();

			// as HFSMJson.externFile: said from the project, or else beside the machine
			if (!new File (p).isAbsolute () && !p.startsWith ("./") && !p.startsWith ("../"))
				p = (parent.length () > 0) ? (parent + "/" + p) : p;
			state.addProperty ("path", stageMachine (p));
		}

		JsonElement		ss = state.get ("states");
		if ((ss != null) && ss.isJsonArray ())
			for (JsonElement s : (JsonArray) ss)
				if (s.isJsonObject ())		externs (s.getAsJsonObject (), parent);
	}

	/**
	 * A folder of behaviours as the team has it: when the folder has it, the one of
	 * the project copied to {@link #staging} with the files of the team over it
	 * (the absolute path of the copy); when it does not, the one of the project.
	 */
	public String stageFolder (String path) throws IOException
	{
		String	key = "dir:" + logical (path);
		String	done = staged.get (key);

		if (done != null)		return done;

		File	mine = studentFile (path, true);
		if (mine == null)
		{
			staged.put (key, path);
			return path;
		}

		File	dst = new File (new File (staging, "dirs"), logical (path));
		File	prj = new File (path);
		if (prj.isDirectory ())		copy (prj, dst);		// what the team left out, from the project
		copy (mine, dst);																	// and what it changed, over it
		staged.put (key, dst.getPath ());
		note ("behaviours " + path + " -> " + dst.getPath () + " (" + mine.getPath () + " over the project's)");
		return dst.getPath ();
	}

	static private void copy (File src, File dst) throws IOException
	{
		File[]		l = src.listFiles ();

		Files.createDirectories (dst.toPath ());
		if (l == null)			return;
		for (File f : l)
		{
			if (f.getName ().startsWith ("."))		continue;
			File	d = new File (dst, f.getName ());
			if (f.isDirectory ())					copy (f, d);
			else									Files.copy (f.toPath (), d.toPath (), StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/** The folder a path of the project is in, as a path of the project ("./conf/programs/hfsm/x.hfsm" -> "./conf/programs/hfsm"). */
	static protected String parentOf (String path)
	{
		String	p = path.trim ().replace ('\\', '/');
		int		k = p.lastIndexOf ('/');

		return (k > 0) ? p.substring (0, k) : ".";
	}

	/* ------------------------------------------------------------------ */
	/* Moving what was put together                                        */
	/* ------------------------------------------------------------------ */

	/**
	 * What was put together for the team, copied to another folder (the one of a
	 * league, say), with the paths the machines of states say pointing at the
	 * copy. From then on it is the folder of the team. What it was put together
	 * in is left as it was. Returns where it was.
	 */
	public File copyTo (File dst) throws IOException
	{
		File	old = staging;

		dst	= dst.getAbsoluteFile ();
		if (dst.equals (old))		return old;
		if (old.isDirectory ())		copy (old, dst);
		else						Files.createDirectories (dst.toPath ());
		rewrite (dst, old.getPath (), dst.getPath ());
		movedTo (old, dst);
		return old;
	}

	/** The folder of the team is now another one, the files in it already pointing at it (a league moved, say). */
	public void movedTo (File old, File dst)
	{
		staging	= dst.getAbsoluteFile ();
		for (Map.Entry<String, String> e : staged.entrySet ())
			e.setValue (rebase (e.getValue (), old.getPath (), staging.getPath ()));
	}

	/**
	 * The paths the machines of states of a folder say (any .hfsm in it, at any
	 * depth) that are under one folder, made to say the same under another one.
	 */
	static public void rewrite (File dir, String from, String to) throws IOException
	{
		List<File>	l = new ArrayList<File> ();

		collect (dir, HFSM, l);
		for (File f : l)
		{
			String	text = new String (Files.readAllBytes (f.toPath ()), StandardCharsets.UTF_8);
			String	out = text;

			// as a string of JSON: the folder, and nothing but it (it is followed by a separator or the quote)
			for (String sep : new String[] { "/", "\\\\", "\"" })
			{
				out	= out.replace ("\"" + from + sep, "\"" + to + sep);
				out	= out.replace ("\"" + from.replace ("\\", "\\\\") + sep, "\"" + to.replace ("\\", "\\\\") + sep);
			}
			if (!out.equals (text))		Files.write (f.toPath (), out.getBytes (StandardCharsets.UTF_8));
		}
	}

	/** A path under one folder, the same under another one; any other path as it is. */
	static public String rebase (String path, String from, String to)
	{
		if ((path == null) || (from == null) || (to == null))		return path;
		if (path.equals (from))										return to;
		if (path.startsWith (from + File.separator) || path.startsWith (from + "/"))
			return to + path.substring (from.length ());
		return path;
	}

	/** Deletes a folder, with what is in it. */
	static public void delete (File f)
	{
		File[]	l = f.listFiles ();

		if (l != null)		for (File c : l)		delete (c);
		f.delete ();
	}

	protected void note (String text)		{ if (!notes.contains (text))		notes.add (text); }
}
