package edu.boun.cinema.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import edu.boun.cinema.app.net.Protocol;
import edu.boun.cinema.app.net.SeatPlan;
import edu.boun.cinema.app.net.ShowtimeState;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * The live seat map, drawn from the plan string: rows curve toward the screen and each seat is
 * rotated a little (geometry from Main.dc.html). Reads a ShowtimeState on the UI thread.
 */
public final class SeatMapView extends View {

    public interface OnSeatTap {
        void onSeatTap(String id);
    }

    // Mockup geometry, in CSS px ("base units"): 26 px per column, 32 px per row, curve 0.45·dx².
    private static final float COL = 26, ROW = 32, LEFT = 18, TOP = 24, SEAT_W = 22, SEAT_H = 20,
            CURVE = 0.45f, TILT = 2.4f;
    private static final long POP_MS = 350, FLASH_MS = 800, PULSE_MS = 1400, RING_MS = 1600;

    private final SeatPainter painter = new SeatPainter(SEAT_W, SEAT_H, 7, 4, 3, 1.5f, 2f);
    private final Paint letters = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Map<String, Long> pops = new HashMap<>(), flashes = new HashMap<>();
    private final Set<String> lastSelected = new HashSet<>();
    private final ScaleGestureDetector scaler;
    private final GestureDetector gestures;

    private ShowtimeState state;
    private MovieTheme theme = MovieTheme.MARQUEE;
    private OnSeatTap onTap;
    private float scale = 1, offX, offY, zoom = 1, panX, panY;
    private SeatPlan laidOutFor;

    public SeatMapView(Context c) {
        this(c, null);
    }

    public SeatMapView(Context c, AttributeSet attrs) {
        super(c, attrs);
        letters.setTypeface(Fonts.mono());
        letters.setTextSize(10);
        letters.setColor(Ui.text(0.45f));
        letters.setTextAlign(Paint.Align.CENTER);
        scaler = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoomBy(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                String id = hit(e.getX(), e.getY());
                if (id != null && onTap != null) {
                    performClick();
                    onTap.onSeatTap(id);
                }
                return id != null;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                zoomBy(zoom > 1.2f ? 1f / zoom : 2f / zoom, e.getX(), e.getY());
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (zoom <= 1.01f) return false;
                panX -= dx;
                panY -= dy;
                clampPan();
                invalidate();
                return true;
            }
        });
    }

    public void setTheme(MovieTheme t) {
        theme = t;
        invalidate();
    }

    public void setOnSeatTap(OnSeatTap l) {
        onTap = l;
    }

    public void setState(ShowtimeState s) {
        state = s;
        requestLayout();
        refresh();
    }

    /** Redraw after the state changed; newly selected seats pop. */
    public void refresh() {
        if (state != null && state.hasSnapshot()) {
            long now = SystemClock.uptimeMillis();
            Set<String> sel = new HashSet<>(state.selection());
            for (String id : sel) if (!lastSelected.contains(id)) pops.put(id, now);
            lastSelected.clear();
            lastSelected.addAll(sel);
        }
        invalidate();
    }

    /** Seats booked live by someone else flash once. */
    public void flash(Iterable<String> ids) {
        long now = SystemClock.uptimeMillis();
        for (String id : ids) flashes.put(id, now);
        invalidate();
    }

    private float baseW() {
        SeatPlan p = plan();
        return p == null ? 374 : LEFT * 2 + p.cols * COL;
    }

    private float baseH() {
        SeatPlan p = plan();
        return p == null ? 290 : TOP + p.rows * ROW + 10;
    }

    private SeatPlan plan() {
        return state == null || !state.hasSnapshot() ? null : state.plan();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int hMode = MeasureSpec.getMode(hSpec), hSize = MeasureSpec.getSize(hSpec);
        int want = Math.round(w * baseH() / baseW());
        int h = hMode == MeasureSpec.EXACTLY ? hSize : hMode == MeasureSpec.AT_MOST ? Math.min(want, hSize) : want;
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        layoutScale();
    }

    private void layoutScale() {
        float w = getWidth() - getPaddingLeft() - getPaddingRight();
        float h = getHeight() - getPaddingTop() - getPaddingBottom();
        if (w <= 0 || h <= 0) return;
        scale = Math.min(w / baseW(), h / baseH());
        offX = getPaddingLeft() + (w - baseW() * scale) / 2;
        offY = getPaddingTop() + (h - baseH() * scale) / 2;
        clampPan();
    }

    private void zoomBy(float f, float fx, float fy) {
        float nz = Math.max(1f, Math.min(3f, zoom * f));
        float k = nz / zoom;
        panX = fx - offX - (fx - offX - panX) * k;
        panY = fy - offY - (fy - offY - panY) * k;
        zoom = nz;
        clampPan();
        invalidate();
    }

    private void clampPan() {
        float cw = baseW() * scale, ch = baseH() * scale;
        panX = Math.max(cw * (1 - zoom), Math.min(0, panX));
        panY = Math.max(ch * (1 - zoom), Math.min(0, panY));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaler.onTouchEvent(e);
        boolean g = gestures.onTouchEvent(e);
        if (zoom > 1.01f || scaler.isInProgress()) getParent().requestDisallowInterceptTouchEvent(true);
        return g || scaler.isInProgress() || super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        return super.performClick();  // accessibility: taps go through performClick
    }

    private static float seatX(int col) {
        return LEFT + col * COL + 2 + SEAT_W / 2;
    }

    private static float seatY(int row, float dx) {
        return TOP + row * ROW - CURVE * dx * dx + SEAT_H / 2;
    }

    /** The nearest seat within about one cell of the touch (the targets grow with zoom). */
    private String hit(float x, float y) {
        SeatPlan p = plan();
        if (p == null) return null;
        float k = scale * zoom;
        float bx = (x - offX - panX) / k, by = (y - offY - panY) / k;
        double c = p.centreCol(), best = 15 * 15;
        String id = null;
        for (int i = 0; i < p.size; i++) {
            float dx = (float) (p.col(i) - c);
            float sx = seatX(p.col(i)), sy = seatY(p.row(i), dx);
            double d = (bx - sx) * (bx - sx) + (by - sy) * (by - sy);
            if (d < best) {
                best = d;
                id = p.id(i);
            }
        }
        return id;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        SeatPlan p = plan();
        if (p == null) return;
        if (laidOutFor != p) {  // a new plan arrived after the last layout
            laidOutFor = p;
            layoutScale();
        }
        boolean anim = Ui.animationsOn();
        long now = SystemClock.uptimeMillis();
        boolean again = false;
        canvas.save();
        canvas.translate(offX + panX, offY + panY);
        canvas.scale(scale * zoom, scale * zoom);
        double c = p.centreCol();

        for (int r = 0; r < p.rows; r++) {
            int first = p.firstColOfRow(r), last = p.lastColOfRow(r);
            if (first < 0) continue;
            String letter = SeatPlan.rowLetter(r);
            float fdx = (float) (first - c), ldx = (float) (last - c);
            canvas.drawText(letter, LEFT + first * COL - 14 + 6, TOP + 3 + r * ROW - CURVE * fdx * fdx + 9, letters);
            canvas.drawText(letter, LEFT + last * COL + 28 + 6, TOP + 3 + r * ROW - CURVE * ldx * ldx + 9, letters);
        }

        float pulse = anim ? (float) (0.75 + 0.25 * Math.cos(2 * Math.PI * (now % PULSE_MS) / PULSE_MS)) : 1f;
        float ring = anim ? (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * (now % RING_MS) / RING_MS)) : 0f;
        for (int i = 0; i < p.size; i++) {
            String id = p.id(i);
            char st = state.state(i);
            SeatPainter.Look look;
            if (st == Protocol.BOOKED_BY_ME) look = SeatPainter.Look.MINE_BOOKED;
            else if (st == Protocol.HELD_BY_ME) look = SeatPainter.Look.MINE;
            else if (st == Protocol.BOOKED) look = SeatPainter.Look.BOOKED;
            else if (st == Protocol.HELD) look = SeatPainter.Look.HELD;
            else if (state.isSelected(id)) look = SeatPainter.Look.SELECTED;
            else look = SeatPainter.Look.FREE;

            float s = 1, flash = 0, alpha = 1, glow = 0;
            if (look == SeatPainter.Look.SELECTED) {
                Long t0 = pops.get(id);
                if (t0 != null && anim && now - t0 < POP_MS) {  // cb-pop: 1 → 1.3 → 1
                    float t = (now - t0) / (float) POP_MS;
                    s = t < 0.45f ? 1 + 0.3f * (t / 0.45f) : 1 + 0.3f * (1 - (t - 0.45f) / 0.55f);
                    again = true;
                }
            } else if (look == SeatPainter.Look.BOOKED) {
                Long t0 = flashes.get(id);
                if (t0 != null && anim && now - t0 < FLASH_MS) {  // cb-flash: scale 1.4, brightness 2.2
                    float t = 1 - (float) Math.pow(1 - (now - t0) / (float) FLASH_MS, 2);
                    s = 1.4f - 0.4f * t;
                    flash = 1 - t;
                    again = true;
                }
            } else if (look == SeatPainter.Look.HELD) {
                alpha = pulse;
                again |= anim;
            } else if (look == SeatPainter.Look.MINE) {
                glow = ring;
                again |= anim;
            }
            float dx = (float) (p.col(i) - c);
            canvas.save();
            canvas.translate(seatX(p.col(i)), seatY(p.row(i), dx));
            canvas.rotate(-dx * TILT);
            if (s != 1) canvas.scale(s, s);
            painter.draw(canvas, look, theme.accent, theme.ink, theme.ground, alpha, glow, flash);
            canvas.restore();
        }
        canvas.restore();
        prune(pops, now, POP_MS);
        prune(flashes, now, FLASH_MS);
        if (again) postInvalidateOnAnimation();
    }

    private static void prune(Map<String, Long> m, long now, long ms) {
        for (Iterator<Long> it = m.values().iterator(); it.hasNext(); ) if (now - it.next() > ms) it.remove();
    }
}
