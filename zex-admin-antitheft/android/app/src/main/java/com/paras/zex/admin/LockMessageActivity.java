package com.paras.zex.admin;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Full-screen owner message / alarm screen. Owner password dismisses it. */
public class LockMessageActivity extends Activity {
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        String message = getIntent().getStringExtra("message");
        if (message == null || message.isEmpty()) message = new Prefs(this).lockMessage();
        if (message.isEmpty()) message = "This phone is protected by Zex Admin.";

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(24), dp(48), dp(24), dp(24));
        root.setBackgroundColor(Color.parseColor("#0B2A5B"));
        scroll.addView(root);

        ImageView shield = new ImageView(this);
        shield.setImageResource(R.drawable.ic_shield);
        shield.setColorFilter(Color.WHITE);
        root.addView(shield, new LinearLayout.LayoutParams(dp(84), dp(84)));

        TextView title = new TextView(this);
        title.setText(AlarmPlayer.isRinging() ? "Zex Admin Alarm" : "Zex Admin");
        title.setTextColor(Color.WHITE);
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        root.addView(title, lp(0, 16, 0, 8));

        TextView msg = new TextView(this);
        msg.setText(message);
        msg.setTextColor(Color.parseColor("#D6E6FF"));
        msg.setTextSize(19);
        msg.setGravity(Gravity.CENTER);
        root.addView(msg, lp(0, 0, 0, 28));

        EditText pw = new EditText(this);
        pw.setHint("Owner password");
        pw.setHintTextColor(Color.parseColor("#9DB9E8"));
        pw.setTextColor(Color.WHITE);
        pw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pw.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#143A75"));
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), Color.parseColor("#3D6DB5"));
        pw.setBackground(bg);
        root.addView(pw, new LinearLayout.LayoutParams(-1, -2));

        Button unlock = new Button(this);
        unlock.setText(AlarmPlayer.isRinging() ? "Stop alarm with owner password" : "Unlock with owner password");
        unlock.setAllCaps(false);
        unlock.setTextColor(Color.WHITE);
        unlock.setTextSize(16);
        GradientDrawable bb = new GradientDrawable();
        bb.setColor(Color.parseColor("#1E6FEB"));
        bb.setCornerRadius(dp(16));
        unlock.setBackground(bb);
        unlock.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(16);
        root.addView(unlock, blp);

        unlock.setOnClickListener(v -> {
            Prefs p = new Prefs(this);
            if (p.checkOwnerPassword(pw.getText().toString())) {
                AlarmPlayer.stop(this);
                p.setLockMessage("");
                p.addAlert("Unlocked with owner password");
                finish();
            } else {
                Toast.makeText(this, "Wrong owner password", Toast.LENGTH_SHORT).show();
            }
        });
        setContentView(scroll);
    }

    private LinearLayout.LayoutParams lp(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    @Override public void onBackPressed() {
        if (AlarmPlayer.isRinging()) {
            Toast.makeText(this, "Enter owner password to stop the alarm", Toast.LENGTH_SHORT).show();
        } else super.onBackPressed();
    }
}
