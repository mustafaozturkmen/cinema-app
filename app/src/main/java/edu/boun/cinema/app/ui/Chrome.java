package edu.boun.cinema.app.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import edu.boun.cinema.app.R;
import edu.boun.cinema.app.net.Connection;
import edu.boun.cinema.app.net.WireLog;

/**
 * Overlay on every screen: message cards (every ERR), the "server unreachable" banner, the
 * WIRE chip and the wire-log sheet. Installed by CinemaApp for each Activity.
 */
public final class Chrome extends FrameLayout implements WireLog.Listener, Connection.Listener {

    /** Optional hooks a screen can implement. */
    public interface Host {
        /** Colour of EVENT entries in the wire log (the movie accent). */
        default int wireAccent() { return Ui.GOLD; }
        /** A view at the bottom the WIRE chip should sit above (e.g. the seat-map sheet). */
        default View wireAnchor() { return null; }
        /** False on screens that show the connection state themselves (Settings). */
        default boolean showConnectionBanner() { return true; }
    }

    public interface Retry {
        void retryNow();
    }

    private final Activity activity;
    private final WireLog log;
    private final Connection conn;
    private final Retry retry;
    private final LinearLayout topStack;
    private final FrameLayout bannerSlot, toastSlot;
    private final LinearLayout chip;
    private final View chipDot;
    private final TextView chipBadge;
    private final WireSheet sheet;
    private OnBackPressedCallback backCallback;
    private Insets bars = Insets.NONE;
    private boolean wireVisible = true;
    private boolean wasOffline;
    private View banner;
    private TextView bannerTitle, bannerSub, bannerRetry, bannerChange;
    private View screenRoot;
    private int bannerSpace;
    private Connection.State shownState;
    private final Runnable bannerTick = this::updateBanner;
    private final android.view.ViewTreeObserver.OnGlobalLayoutListener follow = this::placeChip;

    public static Chrome install(Activity a, WireLog log, Connection conn, Retry retry) {
        ViewGroup content = a.findViewById(android.R.id.content);
        Object tag = content.getTag(R.id.chrome_tag);
        if (tag instanceof Chrome) return (Chrome) tag;
        Chrome c = new Chrome(a, log, conn, retry);
        content.addView(c, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        content.setTag(R.id.chrome_tag, c);
        // Edge-to-edge (targetSdk 37): pad the screen's own root for the system bars and keyboard.
        if (content.getChildCount() > 1) {
            View root = content.getChildAt(0);
            int l = root.getPaddingLeft(), t = root.getPaddingTop(), r = root.getPaddingRight(),
                    b = root.getPaddingBottom();
            ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
                Insets i = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                        | WindowInsetsCompat.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
                // bannerSpace: the offline bar pushes the screen down instead of covering it.
                v.setPadding(l + i.left, t + i.top + c.bannerSpace, r + i.right, b + Math.max(i.bottom, ime.bottom));
                return insets;
            });
            c.screenRoot = root;
            ViewCompat.requestApplyInsets(root);
        }
        if (a instanceof ComponentActivity) {
            c.backCallback = new OnBackPressedCallback(false) {
                @Override
                public void handleOnBackPressed() {
                    c.sheet.close();
                }
            };
            ((ComponentActivity) a).getOnBackPressedDispatcher().addCallback((ComponentActivity) a, c.backCallback);
        }
        return c;
    }

    public static Chrome of(Activity a) {
        ViewGroup content = a.findViewById(android.R.id.content);
        Object tag = content == null ? null : content.getTag(R.id.chrome_tag);
        return tag instanceof Chrome ? (Chrome) tag : null;
    }

    private Chrome(Activity a, WireLog log, Connection conn, Retry retry) {
        super(a);
        this.activity = a;
        this.log = log;
        this.conn = conn;
        this.retry = retry;
        setClipChildren(false);

        topStack = new LinearLayout(a);
        topStack.setOrientation(LinearLayout.VERTICAL);
        bannerSlot = new FrameLayout(a);
        toastSlot = new FrameLayout(a);
        topStack.addView(bannerSlot);
        topStack.addView(toastSlot);
        LayoutParams tp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP);
        addView(topStack, tp);

        chip = new LinearLayout(a);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        int ph = Ui.dp(a, 12);
        chip.setPadding(ph, 0, ph, 0);
        chip.setMinimumHeight(Ui.dp(a, 44));
        chip.setBackground(Ui.ripple(Ui.round(0xEE0C0B10, Ui.dpf(a, 22), Ui.alpha(0xFFFFFFFF, 0.18f), Ui.dpf(a, 1)),
                Ui.alpha(Ui.GOLD, 0.3f)));
        chip.setElevation(Ui.dpf(a, 6));
        chip.setClickable(true);
        chip.setContentDescription(a.getString(R.string.wire_log));
        chipDot = new View(a);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(Ui.NEUTRAL);
        chipDot.setBackground(dot);
        chip.addView(chipDot, new LinearLayout.LayoutParams(Ui.dp(a, 7), Ui.dp(a, 7)));
        TextView label = Ui.label(a, 12, Ui.GOLD, Fonts.monoMedium(), 0);
        label.setText(R.string.wire);
        label.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dp(a, 8);
        chip.addView(label, lp);
        chipBadge = Ui.label(a, 10, 0xFFFFFFFF, Fonts.sans(), 700);
        chipBadge.setGravity(Gravity.CENTER);
        chipBadge.setMinWidth(Ui.dp(a, 18));
        chipBadge.setPadding(Ui.dp(a, 4), 0, Ui.dp(a, 4), 0);
        chipBadge.setBackground(Ui.round(Ui.ERR, Ui.dpf(a, 9), 0, 0));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, Ui.dp(a, 18));
        bp.leftMargin = Ui.dp(a, 8);
        chip.addView(chipBadge, bp);
        chip.setOnClickListener(v -> openSheet());
        LayoutParams cp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        addView(chip, cp);

        sheet = new WireSheet(a, log, this::accent, open -> {
            if (backCallback != null) backCallback.setEnabled(open);
            chip.setVisibility(open || !wireVisible ? GONE : VISIBLE);
            if (!open) refreshChip();
        });
        addView(sheet, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        ViewCompat.setOnApplyWindowInsetsListener(this, (v, insets) -> {
            bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            topStack.setPadding(Ui.dp(a, 16) + bars.left, bars.top + Ui.dp(a, 10), Ui.dp(a, 16) + bars.right, 0);
            sheet.setInsets(bars);
            placeChip();
            return insets;
        });
    }

    private int accent() {
        return activity instanceof Host ? ((Host) activity).wireAccent() : Ui.GOLD;
    }

    private void placeChip() {
        View anchor = activity instanceof Host ? ((Host) activity).wireAnchor() : null;
        int bottom = bars.bottom + Ui.dp(getContext(), 14);
        if (anchor != null && anchor.getVisibility() == VISIBLE && anchor.getHeight() > 0 && getHeight() > 0) {
            int[] a = new int[2], me = new int[2];
            anchor.getLocationInWindow(a);
            getLocationInWindow(me);
            int anchorTop = a[1] - me[1];
            bottom = Math.max(bottom, getHeight() - anchorTop + Ui.dp(getContext(), 10));
        }
        LayoutParams lp = (LayoutParams) chip.getLayoutParams();
        int left = bars.left + Ui.dp(getContext(), 14);
        if (lp.bottomMargin != bottom || lp.leftMargin != left) {
            lp.bottomMargin = bottom;
            lp.leftMargin = left;
            chip.setLayoutParams(lp);
        }
    }

    /** Called on every onStart: the Settings toggle may have changed. */
    public void setWireVisible(boolean visible) {
        wireVisible = visible;
        chip.setVisibility(visible && !sheet.isOpen() ? VISIBLE : GONE);
        if (!visible) sheet.close();
    }

    public void openSheet() {
        sheet.open();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        log.addListener(this);
        conn.addListener(this);
        getViewTreeObserver().addOnGlobalLayoutListener(follow);  // keep the chip above its anchor
        refreshChip();
        onState(conn.state());
    }

    @Override
    protected void onDetachedFromWindow() {
        log.removeListener(this);
        conn.removeListener(this);
        getViewTreeObserver().removeOnGlobalLayoutListener(follow);
        removeCallbacks(bannerTick);
        super.onDetachedFromWindow();
    }

    @Override
    public void onWireLogChanged() {
        if (sheet.isOpen()) {
            log.markErrorsSeen();
            sheet.refresh();
        }
        refreshChip();
    }

    private void refreshChip() {
        int n = log.unseenErrors();
        chipBadge.setVisibility(n > 0 ? VISIBLE : GONE);
        chipBadge.setText(n > 99 ? "99+" : String.valueOf(n));
    }

    // ---------------------------------------------------------------- connection banner

    @Override
    public void onState(Connection.State s) {
        int color;
        switch (s.status) {
            case ONLINE: color = Ui.OK; break;
            case CONNECTING: color = Ui.WARN; break;
            case IDLE: color = Ui.NEUTRAL; break;
            default: color = Ui.ERR;
        }
        ((GradientDrawable) chipDot.getBackground()).setColor(color);
        if (s.status == Connection.Status.OFFLINE || s.status == Connection.Status.BUSY) wasOffline = true;
        if (s.status == Connection.Status.ONLINE || s.status == Connection.Status.IDLE) wasOffline = false;
        shownState = s;
        stateAt = SystemClock.elapsedRealtime();
        updateBanner();
    }

    private long stateAt;

    /**
     * The offline bar: one slim line with Retry and Change server, pushing the screen down rather than
     * covering it. The full reason goes to the wire log; Settings shows its own status, so no bar there.
     */
    private void updateBanner() {
        removeCallbacks(bannerTick);
        Connection.State s = shownState;
        boolean allowed = !(activity instanceof Host) || ((Host) activity).showConnectionBanner();
        boolean show = allowed && s != null && wasOffline && s.status != Connection.Status.ONLINE;
        if (!show) {
            if (banner != null) {
                bannerSlot.removeAllViews();
                banner = null;
                setBannerSpace(0);
            }
            return;
        }
        Context c = getContext();
        if (banner == null) buildBanner(c);
        String where = s.host + ":" + s.port;
        if (s.status == Connection.Status.BUSY) {
            bannerTitle.setText(R.string.msg_busy);
            bannerSub.setText(c.getString(R.string.banner_busy_sub, where));
            bannerRetry.setText(R.string.try_again);
        } else {
            long left = s.status == Connection.Status.OFFLINE
                    ? s.retryInMs - (SystemClock.elapsedRealtime() - stateAt) : 0;
            bannerTitle.setText(R.string.msg_conn_lost);
            bannerSub.setText(left > 0
                    ? c.getString(R.string.banner_retry_in, where, (int) Math.ceil(left / 1000.0))
                    : c.getString(R.string.banner_trying, where));
            bannerRetry.setText(R.string.act_retry);
            if (left > 0) postDelayed(bannerTick, 500);
        }
        bannerChange.setVisibility(activity instanceof edu.boun.cinema.app.SettingsActivity ? GONE : VISIBLE);
    }

    private void buildBanner(Context c) {
        LinearLayout bar = new LinearLayout(c);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(c, 14), Ui.dp(c, 6), Ui.dp(c, 6), Ui.dp(c, 6));
        bar.setBackground(Ui.round(0xF21C1216, Ui.dpf(c, 16), Ui.alpha(Ui.ERR, 0.55f), Ui.dpf(c, 1)));
        bar.setElevation(Ui.dpf(c, 8));

        View dot = new View(c);
        dot.setBackground(Ui.round(Ui.ERR, Ui.dpf(c, 4), 0, 0));
        bar.addView(dot, new LinearLayout.LayoutParams(Ui.dp(c, 8), Ui.dp(c, 8)));

        LinearLayout text = new LinearLayout(c);
        text.setOrientation(LinearLayout.VERTICAL);
        bannerTitle = Ui.label(c, 13, 0xFFF3F1EC, Fonts.sans(), 700);
        bannerTitle.setSingleLine(true);
        bannerSub = Ui.label(c, 11, Ui.alpha(0xFFF3F1EC, 0.66f), Fonts.mono(), 0);
        bannerSub.setSingleLine(true);
        bannerSub.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        text.addView(bannerTitle);
        text.addView(bannerSub);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
        tl.leftMargin = Ui.dp(c, 10);
        bar.addView(text, tl);

        bannerRetry = bannerButton(c);
        bannerRetry.setOnClickListener(v -> retry.retryNow());
        bar.addView(bannerRetry);
        bannerChange = bannerButton(c);
        bannerChange.setText(R.string.act_change_server);
        bannerChange.setOnClickListener(v -> activity.startActivity(
                new android.content.Intent(activity, edu.boun.cinema.app.SettingsActivity.class)));
        bar.addView(bannerChange);

        banner = bar;
        bannerSlot.addView(bar, new FrameLayout.LayoutParams(-1, -2));
        bar.post(() -> {
            if (banner == bar) setBannerSpace(bar.getHeight() + Ui.dp(c, 16));
        });
    }

    private TextView bannerButton(Context c) {
        TextView b = Ui.label(c, 13, Ui.GOLD, Fonts.sans(), 700);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Ui.dp(c, 44));
        b.setMinWidth(Ui.dp(c, 44));
        b.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 10), 0);
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    private void setBannerSpace(int px) {
        if (bannerSpace == px) return;
        bannerSpace = px;
        if (screenRoot != null) ViewCompat.requestApplyInsets(screenRoot);
    }

    // ---------------------------------------------------------------- message cards

    /** Shows a message card at the top (replacing the previous one). */
    public void show(Message m) {
        View v = card(m, true);
        toastSlot.removeAllViews();
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = banner != null ? Ui.dp(getContext(), 8) : 0;
        toastSlot.addView(v, lp);
        if (Ui.animationsOn()) {  // cb-toast: slide down and fade in
            v.setTranslationY(-Ui.dpf(getContext(), 16));
            v.setAlpha(0.3f);
            v.animate().translationY(0).alpha(1).setDuration(300).start();
        }
        long d = m.durationMs > 0 ? m.durationMs : 4000;
        v.postDelayed(() -> dismiss(v), m.action != null ? Math.max(d, 6000) : d);
    }

    private void dismiss(View v) {
        if (v.getParent() != toastSlot) return;
        if (Ui.animationsOn()) {
            v.animate().alpha(0).translationY(-Ui.dpf(getContext(), 10)).setDuration(200)
                    .withEndAction(() -> toastSlot.removeView(v)).start();
        } else {
            toastSlot.removeView(v);
        }
    }

    private View card(Message m, boolean dismissOnTap) {
        Context c = getContext();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(c, 14);
        box.setPadding(Ui.dp(c, 16), p + Ui.dp(c, 2), Ui.dp(c, 16), p);
        GradientDrawable bg = Ui.round(0xFFF3F1EC, Ui.dpf(c, 14), 0, 0);
        GradientDrawable stripe = Ui.round(m.stripe, Ui.dpf(c, 14), 0, 0);
        LayerDrawable ld = new LayerDrawable(new android.graphics.drawable.Drawable[] {stripe, bg});
        ld.setLayerInset(1, 0, Ui.dp(c, 4), 0, 0);
        // The stripe peeks out above the card body (inset box-shadow 0 4px in the mockup).
        box.setBackground(ld);
        box.setElevation(Ui.dpf(c, 12));

        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(c);
        icon.setImageResource(R.drawable.ic_alert);
        row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(c, 18), Ui.dp(c, 18)));
        TextView title = Ui.label(c, 15, 0xFF16131C, Fonts.sans(), 700);
        title.setText(m.title);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
        tl.leftMargin = Ui.dp(c, 10);
        row.addView(title, tl);
        box.addView(row);

        if (!m.body.isEmpty()) {
            TextView body = Ui.label(c, 13, 0xFF3A3644, Fonts.sans(), 400);
            body.setText(m.body);
            body.setLineSpacing(0, 1.2f);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
            bl.topMargin = Ui.dp(c, 6);
            box.addView(body, bl);
        }
        if (!m.code.isEmpty()) {
            TextView code = Ui.label(c, 11, 0xFF5C5866, Fonts.mono(), 0);
            code.setText(m.code);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
            cl.topMargin = Ui.dp(c, 6);
            box.addView(code, cl);
        }
        if (m.action != null && m.onAction != null) {
            TextView act = Ui.label(c, 13, 0xFF16131C, Fonts.sans(), 700);
            act.setText(m.action);
            act.setPaintFlags(act.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            act.setGravity(Gravity.CENTER_VERTICAL);
            act.setMinHeight(Ui.dp(c, 44));
            act.setOnClickListener(v -> {
                m.onAction.run();
                if (dismissOnTap) dismiss(box);
            });
            box.addView(act, new LinearLayout.LayoutParams(-2, -2));
        }
        if (dismissOnTap) box.setOnClickListener(v -> dismiss(box));
        return box;
    }
}
