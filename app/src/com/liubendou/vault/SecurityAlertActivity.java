package com.liubendou.vault;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Monochrome terminal security alert screen triggered by optional `lbd-shell-sandbox` audit events.
 * Long-press Volume Up for 2 seconds to dismiss cleanly.
 */
public class SecurityAlertActivity extends Activity {

    public static final String EXTRA_TRIGGER_REASON = "reason";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean volUpHeld = false;
    private String[] lines;
    private int lineIdx = 0;
    private TextView terminalTv;
    private ScrollView scroll;
    private final StringBuilder displayed = new StringBuilder();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        String reason = getIntent() != null ? getIntent().getStringExtra(EXTRA_TRIGGER_REASON) : null;
        if (reason == null || reason.isEmpty()) {
            reason = "SANDBOX_SHELL_AUDIT_EVENT";
        }
        String auditLog = VaultSecurity.readAuditLog(this);

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0A0A0C"));
        scroll.setPadding(dp(18), dp(28), dp(18), dp(28));

        terminalTv = new TextView(this);
        terminalTv.setTypeface(VaultSecurity.getMonoFont(this));
        terminalTv.setTextColor(Color.parseColor("#E6E6EC"));
        terminalTv.setTextSize(12.2f);
        terminalTv.setLineSpacing(6f, 1.18f);
        scroll.addView(terminalTv);
        setContentView(scroll);

        String fullDump =
                "[   0.000001] ====================================================\n" +
                "[   0.000002]      LIUBENDOU OS  ·  SANDBOX SECURITY ALERT\n" +
                "[   0.000003] ====================================================\n" +
                "[   0.000010] Device  : " + Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + ")\n" +
                "[   0.000015] Trigger : " + reason + "\n" +
                "[   0.000020] Mode    : userspace-audit-simulation (non-destructive honeypot)\n" +
                "[   0.000030] ----------------------------------------------------\n" +
                "[   0.000035] Recent Sandbox Audit Log:\n" +
                auditLog + "\n" +
                "[   0.000090] ----------------------------------------------------\n" +
                "[   0.000095] >>> Hold [VOLUME UP] for 2 seconds to dismiss <<<\n" +
                "[   0.000099] LIUBENDOU OS · Open-Source Hardening Suite";

        lines = fullDump.split("\n");
        VaultSecurity.vibrateSubtleConfirm(this);
        handler.post(typewriterRunnable);
    }

    private final Runnable typewriterRunnable = new Runnable() {
        @Override
        public void run() {
            if (lineIdx < lines.length) {
                if (displayed.length() > 0) displayed.append('\n');
                displayed.append(lines[lineIdx++]);
                terminalTv.setText(displayed.toString());
                scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
                handler.postDelayed(this, 55);
            }
        }
    };

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP && !volUpHeld) {
            volUpHeld = true;
            handler.postDelayed(() -> {
                if (volUpHeld) {
                    Toast.makeText(this, "Alert dismissed", Toast.LENGTH_SHORT).show();
                    finish();
                }
            }, 2000);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            Toast.makeText(this, "Hold [VOLUME UP] for 2 seconds to exit", Toast.LENGTH_SHORT).show();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            volUpHeld = false;
            handler.removeCallbacksAndMessages(null);
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
