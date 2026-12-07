package com.liubendou.vault;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.TranslateAnimation;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Swiss-minimalist App Gate lock prompt supporting PBKDF2 passphrase or bound NFC physical tag unlock.
 */
public class AppGateActivity extends Activity {

    public static final String EXTRA_TARGET_PKG = "target_pkg";
    public static final String EXTRA_ORIGINAL_INTENT = "original_intent";

    private String targetPkg = "";
    private Intent originalIntent = null;
    private EditText input;
    private TextView hintTv;
    private LinearLayout cardView;
    private NfcAdapter nfcAdapter;
    private PendingIntent nfcPendingIntent;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        targetPkg = getIntent() != null ? getIntent().getStringExtra(EXTRA_TARGET_PKG) : "";
        if (targetPkg == null) targetPkg = "";
        if (getIntent() != null) {
            originalIntent = getIntent().getParcelableExtra(EXTRA_ORIGINAL_INTENT);
        }

        // Fail-safe: never lock out user if no passphrase is configured
        if (!VaultSecurity.hasPassphraseConfigured(this)) {
            grantAndContinue();
            return;
        }

        nfcAdapter = NfcAdapter.getDefaultAdapter(this);
        if (nfcAdapter != null) {
            Intent nfcIntent = new Intent(this, getClass()).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            nfcPendingIntent = PendingIntent.getActivity(this, 0, nfcIntent, flags);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(dp(24), dp(36), dp(24), dp(36));
        root.setBackgroundColor(Color.parseColor("#08080A"));

        cardView = new LinearLayout(this);
        cardView.setOrientation(LinearLayout.VERTICAL);
        cardView.setPadding(dp(26), dp(30), dp(26), dp(24));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#131317"));
        cardBg.setCornerRadius(dp(22));
        cardBg.setStroke(dp(1), Color.parseColor("#2A2A32"));
        cardView.setBackground(cardBg);
        cardView.setElevation(dp(12));

        cardView.setAlpha(0f);
        cardView.setScaleX(0.95f);
        cardView.setScaleY(0.95f);
        cardView.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(240).setInterpolator(new DecelerateInterpolator()).start();

        TextView badge = new TextView(this);
        badge.setText("LIUBENDOU OS · APP GATE");
        badge.setTypeface(VaultSecurity.getLightFont(this));
        badge.setTextColor(Color.parseColor("#8A8A96"));
        badge.setTextSize(11);
        badge.setLetterSpacing(0.22f);
        badge.setGravity(Gravity.CENTER);
        cardView.addView(badge);

        TextView title = new TextView(this);
        title.setText("Authorization Required");
        title.setTextColor(Color.parseColor("#F5F5F7"));
        title.setTextSize(22);
        title.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(10), 0, dp(6));
        cardView.addView(title);

        TextView targetTv = new TextView(this);
        targetTv.setText(targetPkg.isEmpty() ? "Protected Application" : targetPkg);
        targetTv.setTypeface(VaultSecurity.getMonoFont(this));
        targetTv.setTextColor(Color.parseColor("#7E7E8B"));
        targetTv.setTextSize(12);
        targetTv.setGravity(Gravity.CENTER);
        targetTv.setPadding(0, 0, 0, dp(20));
        cardView.addView(targetTv);

        input = new EditText(this);
        input.setHint("Enter passphrase");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHintTextColor(Color.parseColor("#5C5C68"));
        input.setTextColor(Color.WHITE);
        input.setTextSize(16);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                tryUnlock();
                return true;
            }
            return false;
        });
        input.setGravity(Gravity.CENTER);
        input.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(Color.parseColor("#1B1B21"));
        inBg.setCornerRadius(dp(14));
        inBg.setStroke(dp(1), Color.parseColor("#353540"));
        input.setBackground(inBg);
        cardView.addView(input);

        hintTv = new TextView(this);
        boolean nfcReady = nfcAdapter != null && VaultSecurity.hasBoundNfc(this);
        hintTv.setText(nfcReady
                ? "Enter passphrase or tap bound NFC hardware key"
                : "Verified locally via PBKDF2-HMAC-SHA256");
        hintTv.setTextColor(Color.parseColor("#7D7D8A"));
        hintTv.setTextSize(12);
        hintTv.setGravity(Gravity.CENTER);
        hintTv.setPadding(0, dp(12), 0, dp(22));
        cardView.addView(hintTv);

        Button btnAllow = new Button(this);
        btnAllow.setText("Unlock");
        btnAllow.setTextColor(Color.parseColor("#0A0A0C"));
        btnAllow.setTextSize(15);
        btnAllow.setTypeface(Typeface.DEFAULT_BOLD);
        btnAllow.setAllCaps(false);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(Color.parseColor("#F5F5F7"));
        btnBg.setCornerRadius(dp(14));
        btnAllow.setBackground(btnBg);
        btnAllow.setOnClickListener(v -> tryUnlock());
        cardView.addView(btnAllow);

        Button btnCancel = new Button(this);
        btnCancel.setText("Return Home");
        btnCancel.setTextColor(Color.parseColor("#8A8A96"));
        btnCancel.setTextSize(13);
        btnCancel.setAllCaps(false);
        btnCancel.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cancelLp.topMargin = dp(8);
        btnCancel.setOnClickListener(v -> goHome());
        cardView.addView(btnCancel, cancelLp);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        root.addView(cardView, cardLp);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.parseColor("#08080A"));
        scroll.addView(root);
        setContentView(scroll);
        showKeyboardSoon();
    }

    private void showKeyboardSoon() {
        if (input == null) return;
        input.setFocusableInTouchMode(true);
        input.requestFocus();
        input.postDelayed(() -> {
            try {
                input.requestFocus();
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                }
            } catch (Throwable ignored) {
            }
        }, 180);
    }

    private void tryUnlock() {
        String text = input.getText().toString().trim();
        if (VaultSecurity.verifyGatePassphrase(this, text)
                || VaultSecurity.verifyAdminPassword(this, text)) {
            grantAndContinue();
        } else {
            hintTv.setText("Incorrect passphrase. Please try again.");
            hintTv.setTextColor(Color.parseColor("#F59E0B"));
            TranslateAnimation shake = new TranslateAnimation(-16, 16, 0, 0);
            shake.setDuration(45);
            shake.setRepeatCount(4);
            shake.setRepeatMode(TranslateAnimation.REVERSE);
            cardView.startAnimation(shake);
        }
    }

    private void grantAndContinue() {
        VaultGateAccessibilityService.markPackageApproved(targetPkg);
        VaultSecurity.approvePackageWindow(this, targetPkg, 15_000L);
        VaultSecurity.vibrateSubtleConfirm(this);
        if (originalIntent != null) {
            try {
                originalIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(originalIntent);
            } catch (Throwable ignored) {
            }
        }
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (nfcAdapter != null && nfcPendingIntent != null) {
            try {
                nfcAdapter.enableForegroundDispatch(this, nfcPendingIntent, null, null);
            } catch (Throwable ignored) {
            }
        }
        showKeyboardSoon();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (nfcAdapter != null) {
            try {
                nfcAdapter.disableForegroundDispatch(this);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null || !NfcAdapter.ACTION_TAG_DISCOVERED.equals(intent.getAction())) return;
        Tag tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG);
        if (tag == null || tag.getId() == null) return;
        StringBuilder sb = new StringBuilder();
        for (byte b : tag.getId()) sb.append(String.format("%02X", b & 0xFF));
        if (VaultSecurity.matchesBoundNfc(this, sb.toString())) {
            Toast.makeText(this, "NFC key verified", Toast.LENGTH_SHORT).show();
            grantAndContinue();
        } else {
            hintTv.setText("Unrecognized NFC tag.");
            hintTv.setTextColor(Color.parseColor("#F59E0B"));
        }
    }

    private void goHome() {
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(home);
        finish();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            goHome();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
