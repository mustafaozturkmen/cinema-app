package edu.boun.cinema.app.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import edu.boun.cinema.app.R;
import edu.boun.cinema.app.net.WireLog;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;

/** Bottom sheet listing wire-log entries, newest first, colour-coded, with filters. */
final class WireSheet extends FrameLayout {

    interface OpenListener {
        void onOpenChanged(boolean open);
    }

    private enum Filter { ALL, ERRORS, EVENTS }

    private final WireLog log;
    private final IntSupplier accent;
    private final OpenListener openListener;
    private final View scrim;
    private final LinearLayout panel;
    private final TextView count, empty;
    private final ListView list;
    private final TextView[] chips = new TextView[3];
    private final Adapter adapter = new Adapter();
    private Filter filter = Filter.ALL;
    private boolean open;

    WireSheet(Context c, WireLog log, IntSupplier accent, OpenListener l) {
        super(c);
        this.log = log;
        this.accent = accent;
        this.openListener = l;
        setVisibility(GONE);

        scrim = new View(c);
        scrim.setBackgroundColor(0x8C000000);
        scrim.setOnClickListener(v -> close());
        addView(scrim, new LayoutParams(-1, -1));

        panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.GROUND);
        float r = Ui.dpf(c, 22);
        bg.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
        bg.setStroke(Ui.dp(c, 1), Ui.alpha(0xFFFFFFFF, 0.12f));
        panel.setBackground(bg);
        panel.setElevation(Ui.dpf(c, 16));
        int pad = Ui.dp(c, 16);
        panel.setPadding(pad, Ui.dp(c, 10), pad, 0);

        View handle = new View(c);
        handle.setBackground(Ui.round(Ui.alpha(0xFFFFFFFF, 0.22f), Ui.dpf(c, 2), 0, 0));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.bottomMargin = Ui.dp(c, 8);
        panel.addView(handle, hp);

        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.label(c, 22, Ui.GOLD, Fonts.anton(), 0);
        title.setText(R.string.wire_log);
        title.setLetterSpacing(0.04f);
        header.addView(title);
        count = Ui.label(c, 11, Ui.text(0.5f), Fonts.mono(), 0);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
        cp.leftMargin = Ui.dp(c, 10);
        header.addView(count, cp);
        TextView clear = Ui.pill(c, c.getString(R.string.clear), 13, Ui.TEXT,
                Ui.ripple(Ui.round(0, Ui.dpf(c, 12), Ui.alpha(0xFFFFFFFF, 0.22f), Ui.dpf(c, 1.5f)), 0x33FFFFFF));
        clear.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 14), 0);
        clear.setOnClickListener(v -> {
            log.clear();
            refresh();
        });
        header.addView(clear, new LinearLayout.LayoutParams(-2, Ui.dp(c, 44)));
        ImageView x = new ImageView(c);
        x.setImageResource(R.drawable.ic_close);
        x.setScaleType(ImageView.ScaleType.CENTER);
        x.setContentDescription(c.getString(R.string.close));
        x.setBackground(Ui.ripple(Ui.round(Ui.alpha(0xFFFFFFFF, 0.07f), Ui.dpf(c, 14), 0, 0), 0x33FFFFFF));
        x.setOnClickListener(v -> close());
        LinearLayout.LayoutParams xp = new LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44));
        xp.leftMargin = Ui.dp(c, 8);
        header.addView(x, xp);
        panel.addView(header);

        LinearLayout filters = new LinearLayout(c);
        int[] names = {R.string.filter_all, R.string.filter_errors, R.string.filter_events};
        for (int i = 0; i < 3; i++) {
            TextView chip = Ui.pill(c, c.getString(names[i]), 13, Ui.TEXT, null);
            chip.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 14), 0);
            int idx = i;
            chip.setOnClickListener(v -> {
                filter = Filter.values()[idx];
                styleChips();
                refresh();
            });
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-2, Ui.dp(c, 36));
            fp.rightMargin = Ui.dp(c, 8);
            fp.topMargin = Ui.dp(c, 6);
            fp.bottomMargin = Ui.dp(c, 8);
            filters.addView(chip, fp);
            chips[i] = chip;
        }
        panel.addView(filters);
        styleChips();

        FrameLayout listBox = new FrameLayout(c);
        list = new ListView(c);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setClipToPadding(false);
        listBox.addView(list, new LayoutParams(-1, -1));
        empty = Ui.label(c, 13, Ui.text(0.5f), Fonts.sans(), 400);
        empty.setText(R.string.wire_empty);
        empty.setGravity(Gravity.CENTER);
        listBox.addView(empty, new LayoutParams(-1, -1));
        panel.addView(listBox, new LinearLayout.LayoutParams(-1, 0, 1));

        LayoutParams pp = new LayoutParams(-1, -1, Gravity.BOTTOM);
        addView(panel, pp);
    }

    void setInsets(Insets bars) {
        list.setPadding(0, 0, 0, bars.bottom + Ui.dp(getContext(), 8));
        LayoutParams pp = (LayoutParams) panel.getLayoutParams();
        pp.topMargin = bars.top + Ui.dp(getContext(), 48);
        pp.leftMargin = bars.left;
        pp.rightMargin = bars.right;
        panel.setLayoutParams(pp);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        // About 72% of the screen in portrait, nearly full in landscape.
        LayoutParams pp = (LayoutParams) panel.getLayoutParams();
        int want = w < h ? Math.round(h * 0.72f) : h - pp.topMargin;
        if (pp.height != want) {
            pp.height = want;
            post(() -> panel.setLayoutParams(pp));
        }
    }

    private void styleChips() {
        Context c = getContext();
        for (int i = 0; i < 3; i++) {
            boolean on = filter.ordinal() == i;
            chips[i].setBackground(Ui.ripple(Ui.round(on ? Ui.GOLD : Ui.alpha(0xFFFFFFFF, 0.07f),
                    Ui.dpf(c, 18), 0, 0), 0x33FFFFFF));
            chips[i].setTextColor(on ? Ui.GOLD_INK : Ui.text(0.8f));
        }
    }

    boolean isOpen() { return open; }

    void open() {
        if (open) return;
        open = true;
        log.markErrorsSeen();
        refresh();
        setVisibility(VISIBLE);
        if (Ui.animationsOn()) {  // cb-sheet: slide up
            panel.setTranslationY(Ui.dpf(getContext(), 40));
            panel.animate().translationY(0).setDuration(300).setInterpolator(Ui.EASE_OUT).start();
            scrim.setAlpha(0);
            scrim.animate().alpha(1).setDuration(200).start();
        }
        openListener.onOpenChanged(true);
    }

    void close() {
        if (!open) return;
        open = false;
        setVisibility(GONE);
        openListener.onOpenChanged(false);
    }

    void refresh() {
        List<WireLog.Entry> all = log.snapshot();
        List<WireLog.Entry> shown = new ArrayList<>();
        for (WireLog.Entry e : all) {
            if (filter == Filter.ERRORS && !e.error) continue;
            if (filter == Filter.EVENTS && e.kind != WireLog.Kind.EVENT) continue;
            shown.add(e);
        }
        adapter.items = shown;
        adapter.notifyDataSetChanged();
        count.setText(getContext().getString(R.string.wire_count, all.size()));
        empty.setVisibility(shown.isEmpty() ? VISIBLE : GONE);
    }

    private int colorOf(WireLog.Entry e) {
        switch (e.kind) {
            case SENT: return 0xFF9A96A6;
            case OK: return Ui.OK;
            case ERR:
            case LOCAL: return Ui.ERR;
            case EVENT: return e.error ? Ui.WARN : accent.getAsInt();
            default: return e.error ? 0xFFFF9A5C : Ui.WARN;  // connection = amber
        }
    }

    private final class Adapter extends BaseAdapter {
        List<WireLog.Entry> items = new ArrayList<>();

        @Override
        public int getCount() { return items.size(); }

        @Override
        public Object getItem(int i) { return items.get(i); }

        @Override
        public long getItemId(int i) { return items.get(i).id; }

        @Override
        public boolean hasStableIds() { return true; }

        @Override
        public View getView(int i, View convert, ViewGroup parent) {
            Context c = parent.getContext();
            Row row = convert instanceof Row ? (Row) convert : new Row(c);
            WireLog.Entry e = items.get(i);
            row.time.setText(Ui.clock(e.timeMs));
            row.text.setText(e.text);
            row.text.setTextColor(colorOf(e));
            row.bar.setBackgroundColor(colorOf(e));
            return row;
        }
    }

    private static final class Row extends LinearLayout {
        final TextView time, text;
        final View bar;

        Row(Context c) {
            super(c);
            setOrientation(HORIZONTAL);
            setPadding(0, Ui.dp(c, 5), 0, Ui.dp(c, 5));
            bar = new View(c);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(Ui.dp(c, 2), -1);
            bp.rightMargin = Ui.dp(c, 8);
            addView(bar, bp);
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            time = Ui.label(c, 10.5f, Ui.text(0.45f), Fonts.mono(), 0);
            text = Ui.label(c, 12, Ui.TEXT, Fonts.mono(), 0);
            text.setLineSpacing(0, 1.15f);
            col.addView(time);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
            tp.topMargin = Ui.dp(c, 2);
            col.addView(text, tp);
            addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        }
    }
}
