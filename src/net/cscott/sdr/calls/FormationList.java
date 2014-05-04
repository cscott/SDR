package net.cscott.sdr.calls;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import net.cscott.jdoctest.Doctests;

/**
 * A list of common formations, specified with phantoms.
 * The actual formation definitions are in the package-scope
 * {@link FormationListSlow}, which is post-processed into
 * {@link FormationListFast}.  This class is a public wrapper for those
 * definitions and contains doc tests on the formations.
 *
 * @doc.test Almost all standard formations are maximally "breathed in".
 *  This includes single diamonds, which are defined on a 2x3 grid, but
 *  twin diamonds have unbreathed points.
 *  (EXPECT FAIL: our breather is pushing in the points of twin diamonds)
 *  js> for (let f of FormationList.all) {
 *    >   if (!Breather.breathe(f).equals(f)) {
 *    >     print("Unbreathed formation: "+f.getName());
 *    >   }
 *    > }
 *  js> // note: no output from the above
 * @doc.test Canonical formations should be centered.
 *  js> for (let f of FormationList.all) {
 *    >   if (!f.isCentered()) {
 *    >     print("Uncentered formation: "+f.getName());
 *    >   }
 *    > } ; undefined
 *  js> // note no output from the above.
 * @doc.test Canonical formations should be oriented so that "most"
 *  dancers are facing north or south.  This seems to match standard
 *  diagrams best.  For asymmetric formations (like triangles), most
 *  dancers should be facing north.
 *  js> ns = Rotation.fromAbsoluteString("|");
 *  0 mod 1/2
 *  js> n = Rotation.fromAbsoluteString("n");
 *  0
 *  js> for (let f of FormationList.all) {
 *    >   facing = Array.from(f.dancers(), d => f.location(d).facing)
 *    >   l=facing.map(dir => (ns.includes(dir) || dir.includes(ns)))
 *    >   if (l.filter(b => b).length <
 *    >       l.filter(b => !b).length) {
 *    >     print("Unexpected orientation: "+f.getName());
 *    >   }
 *    >   l = facing.filter(dir => (ns.includes(dir) || dir.includes(ns)))
 *    >             .map(dir => (n.includes(dir) || dir.includes(n)))
 *    >   if (l.filter(b => b).length <
 *    >       l.filter(b => !b).length) {
 *    >     print("Unexpected asymmetric orientation: "+f.getName());
 *    >   }
 *    > } ; undefined
 *  js> // note no output from the above.
 * @doc.test Formations in the formation list should be named to match their
 *  field name, except that underscores become spaces (and some other
 *  minor abbreviations/tweaks occur, see below).
 *  js> flc = java.lang.Class.forName('net.cscott.sdr.calls.FormationList')
 *  class net.cscott.sdr.calls.FormationList
 *  js> flds = Array.from(flc.getFields()).filter(f =>
 *    >         java.lang.reflect.Modifier.isPublic(f.getModifiers()) &&
 *    >         java.lang.reflect.Modifier.isStatic(f.getModifiers()) &&
 *    >         !f.getName().equals("all")); undefined
 *  js> flds.every(f => {
 *    >    const name = f.getName();
 *    >    return (FormationList[name].getName()
 *    >            .replace(' ','_').replace('-','_')
 *    >            .replace("1/4","QUARTER")
 *    >            .replace("3/4","THREE_QUARTER")
 *    >            .replaceAll("^(\\d+)", "_$1")
 *    >            .equals(name));
 *    > })
 *  true
 * @doc.test There should be a matcher for every formation. (Although there
 *  are more matchers than there are formations.)
 *  js> for (let f of FormationList.all) {
 *    >   let name = (f.getName()
 *    >                .replace("1/4","QUARTER")
 *    >                .replace("3/4","THREE_QUARTER")
 *    >                .replaceAll("^(\\d+)", "_$1")
 *    >                .replaceAll("(\\d+)([A-Za-z])", "$1_$2"));
 *    >   try {
 *    >     if (Matcher.valueOf(name).toString() != f.getName())
 *    >        print("Matcher name mismatch: "+f.getName());
 *    >   } catch (e) {
 *    >     print("No matcher for "+f.getName());
 *    >   }
 *    > }; undefined
 *  js> // note: no output
 * @doc.test The "slow" and "fast" versions of the formations should be
 *  identical (modulo the exact identity of the phantom dancers)
 *  js> len = FormationListSlow.all.size(); undefined
 *  js> FormationListFast.all.size() == len
 *  true
 *  js> function compare(a, b) {
 *    >    if (!a.getName().equals(b.getName())) return false;
 *    >    d1=a.sortedDancers(); d2=b.sortedDancers();
 *    >    if (d1.size() != d2.size()) return false;
 *    >    // make all phantoms equivalent
 *    >    m=new java.util.HashMap();
 *    >    for (let i=0; i<d1.size(); i++) {
 *    >      if (!(d1.get(i) instanceof PhantomDancer)) return false;
 *    >      if (!(d2.get(i) instanceof PhantomDancer)) return false;
 *    >      m.put(d1.get(i), d2.get(i));
 *    >    }
 *    >    aa=a.map(m);
 *    >    return aa.equals(b);
 *    > }
 *  js> matches=0
 *  0
 *  js> for (f in FormationListFast) {
 *    >    if (/^(all|registerNatives|[$].*)$/.test(f))
 *    >      continue;
 *    >    if (compare(FormationListSlow[f], FormationListFast[f]))
 *    >      matches++;
 *    > }; matches == len;
 *  true
 */
// can use MatcherList to associate phantoms with real dancers.
@Doctests
public abstract class FormationList extends FormationListFast {
    // no implementation: all the interesting stuff is in FormationListSlow.

    /** Return the named formation.  Case-insensitive. */
    public static NamedTaggedFormation valueOf(String s) {
        s = s.toUpperCase()
             .replace(' ','_')
             .replace("1/4","QUARTER")
             .replace("3/4","THREE_QUARTER")
             .replaceAll("(\\d+)_?X(\\d+)", "_$1x$2");
        try {
            return (NamedTaggedFormation)
                FormationList.class.getField(s).get(null);
        } catch (IllegalAccessException e) {
            throw new RuntimeException("No such formation: "+s);
        } catch (NoSuchFieldException e) {
            throw new RuntimeException("No such formation: "+s);
        }
    }

    /** Show all the defined formations. */
    public static void main(String[] args) throws Exception {
        for (Field f : FormationList.class.getFields()) {
            if (Modifier.isPublic(f.getModifiers()) &&
                Modifier.isStatic(f.getModifiers()) &&
                f.getName().toUpperCase().equals(f.getName())) {
                NamedTaggedFormation ff = (NamedTaggedFormation) f.get(null);
                System.out.println("FormationList."+f.getName());
                System.out.println(ff.toStringDiagram());
                System.out.println(ff.toString());
                System.out.println();
            }
        }
    }
}
