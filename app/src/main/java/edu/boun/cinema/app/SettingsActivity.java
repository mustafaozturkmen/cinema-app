package edu.boun.cinema.app;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import edu.boun.cinema.app.net.Connection;
import edu.boun.cinema.app.net.WireLog;
import edu.boun.cinema.app.ui.BlinkDot;
import edu.boun.cinema.app.ui.Chrome;
import edu.boun.cinema.app.ui.Ui;

/** "Projection room": server host + port (SharedPreferences), Test connection, wire-log toggle. */
public class SettingsActivity extends AppCompatActivity implements Chrome.Host {
    private CinemaApp app;
    private EditText host, port;
    private TextView test, error, resultTitle, resultBody;
    private View result, save;
    private BlinkDot resultDot;
    private boolean testing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        app = CinemaApp.get(this);
        host = findViewById(R.id.host);
        port = findViewById(R.id.port);
        test = findViewById(R.id.test);
        error = findViewById(R.id.fieldError);
        result = findViewById(R.id.result);
        resultTitle = findViewById(R.id.resultTitle);
        resultBody = findViewById(R.id.resultBody);
        resultDot = findViewById(R.id.resultDot);
        save = findViewById(R.id.save);
        if (savedInstanceState == null) {
            host.setText(app.host());
            port.setText(String.valueOf(app.port()));
        }
        ((TextView) findViewById(R.id.findingBody)).setText(
                Ui.monoArgs(getString(R.string.finding_body), Ui.GOLD, "ip addr", "10.0.2.2"));
        SwitchCompat sw = findViewById(R.id.wireSwitch);
        sw.setChecked(app.showWire());
        sw.setThumbTintList(new ColorStateList(new int[][] {{android.R.attr.state_checked}, {}},
                new int[] {Ui.GOLD, 0xFFB8B5BF}));
        sw.setTrackTintList(new ColorStateList(new int[][] {{android.R.attr.state_checked}, {}},
                new int[] {Ui.alpha(Ui.GOLD, 0.45f), 0x40FFFFFF}));
        sw.setOnCheckedChangeListener((b, on) -> app.setShowWire(on));
        findViewById(R.id.wireRow).setOnClickListener(v -> sw.toggle());
        findViewById(R.id.back).setOnClickListener(v -> finish());
        test.setOnClickListener(v -> testConnection());
        save.setOnClickListener(v -> {
            int p = validPort();
            String h = validHost();
            if (h == null || p < 0) return;
            app.setServer(h, p);
            finish();
        });
    }

    /** This screen shows its own connection status; the offline bar would cover the address fields. */
    @Override
    public boolean showConnectionBanner() { return false; }

    @Override
    public View wireAnchor() {
        return save;
    }

    private String validHost() {
        String h = host.getText().toString().trim();
        if (h.isEmpty() || h.contains(" ")) {
            showError(getString(R.string.host_invalid));
            return null;
        }
        return h;
    }

    private int validPort() {
        try {
            int p = Integer.parseInt(port.getText().toString().trim());
            if (p >= 1 && p <= 65535) {
                error.setVisibility(View.GONE);
                return p;
            }
        } catch (NumberFormatException ignored) {
            // fall through
        }
        showError(getString(R.string.port_invalid));
        return -1;
    }

    private void showError(String s) {
        error.setText(s);
        error.setVisibility(View.VISIBLE);
        app.wireLog().add(WireLog.Kind.LOCAL, "local: " + s);
    }

    /** A one-off TCP connect on the io thread (never network on the main thread). */
    private void testConnection() {
        String h = validHost();
        int p = validPort();
        if (h == null || p < 0 || testing) return;
        testing = true;
        test.setText(R.string.testing);
        app.wireLog().add(WireLog.Kind.CONN, "test connection " + h + ":" + p + "…");
        app.io().execute(() -> {
            String err = null;
            long ms = -1;
            try {
                ms = Connection.probe(h, p, 3000);
            } catch (Exception e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            long fms = ms;
            String ferr = err;
            app.wireLog().add(WireLog.Kind.CONN, "test " + h + ":" + p + " → "
                    + (ferr == null ? "connected in " + fms + " ms" : "failed: " + ferr), ferr != null);
            runOnUiThread(() -> showResult(fms, ferr));
        });
    }

    private void showResult(long ms, String err) {
        testing = false;
        test.setText(R.string.test_connection);
        result.setVisibility(View.VISIBLE);
        int c = err == null ? Ui.OK : Ui.ERR;
        result.setBackground(Ui.round(Ui.alpha(c, 0.10f), Ui.dpf(this, 16), Ui.alpha(c, 0.28f), Ui.dpf(this, 1)));
        resultDot.setColor(c);
        resultTitle.setText(err == null ? R.string.projector_on : R.string.projector_off);
        resultBody.setText(err == null ? getString(R.string.connected_in, (int) ms) : err);
    }
}
