package io.filerelay.ai;

import android.app.Activity;
import android.content.res.*;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;

abstract class Screen extends Activity {
    LinearLayout page;
    ScrollView scroll;
    int bg, card, ink, muted, accent, onAccent, line;
    int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    void layout(String title) {
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        View decor = getWindow().getDecorView();
        int flags = decor.getSystemUiVisibility();
        decor.setSystemUiVisibility(night ? flags & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                : flags | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        bg = night ? 0xff101a17 : 0xfff6f8f5;
        card = night ? 0xff1b2a24 : 0xffffffff;
        ink = night ? 0xffedf5ef : 0xff192821;
        muted = night ? 0xffb3c3b9 : 0xff506457;
        accent = night ? 0xff96ddc0 : 0xff17644f;
        onAccent = night ? 0xff123b2d : 0xffffffff;
        line = night ? 0xff35493d : 0xffdbe4dc;
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(20), dp(20), dp(24));
        scroll.addView(page);
        setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v, i) -> {
            v.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(), i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
            return i;
        });
        TextView heading = text(title, 27, ink);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        add(heading, 14);
    }
    TextView text(String label, int sp, int color) {
        TextView v = new TextView(this);
        v.setText(label); v.setTextSize(sp); v.setTextColor(color);
        return v;
    }
    void add(View v, int gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2);
        p.bottomMargin = dp(gap);
        page.addView(v,p);
    }
    void section(String title) {
        TextView v = text(title, 15, muted);
        v.setPadding(0,dp(10),0,dp(3));
        add(v,7);
    }
    Button action(String label, boolean primary, Runnable click) {
        Button b = new Button(this);
        b.setAllCaps(false); b.setText(label); b.setTextSize(16);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        ActionFeedback.style(b,primary?accent:card,primary?onAccent:ink,primary?0:line,dp(12));
        b.setStateListAnimator(null);
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(16),dp(8),dp(16),dp(8));
        b.setOnClickListener(v -> click.run()); add(b,7);
        return b;
    }
    CheckBox check(String label, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setMinHeight(dp(48)); cb.setText(label); cb.setTextColor(ink);
        cb.setChecked(checked); add(cb,0); return cb;
    }
    void message(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
}
