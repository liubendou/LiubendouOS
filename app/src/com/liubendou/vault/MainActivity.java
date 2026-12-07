package com.liubendou.vault;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * LiubendouVault · Swiss-Minimalist System Control & Hardware Encrypted Vault Dashboard.
 * 100% open-source, multi-device compatible (Android 8 - Android 16, phones/foldables/tablets).
 */
public class MainActivity extends Activity {

    private static final String TAG = "LbdMainActivity";

    private NfcAdapter nfcAdapter;
    private PendingIntent nfcPendingIntent;
    private boolean waitingNfcBind = false;

    private TextView statusBadgeTv;
    private TextView telemetryTv;
    private Button btnToggleGate;
    private Button btnGateMode;
    private Button btnPickApps;
    private Button btnNfcBind;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        VaultSecurity.ensureHardwareKey();
        VaultSecurity.syncGateConfigToProvider(this);
        startCoordinatorService();

        nfcAdapter = NfcAdapter.getDefaultAdapter(this);
        if (nfcAdapter != null) {
            Intent nfcIntent = new Intent(this, getClass()).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            nfcPendingIntent = PendingIntent.getActivity(this, 0, nfcIntent, flags);
        }

        buildUi();
        handleNfcIntent(getIntent());
    }

    private void startCoordinatorService() {
        Intent svc = new Intent(this, VaultBackgroundService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Unable to start VaultBackgroundService", t);
        }
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#08080A"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(42), dp(20), dp(40));
        scroll.addView(root);

        // Header
        TextView topTag = new TextView(this);
        topTag.setText("LIUBENDOU OS · OPEN SOURCE");
        topTag.setTypeface(VaultSecurity.getLightFont(this));
        topTag.setTextColor(Color.parseColor("#8C8C98"));
        topTag.setTextSize(11);
        topTag.setLetterSpacing(0.24f);
        topTag.setGravity(Gravity.CENTER);
        root.addView(topTag);

        TextView heroTitle = new TextView(this);
        heroTitle.setText("LiubendouVault");
        heroTitle.setTextColor(Color.parseColor("#F5F5F7"));
        heroTitle.setTextSize(26);
        heroTitle.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
        heroTitle.setLetterSpacing(0.06f);
        heroTitle.setGravity(Gravity.CENTER);
        heroTitle.setPadding(0, dp(6), 0, dp(20));
        root.addView(heroTitle);

        // Card 1: Telemetry & Guard Status
        LinearLayout statusCard = makeCard();
        statusBadgeTv = new TextView(this);
        statusBadgeTv.setTextSize(13.5f);
        statusBadgeTv.setTypeface(Typeface.DEFAULT_BOLD);
        statusCard.addView(statusBadgeTv);

        telemetryTv = new TextView(this);
        telemetryTv.setTypeface(VaultSecurity.getMonoFont(this));
        telemetryTv.setTextColor(Color.parseColor("#9B9BA8"));
        telemetryTv.setTextSize(11.5f);
        telemetryTv.setLineSpacing(5f, 1.15f);
        telemetryTv.setPadding(0, dp(12), 0, 0);
        statusCard.addView(telemetryTv);
        root.addView(statusCard);

        // Card 2: System App Gate
        LinearLayout gateCard = makeCard();
        gateCard.addView(makeSectionTitle("SYSTEM APP GATE (LSPOSED + ACCESSIBILITY)"));

        Button btnCredentials = makePrimaryButton("Configure Passphrase & Admin Password");
        btnCredentials.setOnClickListener(v -> showCredentialsDialog());
        gateCard.addView(btnCredentials, marginTop(12));

        btnToggleGate = makeGhostButton("Enable App Gate");
        btnToggleGate.setOnClickListener(v -> toggleGateWithAuth());
        gateCard.addView(btnToggleGate, marginTop(8));

        btnGateMode = makeGhostButton("Mode: Selected Apps");
        btnGateMode.setOnClickListener(v -> requireAdminThen(this::toggleGateMode));
        gateCard.addView(btnGateMode, marginTop(8));

        btnPickApps = makeGhostButton("Select Protected Apps");
        btnPickApps.setOnClickListener(v -> requireAdminThen(this::showProtectedAppPicker));
        gateCard.addView(btnPickApps, marginTop(8));

        Button btnAcc = makeGhostButton("Open Accessibility Settings (Non-LSPosed Fallback)");
        btnAcc.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        gateCard.addView(btnAcc, marginTop(8));

        root.addView(gateCard, marginTop(14));

        // Card 3: Hardware-Backed AES-256-GCM Encrypted Notes Vault
        LinearLayout vaultCard = makeCard();
        vaultCard.addView(makeSectionTitle("HARDWARE-BACKED ENCRYPTED VAULT (AES-256-GCM)"));

        Button btnOpenVault = makeGhostButton("Open Encrypted Local Notes Vault");
        btnOpenVault.setOnClickListener(v -> requireAdminThen(this::showEncryptedNotesDialog));
        vaultCard.addView(btnOpenVault, marginTop(12));

        btnNfcBind = makeGhostButton("Bind Physical NFC Hardware Key");
        btnNfcBind.setOnClickListener(v -> handleNfcButtonClick());
        vaultCard.addView(btnNfcBind, marginTop(8));

        root.addView(vaultCard, marginTop(14));

        // Card 4: System & Hardening Toolkit
        LinearLayout sysCard = makeCard();
        sysCard.addView(makeSectionTitle("SYSTEM & HARDENING TOOLKIT"));

        Button btnWall = makeGhostButton("Apply Swiss-Minimalist Wallpapers (Home & Lock)");
        btnWall.setOnClickListener(v -> new Thread(() -> {
            boolean ok = VaultSecurity.applyMinimalistWallpapers(getApplicationContext());
            runOnUiThread(() -> Toast.makeText(this,
                    ok ? "Minimalist wallpapers applied." : "Failed to apply wallpapers.",
                    Toast.LENGTH_SHORT).show());
        }).start());
        sysCard.addView(btnWall, marginTop(12));

        Button btnAudit = makeGhostButton("View Sandbox Shell Audit Log");
        btnAudit.setOnClickListener(v -> showAuditLogDialog());
        sysCard.addView(btnAudit, marginTop(8));

        Button btnAlert = makeGhostButton("Preview Sandbox Terminal Alert Screen");
        btnAlert.setOnClickListener(v -> startActivity(new Intent(this, SecurityAlertActivity.class)));
        sysCard.addView(btnAlert, marginTop(8));

        Button btnDo = makeGhostButton("Device Owner Policy Controls");
        btnDo.setOnClickListener(v -> requireAdminThen(this::showDeviceOwnerDialog));
        sysCard.addView(btnDo, marginTop(8));

        root.addView(sysCard, marginTop(14));

        TextView footer = new TextView(this);
        footer.setText("LiubendouOS · Apache-2.0 Open Source");
        footer.setTextColor(Color.parseColor("#545460"));
        footer.setTextSize(11.5f);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(24), 0, 0);
        root.addView(footer);

        setContentView(scroll);
        refreshUi();
    }

    private void refreshUi() {
        boolean configured = VaultSecurity.hasPassphraseConfigured(this);
        boolean enabled = VaultSecurity.isGuardEnabled(this);
        boolean lsposed = VaultSecurity.isLsposedHookActive(this);
        String mode = VaultSecurity.getGuardMode(this);
        int selectedCount = VaultSecurity.getProtectedPackages(this).size();

        String stateText;
        if (!configured) {
            stateText = "● SETUP REQUIRED · Configure passphrase to activate";
            statusBadgeTv.setTextColor(Color.parseColor("#F59E0B"));
        } else if (enabled) {
            stateText = lsposed
                    ? "● GUARD ACTIVE · LSPosed Pre-Launch Hook"
                    : "● GUARD ACTIVE · Accessibility Fallback Mode";
            statusBadgeTv.setTextColor(Color.parseColor("#34D399"));
        } else {
            stateText = "● GUARD STANDBY · Passphrase configured";
            statusBadgeTv.setTextColor(Color.parseColor("#A1A1AA"));
        }
        statusBadgeTv.setText(stateText);
        telemetryTv.setText(VaultSecurity.collectTelemetrySummary(this));

        btnToggleGate.setText(enabled ? "Disable App Gate" : "Enable App Gate");
        boolean isSelectedMode = VaultStateProvider.MODE_SELECTED.equals(mode);
        btnGateMode.setText(isSelectedMode
                ? "Mode: Protect Selected Apps (" + selectedCount + ")"
                : "Mode: Protect All Non-System Apps");
        btnPickApps.setVisibility(isSelectedMode ? View.VISIBLE : View.GONE);

        if (nfcAdapter == null) {
            btnNfcBind.setText("NFC Hardware Not Available on This Device");
            btnNfcBind.setEnabled(false);
            btnNfcBind.setAlpha(0.45f);
        } else {
            btnNfcBind.setEnabled(true);
            btnNfcBind.setAlpha(1.0f);
            btnNfcBind.setText(VaultSecurity.hasBoundNfc(this)
                    ? "NFC 2FA Second Factor: Bound (Tap to Rebind or Clear)"
                    : "Bind Physical NFC Tag (2FA Second Factor)");
        }
    }

    private void requireAdminThen(Runnable action) {
        if (!VaultSecurity.hasAdminConfigured(this)) {
            Toast.makeText(this, "Set an Admin Password first.", Toast.LENGTH_SHORT).show();
            showCredentialsDialog();
            return;
        }
        long remMs = VaultSecurity.getRemainingLockoutMs(this);
        if (remMs > 0L) {
            long sec = (remMs + 999L) / 1000L;
            Toast.makeText(this,
                    String.format(Locale.US, "Locked out after failed attempts. Retry in %ds.", sec),
                    Toast.LENGTH_LONG).show();
            return;
        }
        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        et.setHint("Admin Master Password");
        new AlertDialog.Builder(this)
                .setTitle("Admin Verification")
                .setView(et)
                .setPositiveButton("Verify", (d, w) -> {
                    long curRem = VaultSecurity.getRemainingLockoutMs(this);
                    if (curRem > 0L) {
                        Toast.makeText(this,
                                String.format(Locale.US, "Locked out. Retry in %ds.", (curRem + 999L) / 1000L),
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (VaultSecurity.verifyAdminPassword(this, et.getText().toString())) {
                        VaultSecurity.resetAuthFailures(this);
                        action.run();
                    } else {
                        long lockMs = VaultSecurity.recordAuthFailure(this, "AdminDialog");
                        if (lockMs > 0L) {
                            Toast.makeText(this,
                                    String.format(Locale.US, "Incorrect Admin Password. Locked for %ds.", lockMs / 1000L),
                                    Toast.LENGTH_LONG).show();
                        } else {
                            int fails = VaultSecurity.getConsecutiveAuthFailures(this);
                            Toast.makeText(this,
                                    String.format(Locale.US, "Incorrect Admin Password (%d/5 before lockout).", fails),
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showCredentialsDialog() {
        Runnable openEditor = () -> {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(20), dp(12), dp(20), dp(4));

            EditText gateEt = new EditText(this);
            gateEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            gateEt.setHint("App Gate Passphrase (min " + GatePolicy.MIN_GATE_PASSPHRASE_LEN + " chars)");
            box.addView(gateEt);

            EditText adminEt = new EditText(this);
            adminEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            adminEt.setHint("Admin Master Password (min " + GatePolicy.MIN_ADMIN_PASSWORD_LEN + " chars)");
            box.addView(adminEt);

            new AlertDialog.Builder(this)
                    .setTitle("Configure Credentials")
                    .setMessage("Stored locally using salted PBKDF2-HMAC-SHA256 (120,000 iterations) with exponential brute-force lockout.")
                    .setView(box)
                    .setPositiveButton("Save", (d, w) -> {
                        String g = gateEt.getText().toString().trim();
                        String a = adminEt.getText().toString().trim();
                        if (!GatePolicy.isValidGatePassphrase(g) || !GatePolicy.isValidAdminPassword(a)) {
                            Toast.makeText(this,
                                    "Passphrase >= " + GatePolicy.MIN_GATE_PASSPHRASE_LEN
                                            + " chars and Admin >= " + GatePolicy.MIN_ADMIN_PASSWORD_LEN + " chars required.",
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        boolean ok1 = VaultSecurity.setGatePassphrase(this, g);
                        boolean ok2 = VaultSecurity.setAdminPassword(this, a);
                        VaultSecurity.syncGateConfigToProvider(this);
                        Toast.makeText(this, (ok1 && ok2) ? "Credentials saved securely." : "Save failed.", Toast.LENGTH_SHORT).show();
                        refreshUi();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        };

        if (VaultSecurity.hasAdminConfigured(this)) {
            requireAdminThen(openEditor);
        } else {
            openEditor.run();
        }
    }

    private void toggleGateWithAuth() {
        if (!VaultSecurity.hasPassphraseConfigured(this)) {
            Toast.makeText(this, "Please configure a Passphrase first.", Toast.LENGTH_SHORT).show();
            showCredentialsDialog();
            return;
        }
        boolean currentlyEnabled = VaultSecurity.isGuardEnabled(this);
        if (currentlyEnabled) {
            requireAdminThen(() -> {
                VaultSecurity.setGuardEnabled(this, false);
                refreshUi();
            });
        } else {
            VaultSecurity.setGuardEnabled(this, true);
            VaultSecurity.vibrateSubtleConfirm(this);
            refreshUi();
        }
    }

    private void toggleGateMode() {
        String cur = VaultSecurity.getGuardMode(this);
        String next = VaultStateProvider.MODE_SELECTED.equals(cur)
                ? VaultStateProvider.MODE_ALL
                : VaultStateProvider.MODE_SELECTED;
        VaultSecurity.setGuardMode(this, next);
        refreshUi();
    }

    private void showProtectedAppPicker() {
        PackageManager pm = getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<android.content.pm.ResolveInfo> infos = pm.queryIntentActivities(mainIntent, 0);

        Set<String> seen = new HashSet<>();
        List<String[]> apps = new ArrayList<>(); // [label, pkg]
        Set<String> dynSafe = VaultSecurity.detectDynamicSafePackages(this);
        for (android.content.pm.ResolveInfo ri : infos) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (seen.contains(pkg) || VaultSecurity.SYSTEM_WHITELIST.contains(pkg) || dynSafe.contains(pkg)) {
                continue;
            }
            seen.add(pkg);
            CharSequence label = ri.loadLabel(pm);
            apps.add(new String[]{label != null ? label.toString() : pkg, pkg});
        }
        Collections.sort(apps, (a, b) -> a[0].compareToIgnoreCase(b[0]));

        if (apps.isEmpty()) {
            Toast.makeText(this, "No eligible apps found.", Toast.LENGTH_SHORT).show();
            return;
        }

        Set<String> selected = VaultSecurity.getProtectedPackages(this);
        String[] labels = new String[apps.size()];
        boolean[] checked = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            labels[i] = apps.get(i)[0] + "\n" + apps.get(i)[1];
            checked[i] = selected.contains(apps.get(i)[1]);
        }

        new AlertDialog.Builder(this)
                .setTitle("Select Protected Apps")
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> {
                    if (isChecked) selected.add(apps.get(which)[1]);
                    else selected.remove(apps.get(which)[1]);
                })
                .setPositiveButton("Apply", (d, w) -> {
                    VaultSecurity.setProtectedPackages(this, selected);
                    refreshUi();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showEncryptedNotesDialog() {
        List<String[]> notes = VaultSecurity.loadVaultNotes(this);
        String[] titles = new String[notes.size() + 1];
        titles[0] = "+ New Encrypted Note";
        for (int i = 0; i < notes.size(); i++) {
            titles[i + 1] = notes.get(i)[0];
        }
        new AlertDialog.Builder(this)
                .setTitle("Hardware AES-256-GCM Vault (" + notes.size() + ")")
                .setItems(titles, (d, which) -> {
                    if (which == 0) {
                        showAddNoteDialog(notes);
                    } else {
                        int idx = which - 1;
                        String[] entry = notes.get(idx);
                        new AlertDialog.Builder(this)
                                .setTitle(entry[0])
                                .setMessage(entry[1])
                                .setPositiveButton("Close", null)
                                .setNegativeButton("Delete", (d2, w2) -> {
                                    notes.remove(idx);
                                    VaultSecurity.saveVaultNotes(this, notes);
                                    Toast.makeText(this, "Note deleted", Toast.LENGTH_SHORT).show();
                                })
                                .show();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showAddNoteDialog(List<String[]> notes) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(4));

        EditText titleEt = new EditText(this);
        titleEt.setHint("Note Title");
        box.addView(titleEt);

        EditText bodyEt = new EditText(this);
        bodyEt.setHint("Secret Content (encrypted via AndroidKeyStore AES-256-GCM)");
        bodyEt.setMinLines(3);
        box.addView(bodyEt);

        new AlertDialog.Builder(this)
                .setTitle("Add Encrypted Note")
                .setView(box)
                .setPositiveButton("Encrypt & Save", (d, w) -> {
                    String t = titleEt.getText().toString().trim();
                    String b = bodyEt.getText().toString().trim();
                    if (t.isEmpty() || b.isEmpty()) return;
                    notes.add(new String[]{t, b});
                    boolean ok = VaultSecurity.saveVaultNotes(this, notes);
                    Toast.makeText(this, ok ? "Encrypted with hardware keystore." : "Encryption failed.", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void handleNfcButtonClick() {
        requireAdminThen(() -> {
            if (VaultSecurity.hasBoundNfc(this)) {
                new AlertDialog.Builder(this)
                        .setTitle("NFC Hardware Key")
                        .setItems(new String[]{"Bind New NFC Tag", "Clear Bound NFC Tag"}, (d, w) -> {
                            if (w == 0) {
                                waitingNfcBind = true;
                                Toast.makeText(this, "Hold your NFC tag against the back of the phone...", Toast.LENGTH_LONG).show();
                            } else {
                                VaultSecurity.clearBoundNfc(this);
                                Toast.makeText(this, "NFC key cleared.", Toast.LENGTH_SHORT).show();
                                refreshUi();
                            }
                        })
                        .show();
            } else {
                waitingNfcBind = true;
                Toast.makeText(this, "Hold your NFC tag against the back of the phone...", Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showAuditLogDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Sandbox Shell Audit Log")
                .setMessage(VaultSecurity.readAuditLog(this))
                .setPositiveButton("Close", null)
                .setNeutralButton("Clear", (d, w) -> {
                    VaultSecurity.clearAuditLog(this);
                    Toast.makeText(this, "Audit log cleared.", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void showDeviceOwnerDialog() {
        String[] opts = {
                "Apply Device Owner Hardening Restrictions",
                "Clear Device Owner Hardening Restrictions"
        };
        new AlertDialog.Builder(this)
                .setTitle("Device Owner Controls")
                .setItems(opts, (d, which) -> {
                    boolean lock = (which == 0);
                    boolean ok = VaultSecurity.applyDeviceOwnerPolicies(this, lock);
                    Toast.makeText(this,
                            ok ? (lock ? "Device Owner restrictions enabled." : "Device Owner restrictions cleared.")
                               : "Not provisioned as Device Owner (use `adb shell dpm set-device-owner`).",
                            Toast.LENGTH_LONG).show();
                    refreshUi();
                })
                .show();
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
        refreshUi();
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
        handleNfcIntent(intent);
    }

    private void handleNfcIntent(Intent intent) {
        if (intent == null || !NfcAdapter.ACTION_TAG_DISCOVERED.equals(intent.getAction())) return;
        Tag tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG);
        if (tag == null || tag.getId() == null) return;
        StringBuilder sb = new StringBuilder();
        for (byte b : tag.getId()) sb.append(String.format(Locale.US, "%02X", b & 0xFF));
        String uidHex = sb.toString();

        if (waitingNfcBind) {
            waitingNfcBind = false;
            boolean ok = VaultSecurity.bindNfcUid(this, uidHex);
            VaultSecurity.vibrateSubtleConfirm(this);
            Toast.makeText(this, ok
                    ? "Bound NFC 2FA tag (" + uidHex + "). Passphrase + NFC now required on App Gate."
                    : "NFC bind failed.", Toast.LENGTH_LONG).show();
            refreshUi();
        } else if (VaultSecurity.matchesBoundNfc(this, uidHex)) {
            VaultSecurity.vibrateSubtleConfirm(this);
            Toast.makeText(this, "NFC presence verified — enter Admin Password to open vault.", Toast.LENGTH_SHORT).show();
            requireAdminThen(this::showEncryptedNotesDialog);
        }
    }

    private void attachPressScale(View v) {
        v.setOnTouchListener((view, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.98f).scaleY(0.98f).setDuration(80).start();
            } else if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(110).start();
            }
            return false;
        });
    }

    private TextView makeSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTypeface(VaultSecurity.getLightFont(this));
        tv.setTextColor(Color.parseColor("#8A8A96"));
        tv.setTextSize(11);
        tv.setLetterSpacing(0.16f);
        return tv;
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(20), dp(20), dp(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#121216"));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), Color.parseColor("#24242B"));
        card.setBackground(bg);
        return card;
    }

    private Button makePrimaryButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.parseColor("#0A0A0C"));
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#F5F5F7"));
        bg.setCornerRadius(dp(12));
        b.setBackground(bg);
        attachPressScale(b);
        return b;
    }

    private Button makeGhostButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.parseColor("#E4E4EA"));
        b.setTextSize(13.5f);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1B1B21"));
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.parseColor("#2D2D36"));
        b.setBackground(bg);
        attachPressScale(b);
        return b;
    }

    private LinearLayout.LayoutParams marginTop(int dpVal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(dpVal);
        return lp;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
