package edu.boun.cinema.app;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import edu.boun.cinema.app.net.Connection;
import edu.boun.cinema.app.net.Movie;
import edu.boun.cinema.app.net.PortList;
import edu.boun.cinema.app.net.SeatSession;
import edu.boun.cinema.app.net.ServerError;
import edu.boun.cinema.app.net.Showtime;
import edu.boun.cinema.app.net.WireLog;
import edu.boun.cinema.app.ui.Chrome;
import edu.boun.cinema.app.ui.Fonts;
import edu.boun.cinema.app.ui.Message;
import edu.boun.cinema.app.ui.Messages;
import edu.boun.cinema.app.ui.Ui;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns the app-wide Connection, the WireLog and the booking sessions (they survive rotation). */
public final class CinemaApp extends Application
        implements Application.ActivityLifecycleCallbacks, Connection.Listener, Chrome.Retry {

    public static final String TAG = "CinemaApp";
    private static final String DEFAULT_HOST = "192.168.43.10";

    private SharedPreferences prefs;
    private WireLog wireLog;
    private Connection connection;
    private Handler main;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "cinema-io");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, SeatSession> sessions = new HashMap<>();
    /** Catalog cache filled by the Movies screen (UI thread only). */
    public final Map<String, Movie> movies = new LinkedHashMap<>();
    public final Map<String, Showtime> showtimes = new LinkedHashMap<>();
    private Activity current;
    private SeatSession active;

    public static CinemaApp get(Context c) {
        return (CinemaApp) c.getApplicationContext();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Fonts.init(this);
        prefs = getSharedPreferences("cinema", MODE_PRIVATE);
        main = new Handler(Looper.getMainLooper());
        wireLog = new WireLog();
        // producer-consumer: reader/writer/timer threads → main Looper
        wireLog.setNotifier(main::post);
        connection = new Connection(wireLog, main::post);
        connection.addListener(this);
        if (prefs.getBoolean("signedIn", false)) connection.restoreUser(username());
        connection.start(host(), ports());
        registerActivityLifecycleCallbacks(this);
    }

    public Connection connection() { return connection; }

    public WireLog wireLog() { return wireLog; }

    /** A background thread for blocking work (Settings → Test connection). Never the UI thread. */
    public ExecutorService io() { return io; }

    public Handler main() { return main; }

    // ---------------------------------------------------------------- preferences

    public String host() { return prefs.getString("host", DEFAULT_HOST); }

    /** The Settings port field as typed: one port, a list or a range (C2 cluster). */
    public String portSpec() {
        String spec = prefs.getString("ports", PortList.DEFAULT);
        return PortList.error(spec) == null ? spec : PortList.DEFAULT;
    }

    public List<Integer> ports() { return PortList.parse(portSpec()); }

    public void setServer(String host, String portSpec) {
        List<Integer> ports = PortList.parse(portSpec);
        prefs.edit().putString("host", host).putString("ports", portSpec.trim()).apply();
        connection.start(host, ports);
    }

    public boolean showWire() { return prefs.getBoolean("showWire", true); }

    public void setShowWire(boolean on) {
        prefs.edit().putBoolean("showWire", on).apply();
        if (current != null) {
            Chrome c = Chrome.of(current);
            if (c != null) c.setWireVisible(on);
        }
    }

    public String username() { return prefs.getString("username", ""); }

    public void rememberUser(String name) {
        prefs.edit().putString("username", name).putBoolean("signedIn", true).apply();
    }

    public void forgetUser() {
        prefs.edit().putBoolean("signedIn", false).apply();
        sessions.clear();
        active = null;
    }

    // ---------------------------------------------------------------- sessions

    public SeatSession session(String stId) {
        SeatSession s = sessions.get(stId);
        if (s == null) {
            s = new SeatSession(stId, connection, wireLog, SystemClock::elapsedRealtime);
            sessions.put(stId, s);
        }
        return s;
    }

    public void setActiveSession(SeatSession s) { active = s; }

    // ---------------------------------------------------------------- messages

    public void toast(Message m) {
        if (m == null || current == null) return;
        Chrome c = Chrome.of(current);
        if (c != null) c.show(m);
    }

    @Override
    public void onServerError(ServerError e) {
        List<String> seats = Collections.emptyList();
        long ttl = 30;
        if (active != null) {
            seats = active.currentHold() != null ? active.currentHold().seats : active.lastLostSeats();
            if (active.holdTtlMs() > 0) ttl = Math.round(active.holdTtlMs() / 1000.0);
        }
        toast(Messages.forError(this, e, seats, ttl));
    }

    @Override
    public void onSessionRenewed(String username) {
        toast(new Message(getString(R.string.msg_renewed), getString(R.string.msg_renewed_body, username),
                "RESUME → UNAUTHORIZED → LOGIN " + username, Ui.WARN));
    }

    @Override
    public void onState(Connection.State s) {
        // The saved name was refused after a server restart: back to Login (T-28).
        if (s.status == Connection.Status.ONLINE && !connection.isLoggedIn()
                && prefs.getBoolean("signedIn", false) && connection.username() == null
                && current != null && !(current instanceof LoginActivity)) {
            forgetUser();
            Intent i = new Intent(current, LoginActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            current.startActivity(i);
            toast(new Message(getString(R.string.msg_signed_out), getString(R.string.msg_signed_out_body),
                    "UNAUTHORIZED", Ui.ERR));
        }
    }

    @Override
    public void retryNow() {
        connection.retryNow();
    }

    // ---------------------------------------------------------------- activity callbacks

    @Override
    public void onActivityCreated(Activity a, Bundle b) {
        // Edge-to-edge on every API level; Chrome pads each screen for the bars.
        WindowCompat.setDecorFitsSystemWindows(a.getWindow(), false);
        new WindowInsetsControllerCompat(a.getWindow(), a.getWindow().getDecorView())
                .setAppearanceLightStatusBars(false);
    }

    @Override
    public void onActivityStarted(Activity a) {
        Chrome c = Chrome.install(a, wireLog, connection, this);
        c.setWireVisible(showWire());
        current = a;
    }

    @Override
    public void onActivityResumed(Activity a) {
        current = a;
    }

    @Override
    public void onActivityPaused(Activity a) {}

    @Override
    public void onActivityStopped(Activity a) {
        if (current == a) current = null;
    }

    @Override
    public void onActivitySaveInstanceState(Activity a, Bundle b) {}

    @Override
    public void onActivityDestroyed(Activity a) {}
}
