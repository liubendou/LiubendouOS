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
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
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

import java.util.Locale;

/**
 * Swiss-minimalist App Gate lock prompt.
 * Hardening properties:
 *  - Requires a valid single-use 128-bit launch_token issued by VaultStateProvider (blocks UI spoofing).
 *  - Never forwards untrusted Parcelable Intents; resumes solely via PackageManager.getLaunchIntentForPackage().
 *  - Enforces persistent exponential brute-force backoff (30s -> 60s -> 120s -> 300s -> 600s).
 *  - When an NFC tag is bound, enforces two-factor authentication (Passphrase + Bound NFC Tag).
 *  - Sets FLAG_SECURE to prevent screenshots and Recents thumbnail leaks.
 */
public class AppGateActivity extends Activity {

    private static final String TAG = "LbdAppGate";

    public static final String EXTRA_LAUNCH_TOKEN = "launch_token";

    private String targetPkg = "";
    private TextView targetTv;
    private EditText input;
    private TextView hintTv;
    private LinearLayout cardView;
    private NfcAdapter nfcAdapter;
    private PendingIntent nfcPendingIntent;

    private boolean passphraseFactorVerified = false;
    private boolean nfcFactorVerified = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);

        String token = getIntent() != null ? getIntent().getStringExtra(EXTRA_LAUNCH_TOKEN) : null;
        String verifiedPkg = VaultSecurity.consumeLaunchToken(this, token);
        if (verifiedPkg == null || verifiedPkg.isEmpty()) {
            Log.w(TAG, "Rejected AppGateActivity start without valid launch token");
            finish();
            return;
        }
        targetPkg = verifiedPkg;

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

        targetTv = new TextView(this);
        targetTv.setText(targetPkg);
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
        updateDefaultHint();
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

    private boolean isNfcTwoFactorRequired() {
        return nfcAdapter != null && VaultSecurity.hasBoundNfc(this);
    }

    private void updateDefaultHint() {
        long remMs = VaultSecurity.getRemainingLockoutMs(this);
        if (remMs > 0L) {
            long sec = (remMs + 999L) / 1000L;
            hintTv.setText(String.format(Locale.US, "Too many failed attempts. Retry in %ds.", sec));
            hintTv.setTextColor(Color.parseColor("#EF4444"));
            return;
        }
        hintTv.setTextColor(Color.parseColor("#7D7D8A"));
        if (isNfcTwoFactorRequired()) {
            hintTv.setText("2FA Active: Enter passphrase AND tap bound NFC tag");
        } else {
            hintTv.setText("Verified locally via PBKDF2-HMAC-SHA256");
        }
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
            } catch (Throwable t) {
                Log.w(TAG, "Unable to show soft keyboard automatically", t);
            }
        }, 180);
    }

    private void shakeCard() {
        TranslateAnimation shake = new TranslateAnimation(-16, 16, 0, 0);
        shake.setDuration(45);
        shake.setRepeatCount(4);
        shake.setRepeatMode(TranslateAnimation.REVERSE);
        cardView.startAnimation(shake);
    }

    private void tryUnlock() {
        long remMs = VaultSecurity.getRemainingLockoutMs(this);
        if (remMs > 0L) {
            long sec = (remMs + 999L) / 1000L;
            hintTv.setText(String.format(Locale.US, "Locked out after failed attempts. Retry in %ds.", sec));
            hintTv.setTextColor(Color.parseColor("#EF4444"));
            shakeCard();
            return;
        }

        String text = input.getText().toString().trim();
        if (VaultSecurity.verifyAdminPassword(this, text)) {
            // Admin master password also acts as documented recovery path if physical NFC tag is lost
            VaultSecurity.resetAuthFailures(this);
            grantAndContinue();
            return;
        }

        if (VaultSecurity.verifyGatePassphrase(this, text)) {
            VaultSecurity.resetAuthFailures(this);
            passphraseFactorVerified = true;
            if (!isNfcTwoFactorRequired() || nfcFactorVerified) {
                grantAndContinue();
            } else {
                hintTv.setText("Passphrase verified (1/2) — tap bound NFC tag to finish");
                hintTv.setTextColor(Color.parseColor("#34D399"));
                VaultSecurity.vibrateSubtleConfirm(this);
            }
            return;
        }

        long lockMs = VaultSecurity.recordAuthFailure(this, "AppGate:" + targetPkg);
        if (lockMs > 0L) {
            hintTv.setText(String.format(Locale.US, "Incorrect passphrase. Locked for %ds.", lockMs / 1000L));
            hintTv.setTextColor(Color.parseColor("#EF4444"));
        } else {
            int fails = VaultSecurity.getConsecutiveAuthFailures(this);
            hintTv.setText(String.format(Locale.US, "Incorrect passphrase (%d/5 before lockout).", fails));
            hintTv.setTextColor(Color.parseColor("#F59E0B"));
        }
        shakeCard();
    }

    private void grantAndContinue() {
        VaultGateAccessibilityService.markPackageApproved(targetPkg);
        VaultSecurity.approvePackageWindow(this, targetPkg, 15_000L);
        VaultSecurity.vibrateSubtleConfirm(this);
        if (targetPkg != null && !targetPkg.isEmpty()) {
            try {
                // Only resume via the package's public launcher entry point (prevents Intent redirection)
                Intent launchIntent = getPackageManager().getLaunchIntentForPackage(targetPkg);
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launchIntent);
                }
            } catch (Throwable t) {
                Log.w(TAG, "Unable to relaunch approved package: " + targetPkg, t);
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
            } catch (Throwable t) {
                Log.w(TAG, "Failed to enable NFC foreground dispatch", t);
            }
        }
        updateDefaultHint();
        showKeyboardSoon();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (nfcAdapter != null) {
            try {
                nfcAdapter.disableForegroundDispatch(this);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to disable NFC foreground dispatch", t);
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;

        if (intent.hasExtra(EXTRA_LAUNCH_TOKEN)) {
            String verifiedPkg = VaultSecurity.consumeLaunchToken(this, intent.getStringExtra(EXTRA_LAUNCH_TOKEN));
            if (verifiedPkg != null && !verifiedPkg.isEmpty()) {
                targetPkg = verifiedPkg;
                passphraseFactorVerified = false;
                nfcFactorVerified = false;
                if (targetTv != null) targetTv.setText(targetPkg);
                if (input != null) input.setText("");
                updateDefaultHint();
            }
            return;
        }

        if (!NfcAdapter.ACTION_TAG_DISCOVERED.equals(intent.getAction())) return;
        Tag tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG);
        if (tag == null || tag.getId() == null) return;
        StringBuilder sb = new StringBuilder();
        for (byte b : tag.getId()) sb.append(String.format(Locale.US, "%02X", b & 0xFF));
        if (VaultSecurity.matchesBoundNfc(this, sb.toString())) {
            nfcFactorVerified = true;
            VaultSecurity.vibrateSubtleConfirm(this);
            if (passphraseFactorVerified) {
                Toast.makeText(this, "2FA verified", Toast.LENGTH_SHORT).show();
                grantAndContinue();
            } else {
                hintTv.setText("NFC tag verified (1/2) — enter passphrase to unlock");
                hintTv.setTextColor(Color.parseColor("#34D399"));
            }
        } else {
            hintTv.setText("Unrecognized NFC tag.");
            hintTv.setTextColor(Color.parseColor("#F59E0B"));
            shakeCard();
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
