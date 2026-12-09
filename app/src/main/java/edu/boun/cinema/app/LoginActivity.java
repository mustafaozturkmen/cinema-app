package edu.boun.cinema.app;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import edu.boun.cinema.app.net.Connection;
import edu.boun.cinema.app.net.Protocol;
import edu.boun.cinema.app.net.WireLog;
import edu.boun.cinema.app.ui.Chrome;
import edu.boun.cinema.app.ui.Messages;
import edu.boun.cinema.app.ui.Ui;

/** Launcher: the marquee sign, a username (3–20 of [A-Za-z0-9_]) and the server row. */
public class LoginActivity extends AppCompatActivity implements Connection.Listener, Chrome.Host {
    private CinemaApp app;
    private EditText username;
    private TextView hint, goText, status, addr, retry;
    private View go, dot, serverRow;
    private ValueAnimator neon;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        app = CinemaApp.get(this);
        username = findViewById(R.id.username);
        hint = findViewById(R.id.hint);
        go = findViewById(R.id.go);
        goText = findViewById(R.id.goText);
        status = findViewById(R.id.serverStatus);
        addr = findViewById(R.id.serverAddr);
        retry = findViewById(R.id.retry);
        dot = findViewById(R.id.serverDot);
        serverRow = findViewById(R.id.serverRow);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        dot.setBackground(d);
        // radial-gradient(120% 50% at 50% 0%, rgba(255,190,80,.2), transparent 60%) on the ground
        findViewById(R.id.root).setBackground(glowBackground());

        if (savedInstanceState == null) username.setText(app.username());
        username.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_GO
                    || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN)) {
                getInLine();
                return true;
            }
            return false;
        });
        go.setOnClickListener(v -> getInLine());
        findViewById(R.id.change).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        retry.setOnClickListener(v -> app.connection().retryNow());
        startNeon();
    }

    private android.graphics.drawable.Drawable glowBackground() {
        GradientDrawable g = new GradientDrawable();
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setColors(new int[] {0x33FFBE50, 0x00FFBE50});
        g.setGradientCenter(0.5f, 0f);
        g.setGradientRadius(Ui.dpf(this, 420));
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[] {new android.graphics.drawable.ColorDrawable(Ui.GROUND), g});
        return l;
    }

    /** cb-glow: the CINEMA neon breathes over 3 s. */
    private void startNeon() {
        TextView t = findViewById(R.id.neon);
        float d = getResources().getDisplayMetrics().density;
        if (!Ui.animationsOn()) {
            t.setShadowLayer(18 * d, 0, 0, 0x8CFFC85A);
            return;
        }
        neon = ValueAnimator.ofFloat(0, 1);
        neon.setDuration(1500);
        neon.setRepeatMode(ValueAnimator.REVERSE);
        neon.setRepeatCount(ValueAnimator.INFINITE);
        neon.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            t.setShadowLayer((18 + 12 * f) * d, 0, 0, Ui.alpha(0xFFFFC85A, 0.55f + 0.30f * f));
        });
        neon.start();
    }

    @Override
    protected void onStart() {
        super.onStart();
        app.connection().addListener(this);
        onState(app.connection().state());
        if (neon != null) neon.resume();
    }

    @Override
    protected void onStop() {
        app.connection().removeListener(this);
        if (neon != null) neon.pause();
        super.onStop();
    }

    @Override
    public View wireAnchor() {
        return serverRow;
    }

    @Override
    public void onState(Connection.State s) {
        int color;
        int text;
        switch (s.status) {
            case ONLINE: color = Ui.OK; text = R.string.server_reachable; break;
            case BUSY: color = Ui.ERR; text = R.string.server_busy; break;
            case OFFLINE: color = Ui.ERR; text = R.string.server_unreachable; break;
            case IDLE:
                boolean idle = Connection.IDLE_BEFORE_LOGIN.equals(s.reason);
                color = idle ? Ui.OK : Ui.WARN;
                text = idle ? R.string.server_reachable : R.string.server_connecting;
                break;
            default: color = Ui.WARN; text = R.string.server_connecting;
        }
        ((GradientDrawable) dot.getBackground()).setColor(color);
        status.setText(text);
        addr.setText(app.host() + ":" + (s.port > 0 ? String.valueOf(s.port) : app.portSpec()));
        boolean down = s.status == Connection.Status.OFFLINE || s.status == Connection.Status.BUSY;
        retry.setVisibility(down ? View.VISIBLE : View.GONE);
    }

    private void getInLine() {
        if (busy) return;
        String name = username.getText().toString().trim();
        if (!Protocol.isValidUsername(name)) {
            app.wireLog().add(WireLog.Kind.LOCAL, "local: refused username \"" + name + "\" (3–20 of [A-Za-z0-9_])");
            hint.setText(R.string.username_invalid);
            hint.setTextColor(Ui.ERR);
            return;
        }
        hint.setText(R.string.username_hint);
        hint.setTextColor(Ui.text(0.55f));
        Connection conn = app.connection();
        if (conn.isLoggedIn() && !name.equals(conn.username())) {
            conn.logout();  // a different name: fresh session
            app.forgetUser();
        }
        busy = true;
        go.setEnabled(false);
        goText.setText(R.string.signing_in);
        conn.login(name).whenComplete((token, ex) -> {
            busy = false;
            go.setEnabled(true);
            goText.setText(R.string.get_in_line);
            if (ex == null) {
                app.rememberUser(name);
                startActivity(new Intent(this, MoviesActivity.class));
            } else {
                app.toast(Messages.forFailure(this, ex));
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (neon != null) neon.cancel();
        super.onDestroy();
    }
}
