package com.pocketnt.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;

import java.io.File;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Start, as an app of Android: the programs of Windows, with those pinned there first. A tap opens one in an Android
 * window, and starts Windows for it if need be, without the desktop; a long press puts it on the home screen.
 *
 * In phone mode it is what the app opens with, like the home screen of a phone: all programs as large icons, and below
 * them those that are open. A long press has a menu then. Windows goes on while it is there.
 */
public final class AppsActivity extends Activity {
    private static final int CELL = 84, WIDEST = 640;
    private static final String PHONE = "phone mode", PINNED = "phone pinned";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<WindowsApps.App> all = new ArrayList<>();
    /** What the list shows: the title of a part (Integer), a letter (String), some pinned ones (List), or a program. */
    private final List<Object> rows = new ArrayList<>();
    private EditText search;
    private ListView list;
    private LinearLayout nothing;
    private View power;
    private int back, card, line, ink, faint;  // colours
    private int columns = 4;
    private long read = -1;  // which list is shown: when its file was written
    private boolean reading;
    private boolean phone;
    private LinearLayout open;  // the programs that are open
    private String opened = "";  // what it shows

    static boolean phoneMode(Context ctx) {
        return prefs(ctx).getBoolean(PHONE, false);
    }

    static void setPhoneMode(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(PHONE, on).apply();
    }

    static Intent home(Context ctx) {
        return new Intent(Intent.ACTION_MAIN, null, ctx, AppsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("app", Context.MODE_PRIVATE);
    }

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Older.themed(base));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Session.get(this).kernel.installed()) {  // the setup is there
            toDesktop();
            finish();
            return;
        }
        phone = phoneMode(this);
        if (phone) Session.get(this).attach(this);
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBackPressed);
        }
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        back = dark ? 0xFF202020 : 0xFFF3F3F3;
        card = dark ? 0xFF2D2D2D : 0xFFFFFFFF;
        line = dark ? 0xFF424242 : 0xFFDADADA;
        ink = dark ? 0xFFF2F2F2 : 0xFF1B1B1B;
        faint = dark ? 0xFFA0A0A0 : 0xFF5F5F5F;
        Older.wholeScreen(getWindow());

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFocusableInTouchMode(true);  // instead of the search: the keyboard would come

        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(14), 0, dp(14), 0);
        box.setBackground(round(card, 20, line));
        box.addView(symbol(R.drawable.ic_search, faint), new LinearLayout.LayoutParams(dp(18), dp(18)));
        search = new EditText(this);
        search.setHint(R.string.apps_search);
        search.setTextColor(ink);
        search.setHintTextColor(faint);
        search.setTextSize(14);
        search.setBackground(null);
        search.setSingleLine();
        search.setPaddingRelative(dp(10), 0, 0, 0);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                fill();
                list.setSelection(0);
            }
        });
        box.addView(search, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(40));
        bp.setMargins(dp(20), dp(20), dp(20), dp(8));
        page.addView(box, bp);

        FrameLayout middle = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(0));
        list.setPadding(dp(12), 0, dp(12), dp(12));
        list.setClipToPadding(false);
        list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        list.setAdapter(programs);
        list.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int fit = Math.max(3, Math.min(7, (r - l - dp(24)) / dp(CELL)));
            if (fit == columns) return;
            columns = fit;
            main.post(this::fill);
        });
        middle.addView(list, new FrameLayout.LayoutParams(-1, -1));
        nothing = new LinearLayout(this);
        nothing.setOrientation(LinearLayout.VERTICAL);
        nothing.setGravity(Gravity.CENTER);
        nothing.setPadding(dp(24), dp(24), dp(24), dp(24));
        TextView why = text(15, ink);
        why.setText(R.string.apps_none);
        why.setGravity(Gravity.CENTER);
        nothing.addView(why);
        Button open = new Button(this);
        open.setText(R.string.ready_open);
        open.setOnClickListener(v -> toDesktop());
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(-2, -2);
        op.topMargin = dp(16);
        nothing.addView(open, op);
        nothing.setVisibility(View.GONE);
        middle.addView(nothing, new FrameLayout.LayoutParams(-1, -1));
        page.addView(middle, new LinearLayout.LayoutParams(-1, 0, 1));

        if (phone) page.addView(openPrograms(), new LinearLayout.LayoutParams(-1, -2));
        View edge = new View(this);
        edge.setBackgroundColor(line);
        page.addView(edge, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2)));
        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setPadding(dp(20), dp(6), dp(20), dp(6));
        LinearLayout desktop = new LinearLayout(this);
        desktop.setGravity(Gravity.CENTER_VERTICAL);
        desktop.setPadding(dp(12), 0, dp(12), 0);
        desktop.setBackground(touched());
        desktop.addView(symbol(R.drawable.ic_desktop, ink), new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView to = text(13, ink);
        to.setText(R.string.apps_desktop);
        to.setPaddingRelative(dp(10), 0, 0, 0);
        desktop.addView(to);
        desktop.setOnClickListener(v -> toDesktop());
        foot.addView(desktop, new LinearLayout.LayoutParams(-2, dp(44)));
        foot.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        ImageView off = symbol(R.drawable.ic_power, ink);
        off.setPadding(dp(12), dp(12), dp(12), dp(12));
        off.setBackground(touched());
        off.setContentDescription(getString(R.string.turn_off));
        off.setOnClickListener(v -> askToTurnOff());
        power = off;
        foot.addView(off, new LinearLayout.LayoutParams(dp(44), dp(44)));
        if (phone) foot.addView(moreButton(), new LinearLayout.LayoutParams(dp(44), dp(44)));
        page.addView(foot, new LinearLayout.LayoutParams(-1, -2));

        // On a wide screen it stays as narrow as Start is.
        FrameLayout whole = new FrameLayout(this);
        whole.setBackgroundColor(back);
        int width = getResources().getConfiguration().screenWidthDp > WIDEST ? dp(WIDEST) : -1;
        whole.addView(page, new FrameLayout.LayoutParams(width, -1, Gravity.CENTER_HORIZONTAL));
        whole.setOnApplyWindowInsetsListener((v, in) -> {
            Insets i = Older.covered(in);
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return Older.consumed(in);
        });
        setContentView(whole);
        Older.colourBars(getWindow(), dark);
        page.requestFocus();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (search == null) return;
        if (phone != phoneMode(this)) {  // changed on the desktop
            recreate();
            return;
        }
        Session.get(this).listPrograms();  // something may have been installed
        look.run();
    }

    @Override
    protected void onStop() {
        super.onStop();
        main.removeCallbacks(look);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        Session.get(this).detach(this);
    }

    /** As on a phone's home screen, which Back does not close. */
    @Override
    public void onBackPressed() {
        if (phone && search.length() > 0) search.setText("");
        else if (phone) moveTaskToBack(true);
        else finish();
    }

    /** Windows writes the list when it gets to it. */
    private final Runnable look = new Runnable() {
        @Override
        public void run() {
            main.postDelayed(this, 1000);
            power.setVisibility(Session.get(AppsActivity.this).running() ? View.VISIBLE : View.INVISIBLE);
            if (phone) showOpen();
            File f = WindowsApps.file(AppsActivity.this);
            long written = f.lastModified();  // 0 when there is none
            if (written == read || reading) return;
            reading = true;
            new Thread(() -> {
                List<WindowsApps.App> now = WindowsApps.read(f);
                main.post(() -> {
                    reading = false;
                    read = written;
                    all.clear();
                    all.addAll(now);
                    nothing.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
                    ((View) search.getParent()).setVisibility(all.isEmpty() ? View.INVISIBLE : View.VISIBLE);
                    fill();
                });
            }, "pocketnt-apps").start();
        }
    };

    // ---- The list ----

    private void fill() {
        String want = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        rows.clear();
        if (!want.isEmpty()) {
            for (WindowsApps.App a : all) {
                String file = a.target.substring(a.target.lastIndexOf('\\') + 1);
                if ((a.name + " " + file).toLowerCase(Locale.ROOT).contains(want)) rows.add(a);
            }
            programs.notifyDataSetChanged();
            return;
        }
        List<WindowsApps.App> pinned = pinned();
        if (!pinned.isEmpty()) rows.add(R.string.apps_pinned);
        addGrid(pinned);
        if (!all.isEmpty()) rows.add(R.string.apps_all);
        if (phone) {
            addGrid(all);
            programs.notifyDataSetChanged();
            return;
        }
        String last = "";
        for (WindowsApps.App a : all) {
            String letter = letter(a.name);
            if (!letter.equals(last)) rows.add(last = letter);
            rows.add(a);
        }
        programs.notifyDataSetChanged();
    }

    private void addGrid(List<WindowsApps.App> some) {
        for (int i = 0; i < some.size(); i += columns) rows.add(some.subList(i, Math.min(some.size(), i + columns)));
    }

    /** Those pinned in Windows' Start, until the user pins others here. */
    private List<WindowsApps.App> pinned() {
        List<WindowsApps.App> some = new ArrayList<>();
        String own = phone ? prefs(this).getString(PINNED, null) : null;
        if (own == null) {
            for (WindowsApps.App a : all) if (a.pinned > 0) some.add(a);
            some.sort(Comparator.comparingInt(a -> a.pinned));
            return some;
        }
        for (String path : own.split("\n")) for (WindowsApps.App a : all) if (a.path.equalsIgnoreCase(path)) some.add(a);
        return some;
    }

    private void pin(WindowsApps.App a, boolean on) {
        List<String> paths = new ArrayList<>();
        String own = prefs(this).getString(PINNED, null);
        // Also those whose program is not in the list now: it may come back.
        if (own != null) paths.addAll(Arrays.asList(own.split("\n")));
        else for (WindowsApps.App p : pinned()) paths.add(p.path);
        paths.removeIf(p -> p.isEmpty() || p.equalsIgnoreCase(a.path));
        if (on) paths.add(a.path);
        prefs(this).edit().putString(PINNED, String.join("\n", paths)).apply();
        fill();
    }

    /** What a program is listed under: a letter without its accent, or # for all that is not Latin. */
    private static String letter(String name) {
        String s = Normalizer.normalize(name.trim(), Normalizer.Form.NFD).toUpperCase(Locale.ROOT);
        return !s.isEmpty() && s.charAt(0) >= 'A' && s.charAt(0) <= 'Z' ? s.substring(0, 1) : "#";
    }

    private final BaseAdapter programs = new BaseAdapter() {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int at) {
            return rows.get(at);
        }

        @Override
        public long getItemId(int at) {
            return at;
        }

        @Override
        public boolean isEnabled(int at) {
            return false;  // the programs take the touches themselves: a row can have several
        }

        @Override
        public View getView(int at, View old, ViewGroup parent) {
            Object row = rows.get(at);
            if (row instanceof WindowsApps.App) return wide((WindowsApps.App) row);
            if (row instanceof List) {
                LinearLayout some = new LinearLayout(AppsActivity.this);
                for (Object a : (List<?>) row) some.addView(cell((WindowsApps.App) a), new LinearLayout.LayoutParams(0, -2, 1));
                for (int i = ((List<?>) row).size(); i < columns; i++) some.addView(new View(AppsActivity.this), new LinearLayout.LayoutParams(0, 1, 1));
                return some;
            }
            boolean part = row instanceof Integer;
            TextView t = text(part ? 15 : 13, ink);
            if (part) t.setText((Integer) row);
            else t.setText((String) row);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t.setPadding(dp(12), dp(part ? 16 : 10), dp(12), dp(6));
            return t;
        }
    };

    private View cell(WindowsApps.App a) {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setPadding(dp(2), dp(12), dp(2), dp(8));
        int size = dp(phone ? 48 : 36);
        v.addView(icon(a), new LinearLayout.LayoutParams(size, size));
        TextView t = text(12, ink);
        t.setText(a.name);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setLines(2);
        t.setPadding(0, dp(6), 0, 0);
        v.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return program(v, a);
    }

    private View wide(WindowsApps.App a) {
        LinearLayout v = new LinearLayout(this);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(dp(12), 0, dp(12), 0);
        v.setMinimumHeight(dp(48));
        v.addView(icon(a), new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView t = text(14, ink);
        t.setText(a.name);
        t.setSingleLine();
        t.setPadding(dp(14), 0, 0, 0);
        v.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        return program(v, a);
    }

    private View program(View v, WindowsApps.App a) {
        v.setBackground(touched());
        v.setOnClickListener(x -> startActivity(ProgramActivity.starter(this, a)));
        v.setOnLongClickListener(x -> {
            if (phone) {
                showMenu(v, a);
                return true;
            }
            ProgramActivity.pin(this, a.path, a.name, a.icon, ProgramActivity.starter(this, a));
            return true;
        });
        return v;
    }

    private void showMenu(View at, WindowsApps.App a) {
        boolean is = pinned().contains(a);
        PopupMenu m = new PopupMenu(this, at);
        m.getMenu().add(R.string.open_button).setOnMenuItemClickListener(i -> {
            startActivity(ProgramActivity.starter(this, a));
            return true;
        });
        m.getMenu().add(is ? R.string.apps_unpin : R.string.apps_pin).setOnMenuItemClickListener(i -> {
            pin(a, !is);
            return true;
        });
        m.getMenu().add(R.string.bar_shortcut).setOnMenuItemClickListener(i -> {
            ProgramActivity.pin(this, a.path, a.name, a.icon, ProgramActivity.starter(this, a));
            return true;
        });
        m.show();
    }

    private ImageView icon(WindowsApps.App a) {
        return icon(a.icon);
    }

    private ImageView icon(Bitmap picture) {
        ImageView i = new ImageView(this);
        if (picture != null) i.setImageBitmap(picture);
        else i.setImageResource(R.drawable.ic_launcher);
        return i;
    }

    // ---- The programs that are open ----

    private View openPrograms() {
        open = new LinearLayout(this);
        open.setPadding(dp(16), dp(8), dp(16), dp(8));
        HorizontalScrollView all = new HorizontalScrollView(this);
        all.setHorizontalScrollBarEnabled(false);
        all.setContentDescription(getString(R.string.apps_open));
        all.addView(open);
        all.setVisibility(View.GONE);
        return all;
    }

    private void showOpen() {
        List<Session.Window> now = Session.get(this).openWindows();
        StringBuilder s = new StringBuilder();
        for (Session.Window w : now) s.append(w.hwnd).append(w.icon != null).append(w.title).append('\n');
        if (s.toString().equals(opened)) return;
        opened = s.toString();
        open.removeAllViews();
        for (Session.Window w : now) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(44));
            p.setMarginEnd(dp(8));
            open.addView(chip(w), p);
        }
        ((View) open.getParent()).setVisibility(now.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private View chip(Session.Window w) {
        LinearLayout v = new LinearLayout(this);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(ink & 0xFFFFFF | 0x22000000), round(card, 12, line), null));
        v.setPaddingRelative(dp(10), 0, 0, 0);
        v.addView(icon(w.icon), new LinearLayout.LayoutParams(dp(24), dp(24)));
        String name = w.title.isEmpty() ? w.file() : w.title;
        TextView t = text(13, ink);
        t.setText(name);
        t.setSingleLine();
        t.setMaxWidth(dp(130));
        t.setPaddingRelative(dp(8), 0, 0, 0);
        v.addView(t);
        TextView x = text(18, faint);
        x.setText("\u00d7");
        x.setGravity(Gravity.CENTER);
        x.setBackground(touched());
        x.setContentDescription(getString(R.string.close) + ": " + name);
        x.setOnClickListener(b -> close(w));
        v.addView(x, new LinearLayout.LayoutParams(dp(44), -1));
        v.setOnClickListener(b -> Session.get(this).bringUp(this, w.hwnd));
        return v;
    }

    /** As with the button of its window: a program may ask first whether to save, and its question has to be seen. */
    private void close(Session.Window w) {
        Session s = Session.get(this);
        if (s.link() == null) return;
        s.link().closeWindow(w.hwnd);
        main.postDelayed(() -> {
            if (hasWindowFocus() && s.window(w.hwnd) == w) s.bringUp(this, w.hwnd);
        }, 2000);
    }

    // ---- What else is there ----

    private View moreButton() {
        ImageView b = symbol(R.drawable.ic_menu_more, ink);
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        b.setBackground(touched());
        b.setContentDescription(getString(R.string.more));
        b.setOnClickListener(v -> {
            PopupMenu m = new PopupMenu(this, b);
            m.getMenu().add(R.string.bar_phone).setCheckable(true).setChecked(true).setOnMenuItemClickListener(i -> {
                setPhoneMode(this, false);
                toDesktop();
                finish();
                return true;
            });
            m.show();
        });
        return b;
    }

    private void toDesktop() {
        startActivity(new Intent(this, MainActivity.class).setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void askToTurnOff() {
        new AlertDialog.Builder(this).setMessage(R.string.apps_off)
                .setPositiveButton(R.string.turn_off, (d, w) -> Session.get(this).stop())
                .setNegativeButton(R.string.cancel, null).show();
    }

    private TextView text(int sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private ImageView symbol(int what, int color) {
        ImageView i = new ImageView(this);
        i.setImageResource(what);
        i.setImageTintList(ColorStateList.valueOf(color));
        return i;
    }

    private GradientDrawable round(int color, int corner, int border) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(corner));
        if (border != 0) d.setStroke(Math.max(1, dp(1) / 2), border);
        return d;
    }

    private RippleDrawable touched() {
        return new RippleDrawable(ColorStateList.valueOf(ink & 0xFFFFFF | 0x22000000), null, round(0xFFFFFFFF, 6, 0));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
