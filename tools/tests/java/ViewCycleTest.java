import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

// 1.3.3 view-wheel fix (view.ViewCycle): going isometric -> first person must switch that player's third-person setting
// off, or Viewpoint's ThirdPerson.poll puts third person straight back. Runs the fix on the real Viewpoint jar, loaded in
// its own class loader the way player 2's copy is.
public class ViewCycleTest {
    static ClassLoader copy;

    static Object toggle(String name) throws Exception {
        Field f = Class.forName("viewpoint.camera.CameraSettings", true, copy).getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }
    static boolean get(String name) throws Exception { Object t = toggle(name); return (Boolean) t.getClass().getMethod("get").invoke(t); }
    static void set(String name, boolean v) throws Exception { Object t = toggle(name); t.getClass().getMethod("set", boolean.class).invoke(t, v); }
    static void viewOn(boolean on) throws Exception { Class.forName("viewpoint.core.View", true, copy).getField("enabled").setBoolean(null, on); }

    public static void main(String[] a) throws Exception {
        copy = new URLClassLoader(new URL[] { Path.of(a[0]).toUri().toURL(), Path.of(a[1]).toUri().toURL() }, ClassLoader.getPlatformClassLoader());
        // the situation from the report: she cycled into third person once (setting on), then to isometric (view off)
        set("ON_FOOT", true); viewOn(false);
        boolean did = jp.viewpointsplit.view.ViewCycle.intoFirstPerson(copy, false, false);
        T.check("isometric -> first person on foot: third-person setting switched off", did && !get("ON_FOOT"), "did " + did + ", ON_FOOT " + get("ON_FOOT"));
        set("SEATED", true); viewOn(false);
        did = jp.viewpointsplit.view.ViewCycle.intoFirstPerson(copy, true, false);
        T.check("isometric -> first person in a vehicle: seated setting switched off", did && !get("SEATED"), "did " + did + ", SEATED " + get("SEATED"));
        set("ON_FOOT", false); viewOn(true);
        did = jp.viewpointsplit.view.ViewCycle.intoFirstPerson(copy, false, false);
        T.check("first -> third person is left to Viewpoint (view on: nothing changed)", !did && !get("ON_FOOT"), "did " + did);
        T.done("view cycle");
    }
}
