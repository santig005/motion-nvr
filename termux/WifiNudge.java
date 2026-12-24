import android.os.Binder;
import android.os.IBinder;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/**
 * Gets the NVR phone back onto Wi-Fi without anybody touching it. Run by watchdog.sh (wifi_tick)
 * through app_process, as the Termux user: no root, no adb, nothing to install.
 *
 *   info                 screen, radio and connection state (changes nothing)
 *   light [secs]         only keep the screen lit, to check that it works (changes nothing else)
 *   heal [secs] [netId]  radio on if it is off, screen lit, ask for a reconnection; if that has not
 *                        worked halfway through, ask for the saved network [netId] by name
 *   cycle [secs] [netId] same, after switching the radio off and on
 * heal and cycle stop as soon as the phone is connected and say what had been asked by then.
 *
 * Why the SCREEN: Android stops looking for networks while it is off. On 2026-08-14 and again on
 * 2026-12-24 (18 h 45 min offline) the phone rejoined the moment a person woke it, not before.
 * Asking for a scan directly does not work: startScan() answers false from the background.
 *
 * Why the radio calls are allowed: setWifiEnabled() is refused to apps targeting Android 10+, but
 * Termux:API targets 28 and shares its uid (and permissions) with Termux. Checked on the phone
 * (Android 13) on 2026-12-24.
 *
 * Built into wifi-nudge.jar by build-wifi-nudge.sh. Exit: 0 = done, 1 = failed, 2 = usage.
 */
public class WifiNudge {
    static final int WIFI_ENABLED = 3;
    // SCREEN_BRIGHT | ACQUIRE_CAUSES_WAKEUP | ON_AFTER_RELEASE (letting go restarts the screen timeout)
    static final int SCREEN_BRIGHT_AND_WAKE = 0x0000000a | 0x10000000 | 0x20000000;
    static final String PKG = "com.termux.api";
    static Object wifi, power;

    static Object service(String name, String stub) throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
        if (b == null) throw new IllegalStateException("no service " + name);
        return Class.forName(stub).getMethod("asInterface", IBinder.class).invoke(null, b);
    }

    static Method find(Object o, String name) {
        for (Method m : o.getClass().getMethods()) if (m.getName().equals(name)) return m;
        throw new IllegalStateException("no method " + name);
    }

    static Object call(Object o, String name, Object... a) throws Exception {
        try {
            return find(o, name).invoke(o, a);
        } catch (InvocationTargetException e) {
            throw new Exception(name + ": " + e.getCause(), e.getCause());
        }
    }

    static int radio() throws Exception { return (Integer) call(wifi, "getWifiEnabledState"); }

    static boolean setRadio(boolean on) throws Exception {
        return (Boolean) call(wifi, "setWifiEnabled", PKG, on);
    }

    /** Never leave the radio off: keep asking until it reports enabled. */
    static boolean radioOn() throws Exception {
        for (int i = 0; i < 5; i++) {
            if (radio() == WIFI_ENABLED) return true;
            setRadio(true);
            Thread.sleep(2000);
        }
        return radio() == WIFI_ENABLED;
    }

    /** The argument list differs between Android versions, so it is filled in by type. */
    static void screenOn(IBinder token) throws Exception {
        Class<?>[] t = find(power, "acquireWakeLock").getParameterTypes();
        Object[] a = new Object[t.length];
        int ints = 0, strings = 0;
        for (int i = 0; i < t.length; i++) {
            if (i == 0) a[i] = token;
            else if (t[i] == int.class) a[i] = ints++ == 0 ? SCREEN_BRIGHT_AND_WAKE : 0;
            else if (t[i] == String.class) { strings++; a[i] = strings == 1 ? "nvr:wifi" : strings == 2 ? "com.termux" : null; }
        }
        call(power, "acquireWakeLock", a);
    }

    static boolean lit() throws Exception { return (Boolean) call(power, "isInteractive"); }

    /** Has an address on Wi-Fi. (IWifiManager.getConnectionInfo throws when called this way on the A03.) */
    static boolean connected() throws Exception {
        NetworkInterface w = NetworkInterface.getByName("wlan0");
        if (w == null || !w.isUp()) return false;
        for (InetAddress x : Collections.list(w.getInetAddresses())) if (x instanceof Inet4Address) return true;
        return false;
    }

    static String state() throws Exception { return "screen=" + lit() + " radio=" + radio() + " connected=" + connected(); }

    /** A refused request is reported, not fatal: the other ones may still work. */
    static String ask(String name, Object... a) {
        try { return name + "=" + call(wifi, name, a); } catch (Exception e) { return name + " failed (" + e.getMessage() + ")"; }
    }

    static IBinder held;
    /**
     * One lock is not enough: the A03 goes dark about 3 s after it is taken, and going dark makes Android
     * drop the search it had started. So a fresh lock is taken every second, before the old one goes.
     */
    static void keepLit() throws Exception {
        IBinder next = new Binder(), old = held;
        screenOn(next);
        held = next;
        if (old != null) call(power, "releaseWakeLock", old, 0);
    }

    public static void main(String[] args) {
        int rc = 0;
        try {
            String cmd = args.length > 0 ? args[0] : "";
            long secs = args.length > 1 ? Long.parseLong(args[1]) : 30;
            int net = args.length > 2 ? Integer.parseInt(args[2]) : -1;
            power = service("power", "android.os.IPowerManager$Stub");
            wifi = service("wifi", "android.net.wifi.IWifiManager$Stub");
            boolean cycle = cmd.equals("cycle"), light = cmd.equals("light");
            if (cmd.equals("info")) {
                System.out.println(state());
            } else if (light || cycle || cmd.equals("heal")) {
                StringBuilder did = new StringBuilder(), screen = new StringBuilder();
                String before = state();
                keepLit();
                if (!light) {
                    try {
                        if (cycle) { setRadio(false); Thread.sleep(3000); }
                    } finally {
                        if (!radioOn()) { rc = 1; did.append(" radio stays off;"); }
                    }
                    keepLit();
                    did.append(" ").append(ask("reconnect", PKG));
                }
                for (long i = 1; i <= secs; i++) {
                    Thread.sleep(1000);
                    screen.append(lit() ? '#' : '.');
                    if (!light && connected()) { did.append(" -> CONNECTED at ").append(i).append("s"); break; }
                    if (!light && i == secs / 2 && net >= 0) did.append(" ").append(i).append("s: ").append(ask("enableNetwork", net, true, PKG));
                    keepLit();
                }
                System.out.println(cmd + ": " + before + " -> " + state() + did + " lit=" + screen);
                call(power, "releaseWakeLock", held, 0);
            } else {
                System.out.println("usage: WifiNudge info | light [secs] | heal [secs] [netId] | cycle [secs] [netId]");
                rc = 2;
            }
        } catch (Throwable e) {
            System.out.println("ERROR " + e);
            rc = 1;
        }
        System.out.flush();
        System.exit(rc);
    }
}
