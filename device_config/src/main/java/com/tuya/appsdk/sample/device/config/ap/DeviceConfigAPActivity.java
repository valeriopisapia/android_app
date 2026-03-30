/*
 * The MIT License (MIT)
 *
 * Copyright (c) 2014-2021 Tuya Inc.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NO
 */

package com.tuya.appsdk.sample.device.config.ap;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.tuya.appsdk.sample.device.config.R;
import com.tuya.appsdk.sample.resource.HomeModel;
import com.thingclips.smart.home.sdk.ThingHomeSdk;
import com.thingclips.smart.home.sdk.builder.ActivatorBuilder;
import com.thingclips.smart.home.sdk.builder.ThingCameraActivatorBuilder;
import com.thingclips.smart.sdk.api.IThingActivator;
import com.thingclips.smart.sdk.api.IThingActivatorGetToken;
import com.thingclips.smart.sdk.api.IThingCameraDevActivator;
import com.thingclips.smart.sdk.api.IThingSmartActivatorListener;
import com.thingclips.smart.sdk.api.IThingSmartCameraActivatorListener;
import com.thingclips.smart.sdk.bean.DeviceBean;
import com.thingclips.smart.sdk.enums.ActivatorModelEnum;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * IPC in modalità hotspot (AP): stesso approccio dell’app ufficiale quando non si usa il QR.
 * <p>
 * Durante il pairing il telefono si collega all’hotspot del dispositivo (es. {@code SmartLife_*}).
 * I campi SSID/password sono la rete <strong>di destinazione</strong> che la camera deve usare
 * dopo la configurazione (nel setup attuale del progetto: rete LAN {@code ghost}, non un placeholder).
 * Non vanno confusi con l’SSID dell’hotspot mostrato nei log come {@code wifi=...}.
 * <p>
 * Payload provisioning: vedi {@link #CAMERA_AP_USE_CREATE_QR_PAYLOAD} — la doc Tuya associa
 * {@code createQRCode}/{@code onQRCodeSuccess} al flusso QR; su AP hotspot si può provare solo {@code start()}.
 * <p>
 * Prova A/B senza ricompilare: checkbox {@code cb_ap_use_standard_thing_ap} (solo questa activity) —
 * {@link ActivatorBuilder} + {@link ActivatorModelEnum#THING_AP} + {@code newMultiActivator} vs
 * {@link ThingCameraActivatorBuilder} (default).
 *
 * @author chuanfeng <a href="mailto:developer@tuya.com"/>
 * @since 2021/2/18 9:50 AM
 */
public class DeviceConfigAPActivity extends AppCompatActivity implements View.OnClickListener {

    public static final String TAG = "DeviceConfigAPActivity";
    /** Log unificato per filtrare in logcat: `adb logcat -s TUYA`. L'SDK camera non espone {@code onStep}; usiamo step sintetici. */
    private static final String LOG_TUYA = "TUYA";
    private static final int REQUEST_LOCATION_PERMISSION = 2001;
    /** SSID della rete a cui la camera si collega dopo il pairing (es. LAN “ghost” in questo ambiente). */
    private static final String DEFAULT_TARGET_WIFI_SSID = "ghost";
    private static final String DEFAULT_TARGET_WIFI_PASSWORD = "1234567890";

    public CircularProgressIndicator cpiLoading;
    public Button btnSearch;
    public Button btnApMultiRetry;
    public Button btnExportApDebug;
    private TextView mContentTv;
    private String strSsid;
    private EditText etSsid;
    private EditText etPassword;
    private String strPassword;
    private String mToken;
    /** HomeId usato quando è stato emesso {@link #mToken}; deve coincidere con {@link HomeModel#getCurrentHome} all'avvio activator (ipotesi B). */
    private long mTokenHomeId;
    /** IPC: {@link ThingCameraActivatorBuilder} + {@code newCameraDevActivator}; null se è attivo il path THING_AP. */
    private IThingCameraDevActivator mTuyaActivator;
    /** Pairing AP standard (doc “By Access Point”): {@link ActivatorBuilder} + {@link ActivatorModelEnum#THING_AP}. */
    private IThingActivator mStandardApActivator;
    /** Visibile solo in questa activity: confronto runtime camera activator vs THING_AP. */
    private CheckBox cbApUseStandardThingAp;
    private String lastStep = "n/a";
    private boolean pendingApStart = false;
    private boolean apCallbackReceived = false;
    private boolean waitingForHotspot = false;
    private boolean apFallbackTried = false;
    private String apModeLabel = "AP_SINGLE";
    private int hotspotCheckAttempts = 0;
    /** Polling SSID mentre l'utente passa al hotspot (getConnectionInfo() spesso indietro vs pannello Wi‑Fi). */
    private static final int MAX_HOTSPOT_CHECK_ATTEMPTS = 45;
    /** Attesa dopo primo rilevamento SSID hotspot prima di iniziare il poll aggressivo. */
    private static final long AP_HOTSPOT_SETTLE_MS = 2000L;
    /** Dopo il settle, quante volte rileggere l'SSID prima di arrendersi (~poll * 400ms). */
    private static final int MAX_SETTLE_SSID_POLLS = 35;
    private static final long SETTLE_SSID_POLL_INTERVAL_MS = 400L;
    private int settleSsidPollAttempt = 0;
    /** Passato a {@link #startApActivator} al termine del poll SSID (retry manuale = true). */
    private boolean pendingActivatorUseMulti = false;
    /**
     * {@code true}: come {@link com.tuya.appsdk.sample.device.config.qrcode.QrCodeConfigActivity} — {@code createQRCode()}
     * prima di {@code start()} (payload tipo QR; la doc parla di camera che legge il QR).
     * {@code false}: solo {@code start()} sullo hotspot — per non mescolare con il flusso “in attesa di scansione QR”.
     */
    private static final boolean CAMERA_AP_USE_CREATE_QR_PAYLOAD = false;

    /** Deve coincidere con {@link ThingCameraActivatorBuilder#setTimeOut(int)} (secondi) lato SDK. */
    private static final int AP_SDK_TIMEOUT_SECONDS = 100;
    private static final long AP_PAIRING_TIMEOUT_MS = AP_SDK_TIMEOUT_SECONDS * 1000L;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean timeoutWatchdogArmed = false;
    private long timeoutWatchdogDeadlineMs = 0L;
    private String timeoutWatchdogMode = "AP_SINGLE";
    private int pairingAttemptSeq = 0;
    private final StringBuilder apDebugBuffer = new StringBuilder();
    private final SimpleDateFormat debugTimeFormat = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private boolean autoBootstrapAttempted = false;
    private boolean internetWarningShown = false;
    /** Fires if SDK non risponde entro {@link #AP_PAIRING_TIMEOUT_MS} (AP_SINGLE). */
    private final Runnable apTimeoutFirstRunnable = () -> handleApTimeoutAfterFirstAttempt();
    /** Stessa finestra dopo retry manuale (AP_MULTI). */
    private final Runnable apTimeoutSecondRunnable = () -> handleApTimeoutAfterSecondAttempt();
    private final Runnable hotspotSettleRunnable = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            settleSsidPollAttempt = 0;
            mainHandler.removeCallbacks(hotspotSettlePollRunnable);
            mainHandler.post(hotspotSettlePollRunnable);
        }
    };

    /**
     * Dopo il collegamento all'hotspot, Android spesso espone ancora il vecchio SSID a {@link #getCurrentSsidSafe()}
     * (pannello Wi‑Fi già su SmartLife_* ma API = router). Poll finché l'API allinea o timeout.
     */
    private final Runnable hotspotSettlePollRunnable = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            String ssid = getCurrentSsidSafe();
            logTuyaPairing("ssid-poll-after-hotspot", "#" + settleSsidPollAttempt + " ssid=" + ssid);
            if (isLikelyDeviceHotspot(ssid)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !isWifiTransportConnected()) {
                    markState("hotspot-settle-warn-no-wifi-transport wifi=" + ssid);
                }
                markState("hotspot-settle-done ssid=" + ssid);
                logTuyaPairing("hotspot-api-aligned", ssid);
                startApActivator(ssid, pendingActivatorUseMulti);
                pendingActivatorUseMulti = false;
                return;
            }
            settleSsidPollAttempt++;
            if (settleSsidPollAttempt >= MAX_SETTLE_SSID_POLLS) {
                markState("hotspot-settle-api-stale-lastSsid=" + ssid);
                logTuyaPairing("hotspot-api-stale-abort", "lastSsid=" + ssid);
                pendingApStart = false;
                pendingActivatorUseMulti = false;
                Toast.makeText(DeviceConfigAPActivity.this,
                        "Il sistema segnala ancora \"" + ssid + "\" e non SmartLife_*. Chiudi il pannello Wi‑Fi, attendi \"Connessa\" all'hotspot, poi tocca Search di nuovo.",
                        Toast.LENGTH_LONG
                ).show();
                return;
            }
            mainHandler.postDelayed(this, SETTLE_SSID_POLL_INTERVAL_MS);
        }
    };

    private final Runnable timeoutWatchdogRunnable = new Runnable() {
        @Override
        public void run() {
            if (!timeoutWatchdogArmed || apCallbackReceived) {
                return;
            }
            long now = System.currentTimeMillis();
            if (now >= timeoutWatchdogDeadlineMs) {
                Log.w(TAG, "Watchdog timeout reached for mode=" + timeoutWatchdogMode + ", step=" + lastStep);
                if ("AP_MULTI".equals(timeoutWatchdogMode)) {
                    handleApTimeoutAfterSecondAttempt();
                } else {
                    handleApTimeoutAfterFirstAttempt();
                }
                return;
            }
            long remainingSec = Math.max(1L, (timeoutWatchdogDeadlineMs - now) / 1000L);
            mContentTv.setText("Pairing " + timeoutWatchdogMode + " in progress... " + remainingSec + "s");
            Log.i(TAG, "Watchdog tick attempt#" + pairingAttemptSeq + " mode=" + timeoutWatchdogMode + " remainingSec=" + remainingSec + " lastStep=" + lastStep);
            mainHandler.postDelayed(this, 1000L);
        }
    };

    private void markState(String state) {
        String line = "attempt#" + pairingAttemptSeq + " mode=" + apModeLabel + " state=" + state + " step=" + lastStep + " wifi=" + getCurrentSsidSafe();
        Log.i(TAG, line);
        String ts = debugTimeFormat.format(new Date());
        apDebugBuffer.append(ts).append(" ").append(line).append("\n");
        if (mContentTv != null) {
            mContentTv.setText(line);
        }
    }

    /** Anteprima sicura per log/export (evita stringhe enormi). */
    private static String previewForLog(Object data, int maxLen) {
        if (data == null) {
            return "null";
        }
        String s = String.valueOf(data).replace('\n', ' ').trim();
        if (s.length() > maxLen) {
            return s.substring(0, maxLen) + "...";
        }
        return s;
    }

    /** Solo lunghezza password nei log TUYA (nessun contenuto). */
    private static String passwordMetaForLog(String pwd) {
        if (pwd == null) {
            return "pwdLen=null";
        }
        return "pwdLen=" + pwd.length();
    }

    private void logTuyaPairing(String step, Object data) {
        Log.i(LOG_TUYA, "step=" + step + " data=" + previewForLog(data, 240));
    }

    private void startApMultiRetryNow(String trigger) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        markState("manual-ap-multi-retry:" + trigger);
        if (TextUtils.isEmpty(mToken)) {
            requestTokenAndContinue("manual-ap-multi-retry-no-token", false);
            return;
        }
        pendingActivatorUseMulti = true;
        settleSsidPollAttempt = 0;
        mainHandler.removeCallbacks(hotspotSettlePollRunnable);
        markState("manual-retry-ssid-poll-start");
        mainHandler.post(hotspotSettlePollRunnable);
    }

    private void exportApDebugToClipboard() {
        markState("export-debug");
        String payload = apDebugBuffer.toString();
        if (TextUtils.isEmpty(payload)) {
            payload = "No AP debug events captured yet.";
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard == null) {
            Toast.makeText(this, "Clipboard unavailable", Toast.LENGTH_LONG).show();
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("AP Debug", payload));
        Toast.makeText(this, "AP debug copied to clipboard", Toast.LENGTH_LONG).show();
    }

    /**
     * Token cloud richiede rete con internet; sullo hotspot SmartLife_* spesso fallisce (es. 103).
     */
    private boolean hasValidatedInternet() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Network active = cm.getActiveNetwork();
            if (active == null) {
                return false;
            }
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            if (caps == null) {
                return false;
            }
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                return false;
            }
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        }
        @SuppressLint("MissingPermission")
        NetworkInfo ni = cm.getActiveNetworkInfo();
        return ni != null && ni.isConnected();
    }

    private void requestTokenAndContinue(String trigger, boolean openWifiSettingsAfterToken) {
        markState("token-requested:" + trigger);
        if (!hasLocationPermission()) {
            markState("token-request-blocked:no-location-permission");
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                    REQUEST_LOCATION_PERMISSION
            );
            Toast.makeText(this, "Grant location permission to continue AP pairing", Toast.LENGTH_LONG).show();
            return;
        }
        if (TextUtils.isEmpty(strSsid)) {
            markState("token-request-blocked:ssid-empty");
            Toast.makeText(this, "Wi-Fi SSID is required", Toast.LENGTH_LONG).show();
            return;
        }
        long homeId = HomeModel.getCurrentHome(this);
        if (homeId == 0L) {
            markState("token-request-blocked:home-not-selected");
            Toast.makeText(this, "Please select current home first", Toast.LENGTH_LONG).show();
            return;
        }
        String currentWifi = getCurrentSsidSafe();
        if (isLikelyDeviceHotspot(currentWifi)) {
            markState("token-request-blocked:on-device-hotspot ssid=" + currentWifi);
            Toast.makeText(this,
                    "Connect to internet first (not SmartLife_*), tap Search for token, then switch to device hotspot.",
                    Toast.LENGTH_LONG
            ).show();
            if (!isFinishing() && !isDestroyed()) {
                new AlertDialog.Builder(this)
                        .setTitle("Wrong network for token")
                        .setMessage("You are on " + currentWifi + ".\n\n"
                                + "Get the pairing token while the phone has internet (home Wi‑Fi or mobile data), "
                                + "then connect to SmartLife_* and return here.")
                        .setPositiveButton("Open Wi‑Fi", (d, w) -> onClickSetting())
                        .setNegativeButton("Cancel", null)
                        .show();
            }
            return;
        }
        if (!hasValidatedInternet()) {
            markState("token-request-blocked:no-validated-internet wifi=" + currentWifi);
            Toast.makeText(this,
                    "No validated internet — enable Wi‑Fi/data, then tap Search again.",
                    Toast.LENGTH_LONG
            ).show();
            if (!isFinishing() && !isDestroyed()) {
                new AlertDialog.Builder(this)
                        .setTitle("Internet required")
                        .setMessage("The app needs an internet connection to request the pairing token.\n\n"
                                + "Connect to your router or turn on mobile data, then tap Search.")
                        .setPositiveButton("Open Wi‑Fi", (d, w) -> onClickSetting())
                        .setNegativeButton("Cancel", null)
                        .show();
            }
            return;
        }
        markState("token-precheck-ok internet=validated wifi=" + currentWifi);
        markState("token-request-homeId:" + homeId);
        ThingHomeSdk.getActivatorInstance().getActivatorToken(homeId, new IThingActivatorGetToken() {
            @Override
            public void onSuccess(String token) {
                mToken = token;
                mTokenHomeId = homeId;
                pendingApStart = true;
                apFallbackTried = false;
                markState("token-success:" + trigger + " tokenHomeId=" + homeId);
                Log.i(LOG_TUYA, "step=token-success data=homeId=" + homeId + " trigger=" + trigger);
                if (openWifiSettingsAfterToken) {
                    Toast.makeText(DeviceConfigAPActivity.this,
                            "Connect phone to device hotspot, then return to app",
                            Toast.LENGTH_LONG
                    ).show();
                    onClickSetting();
                } else {
                    maybeStartApPairing();
                }
            }

            @Override
            public void onFailure(String errorCode, String errorMsg) {
                pendingApStart = false;
                markState("token-failed:" + trigger + ":" + errorCode + ":" + errorMsg);
                showPairingReport(
                        "AP Token Failed",
                        "Code: " + errorCode + "\nMessage: " + errorMsg + "\nHomeId: " + homeId + "\nTrigger: " + trigger
                );
            }
        });
    }

    private void handleApTimeoutAfterFirstAttempt() {
        if (apCallbackReceived) {
            return;
        }
        timeoutWatchdogArmed = false;
        mainHandler.removeCallbacks(timeoutWatchdogRunnable);
        Log.w(TAG, "AP timeout in " + apModeLabel + ", will retry with second camera activator attempt after user confirms");
        destroyCurrentActivator();
        cpiLoading.setVisibility(View.GONE);
        btnSearch.setClickable(true);
        apFallbackTried = true;
        if (isFinishing() || isDestroyed()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("AP — first attempt timed out")
                .setMessage(
                        "No response in " + (AP_PAIRING_TIMEOUT_MS / 1000) + "s (Mode: AP_SINGLE).\n"
                                + "Last step: " + lastStep + "\n"
                                + "Current Wi-Fi: " + getCurrentSsidSafe() + "\n\n"
                                + "Se il telefono è già su SmartLife_* (come nei log TUYA), il timeout è probabile lato cloud/device, non SSID.\n\n"
                                + "Prima del 2° tentativo, consigliato: torna al Wi‑Fi con internet → tocca Search per un token nuovo → poi hotspot camera → Riprova.\n\n"
                                + "Oppure riprova subito sullo stesso hotspot (stesso token)."
                )
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Retry pairing (2nd try)", (dialog, which) -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    startApMultiRetryNow("timeout-dialog");
                })
                .show();
    }

    private void handleApTimeoutAfterSecondAttempt() {
        if (apCallbackReceived) {
            return;
        }
        timeoutWatchdogArmed = false;
        mainHandler.removeCallbacks(timeoutWatchdogRunnable);
        cpiLoading.setVisibility(View.GONE);
        btnSearch.setClickable(true);
        destroyCurrentActivator();
        showPairingReport(
                "AP Pairing Timeout",
                "No callback received after both attempts.\nMode: " + apModeLabel + "\nLast step: " + lastStep + "\nCurrent Wi-Fi: " + getCurrentSsidSafe()
                        + "\n\nWi‑Fi hotspot: se i log TUYA mostravano già SmartLife_*, il problema non è la lettura SSID."
                        + "\nProva: reset camera, token fresco (Search da rete con internet), 2.4 GHz per \"ghost\", ticket Tuya con PID e log."
        );
    }

    private void destroyCurrentActivator() {
        if (mTuyaActivator != null) {
            try {
                mTuyaActivator.stop();
            } catch (Exception e) {
                Log.w(TAG, "activator stop", e);
            }
            try {
                mTuyaActivator.onDestroy();
            } catch (Exception e) {
                Log.w(TAG, "activator onDestroy", e);
            }
            mTuyaActivator = null;
        }
        if (mStandardApActivator != null) {
            try {
                mStandardApActivator.stop();
            } catch (Exception e) {
                Log.w(TAG, "standard AP activator stop", e);
            }
            try {
                mStandardApActivator.onDestroy();
            } catch (Exception e) {
                Log.w(TAG, "standard AP activator onDestroy", e);
            }
            mStandardApActivator = null;
        }
    }
    private final Runnable hotspotCheckRunnable = new Runnable() {
        @Override
        public void run() {
            if (!waitingForHotspot || !pendingApStart) {
                return;
            }
            String currentSsid = getCurrentSsidSafe();
            Log.i(TAG, "AP hotspot check #" + hotspotCheckAttempts + " ssid=" + currentSsid);
            if (isLikelyDeviceHotspot(currentSsid)) {
                waitingForHotspot = false;
                pendingActivatorUseMulti = false;
                mainHandler.removeCallbacks(hotspotSettleRunnable);
                mainHandler.removeCallbacks(hotspotSettlePollRunnable);
                markState("hotspot-detected-wait-settle ms=" + AP_HOTSPOT_SETTLE_MS + " ssid=" + currentSsid);
                mainHandler.postDelayed(hotspotSettleRunnable, AP_HOTSPOT_SETTLE_MS);
                return;
            }
            hotspotCheckAttempts++;
            if (hotspotCheckAttempts >= MAX_HOTSPOT_CHECK_ATTEMPTS) {
                waitingForHotspot = false;
                showContinueWithoutHotspotDialog(currentSsid);
                return;
            }
            mainHandler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.device_config_activity);

        Toolbar toolbar = findViewById(R.id.topAppBar);
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        toolbar.setTitle(getString(R.string.device_config_ap_title));

        cpiLoading = findViewById(R.id.cpiLoading);
        btnSearch = findViewById(R.id.btnSearch);
        btnSearch.setOnClickListener(this);
        etSsid = findViewById(R.id.etSsid);
        etPassword = findViewById(R.id.etPassword);
        etSsid.setText(DEFAULT_TARGET_WIFI_SSID);
        etPassword.setText(DEFAULT_TARGET_WIFI_PASSWORD);
        strSsid = DEFAULT_TARGET_WIFI_SSID;
        strPassword = DEFAULT_TARGET_WIFI_PASSWORD;
        btnApMultiRetry = findViewById(R.id.btnApMultiRetry);
        btnExportApDebug = findViewById(R.id.btnExportApDebug);
        btnApMultiRetry.setVisibility(View.VISIBLE);
        btnExportApDebug.setVisibility(View.VISIBLE);
        btnApMultiRetry.setOnClickListener(v -> startApMultiRetryNow("manual-button"));
        btnExportApDebug.setOnClickListener(v -> exportApDebugToClipboard());
        cbApUseStandardThingAp = findViewById(R.id.cb_ap_use_standard_thing_ap);
        if (cbApUseStandardThingAp != null) {
            cbApUseStandardThingAp.setVisibility(View.VISIBLE);
        }
        mContentTv = findViewById(R.id.content_tv);
        mContentTv.setText(getString(R.string.device_config_ap_description));
        markState("screen-ready");
        if (!hasLocationPermission()) {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                    REQUEST_LOCATION_PERMISSION
            );
        }
    }

    @Override
    public void onClick(View v) {
        if (etSsid != null) {
            strSsid = etSsid.getText().toString().trim();
        }
        if (etPassword != null) {
            strPassword = etPassword.getText().toString().trim();
        }
        markState("click:view=" + v.getId());

        if (v.getId() == R.id.btnSearch) {
            if (TextUtils.isEmpty(strSsid)) {
                Toast.makeText(this,
                        "Inserisci SSID e password della rete che la camera deve usare (di solito la LAN 2.4 GHz, non l’hotspot SmartLife_*).",
                        Toast.LENGTH_LONG
                ).show();
                return;
            }
            markState("search-clicked");
            requestTokenAndContinue("search-click", true);


        }

    }

    @Override
    protected void onRestart() {
        super.onRestart();
    }

    @Override
    protected void onResume() {
        super.onResume();
        markState("onResume pending=" + pendingApStart + " watchdog=" + timeoutWatchdogArmed);
        if (!autoBootstrapAttempted
                && !pendingApStart
                && TextUtils.isEmpty(mToken)
                && isLikelyDeviceHotspot(getCurrentSsidSafe())) {
            autoBootstrapAttempted = true;
            markState("auto-bootstrap-blocked:hotspot-no-internet");
            if (!internetWarningShown && !isFinishing() && !isDestroyed()) {
                internetWarningShown = true;
                new AlertDialog.Builder(this)
                        .setTitle("Internet required before AP pairing")
                        .setMessage("You are connected to " + getCurrentSsidSafe() + ".\n\n"
                                + "This hotspot usually has no internet, so token request may fail (code 103).\n"
                                + "First connect phone to internet (router or mobile data), tap Search to get token, then switch back to SmartLife_* hotspot.")
                        .setPositiveButton("Open Wi-Fi settings", (dialog, which) -> onClickSetting())
                        .setNegativeButton("OK", null)
                        .show();
            }
            return;
        }
        if (timeoutWatchdogArmed && !apCallbackReceived && System.currentTimeMillis() >= timeoutWatchdogDeadlineMs) {
            Log.w(TAG, "onResume detected expired watchdog for mode=" + timeoutWatchdogMode + ", forcing timeout outcome");
            if ("AP_MULTI".equals(timeoutWatchdogMode)) {
                handleApTimeoutAfterSecondAttempt();
            } else {
                handleApTimeoutAfterFirstAttempt();
            }
            return;
        }
        // Dopo startApActivator() pendingApStart è false di proposito: evita maybe-start-skip rumoroso a ogni onResume.
        if (timeoutWatchdogArmed && !apCallbackReceived) {
            markState("onResume pairing-active (skip maybe-start)");
            return;
        }
        maybeStartApPairing();
    }

    private void maybeStartApPairing() {
        if (!pendingApStart) {
            markState("maybe-start-skip:pending-false");
            return;
        }
        if (TextUtils.isEmpty(strSsid) || TextUtils.isEmpty(mToken)) {
            pendingApStart = false;
            markState("maybe-start-abort:missing-ssid-or-token");
            return;
        }
        Log.i(TAG, "AP resume: waiting for hotspot before start");
        markState("maybe-start-wait-hotspot");
        waitingForHotspot = true;
        hotspotCheckAttempts = 0;
        mainHandler.removeCallbacks(hotspotCheckRunnable);
        mainHandler.post(hotspotCheckRunnable);
    }

    private boolean verifyTokenHomeAligned() {
        long cur = HomeModel.getCurrentHome(this);
        if (mTokenHomeId == 0L) {
            markState("homeId-check-skip no-tokenHomeId-stored currentHome=" + cur);
            return true;
        }
        if (cur != mTokenHomeId) {
            markState("abort-homeId-mismatch tokenHome=" + mTokenHomeId + " currentHome=" + cur);
            Toast.makeText(this,
                    "La casa selezionata è cambiata rispetto al token. Connettiti al Wi‑Fi con internet e tocca Search di nuovo.",
                    Toast.LENGTH_LONG
            ).show();
            return false;
        }
        markState("homeId-check-ok homeId=" + cur);
        return true;
    }

    /**
     * True se la rete attiva ha trasporto Wi‑Fi connesso (API 23+).
     */
    private boolean isWifiTransportConnected() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return true;
        }
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) {
            return false;
        }
        Network active = cm.getActiveNetwork();
        if (active == null) {
            return false;
        }
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    private void startApActivator(String currentSsid, boolean useMultiActivator) {
        if (!verifyTokenHomeAligned()) {
            pendingApStart = false;
            pendingActivatorUseMulti = false;
            return;
        }
        pendingApStart = false;
        waitingForHotspot = false;
        mainHandler.removeCallbacks(hotspotCheckRunnable);
        mainHandler.removeCallbacks(hotspotSettleRunnable);
        mainHandler.removeCallbacks(hotspotSettlePollRunnable);
        mainHandler.removeCallbacks(apTimeoutFirstRunnable);
        mainHandler.removeCallbacks(apTimeoutSecondRunnable);
        mainHandler.removeCallbacks(timeoutWatchdogRunnable);
        destroyCurrentActivator();

        if (etSsid != null) {
            strSsid = etSsid.getText().toString().trim();
        }
        if (etPassword != null) {
            strPassword = etPassword.getText().toString().trim();
        }
        if (TextUtils.isEmpty(strSsid)) {
            Log.w(TAG, "startApActivator aborted: empty target SSID (home router, not hotspot)");
            Toast.makeText(this,
                    "SSID router mancante: torna indietro, compila SSID/password del Wi‑Fi di casa, poi ripeti.",
                    Toast.LENGTH_LONG
            ).show();
            return;
        }

        boolean useStandardThingAp = cbApUseStandardThingAp != null && cbApUseStandardThingAp.isChecked();
        apModeLabel = useStandardThingAp
                ? (useMultiActivator ? "THING_AP_MULTI" : "THING_AP")
                : (useMultiActivator ? "AP_MULTI" : "AP_SINGLE");
        pairingAttemptSeq++;
        Log.i(TAG, "Starting activator mode=" + apModeLabel + ", phoneWifi=" + currentSsid + ", targetSsid=" + strSsid
                + " standardTHING_AP=" + useStandardThingAp);
        Toast.makeText(this, "Starting AP pairing...", Toast.LENGTH_SHORT).show();
        //Show loading progress, disable btnSearch clickable
        btnSearch.setClickable(false);
        apCallbackReceived = false;
        lastStep = "starting";
        timeoutWatchdogMode = apModeLabel;
        timeoutWatchdogDeadlineMs = System.currentTimeMillis() + AP_PAIRING_TIMEOUT_MS;
        timeoutWatchdogArmed = true;
        markState("starting");
        markState("activator-target targetSsid=" + strSsid + " pwdLen=" + (strPassword == null ? 0 : strPassword.length()));

        cpiLoading.setVisibility(View.VISIBLE);
        cpiLoading.setIndeterminate(true);

        if (useStandardThingAp) {
            buildAndStartStandardThingAp(currentSsid, useMultiActivator);
            return;
        }

        ThingCameraActivatorBuilder camBuilder = new ThingCameraActivatorBuilder()
                .setToken(mToken)
                .setPassword(strPassword)
                .setTimeOut(AP_SDK_TIMEOUT_SECONDS)
                .setContext(DeviceConfigAPActivity.this)
                .setSsid(strSsid)
                .setListener(new IThingSmartCameraActivatorListener() {
                    @Override
                    public void onQRCodeSuccess(String qrcodeUrl) {
                        lastStep = "qrcode-ready";
                        logTuyaPairing("onQRCodeSuccess", qrcodeUrl);
                        Log.d(TAG, "onQRCodeSuccess (provisioning payload): " + qrcodeUrl);
                        markState("qrcode-payload-ready");
                    }

                    @Override
                    public void onError(String errorCode, String errorMsg) {
                        apCallbackReceived = true;
                        timeoutWatchdogArmed = false;
                        mainHandler.removeCallbacks(apTimeoutFirstRunnable);
                        mainHandler.removeCallbacks(apTimeoutSecondRunnable);
                        mainHandler.removeCallbacks(timeoutWatchdogRunnable);
                        String msgSafe = errorMsg == null ? "" : errorMsg.replace('\n', ' ').trim();
                        logTuyaPairing("onError", "code=" + errorCode + " msg=" + msgSafe + " lastStep=" + lastStep);
                        Log.e(TAG, "Camera AP onError errorCode=" + errorCode + " errorMsg=" + msgSafe + " lastStep=" + lastStep);
                        // 1006 = pairing task timed out (Tuya Smart App SDK error codes)
                        markState("error:" + errorCode + " msg=" + msgSafe);
                        cpiLoading.setVisibility(View.GONE);
                        btnSearch.setClickable(true);
                        showPairingReport(
                                "AP Pairing Failed",
                                "Activator: camera IPC\nMode: " + apModeLabel + "\nCode: " + errorCode + "\nMessage: " + errorMsg + "\nLast step: " + lastStep
                        );
                        Toast.makeText(DeviceConfigAPActivity.this,
                                "Activate error-->" + errorMsg,
                                Toast.LENGTH_LONG
                        ).show();

                    }

                    @Override
                    public void onActiveSuccess(DeviceBean devResp) {
                        apCallbackReceived = true;
                        timeoutWatchdogArmed = false;
                        mainHandler.removeCallbacks(apTimeoutFirstRunnable);
                        mainHandler.removeCallbacks(apTimeoutSecondRunnable);
                        mainHandler.removeCallbacks(timeoutWatchdogRunnable);
                        cpiLoading.setVisibility(View.GONE);
                        btnSearch.setClickable(true);

                        logTuyaPairing("onActiveSuccess", "devId=" + devResp.getDevId()
                                + " name=" + devResp.getName() + " lastStep=" + lastStep);
                        Log.i(TAG, "Camera AP onActiveSuccess devId=" + devResp.getDevId()
                                + " name=" + devResp.getName() + " lastStep=" + lastStep);
                        markState("success devId=" + devResp.getDevId());
                        showPairingReport(
                                "AP Pairing Success",
                                "Activator: camera IPC\nMode: " + apModeLabel + "\nDevice: " + devResp.getName() + "\nDevId: " + devResp.getDevId() + "\nLast step: " + lastStep
                        );
                        Toast.makeText(DeviceConfigAPActivity.this,
                                "Activate success: " + devResp.getName(),
                                Toast.LENGTH_LONG
                        ).show();

                        finish();
                    }
                });

        mTuyaActivator = ThingHomeSdk.getActivatorInstance().newCameraDevActivator(camBuilder);
        markState("camera-activator-created");
        logTuyaPairing("newCameraDevActivator", "mode=" + apModeLabel + " phoneWifi=" + currentSsid);
        if (mTuyaActivator == null) {
            cpiLoading.setVisibility(View.GONE);
            btnSearch.setClickable(true);
            timeoutWatchdogArmed = false;
            mainHandler.removeCallbacks(timeoutWatchdogRunnable);
            markState("activator-null");
            showPairingReport(
                    "AP Activator Error",
                    "Mode: " + apModeLabel + "\nActivator is null.\nCurrent Wi-Fi: " + currentSsid
            );
            return;
        }

        if (CAMERA_AP_USE_CREATE_QR_PAYLOAD) {
            try {
                mTuyaActivator.createQRCode();
                markState("createQRCode-called");
                logTuyaPairing("createQRCode", "ok mode=" + apModeLabel);
            } catch (Exception e) {
                logTuyaPairing("createQRCode", "exception " + e.getMessage());
                Log.e(TAG, "createQRCode exception mode=" + apModeLabel, e);
                cpiLoading.setVisibility(View.GONE);
                btnSearch.setClickable(true);
                timeoutWatchdogArmed = false;
                mainHandler.removeCallbacks(apTimeoutFirstRunnable);
                mainHandler.removeCallbacks(apTimeoutSecondRunnable);
                mainHandler.removeCallbacks(timeoutWatchdogRunnable);
                markState("createQRCode-exception");
                showPairingReport(
                        "AP Activator Error",
                        "Mode: " + apModeLabel + "\ncreateQRCode failed: " + e.getMessage()
                );
                return;
            }
        } else {
            markState("createQRCode-skipped socket-ap flow");
            logTuyaPairing("createQRCode", "skipped CAMERA_AP_USE_CREATE_QR_PAYLOAD=false");
        }
        try {
            mTuyaActivator.start();
            logTuyaPairing("activator.start", "called mode=" + apModeLabel);
            logTuyaPairing("activator.start.context",
                    "mode=" + apModeLabel
                            + " phoneWifi=" + currentSsid
                            + " targetSsid=" + strSsid
                            + " " + passwordMetaForLog(strPassword)
                            + " sdkTimeoutSec=" + AP_SDK_TIMEOUT_SECONDS
                            + " createQR=" + CAMERA_AP_USE_CREATE_QR_PAYLOAD);
        } catch (Exception e) {
            logTuyaPairing("activator.start", "exception " + e.getMessage());
            Log.e(TAG, "Activator start exception mode=" + apModeLabel, e);
            cpiLoading.setVisibility(View.GONE);
            btnSearch.setClickable(true);
            timeoutWatchdogArmed = false;
            mainHandler.removeCallbacks(apTimeoutFirstRunnable);
            mainHandler.removeCallbacks(apTimeoutSecondRunnable);
            mainHandler.removeCallbacks(timeoutWatchdogRunnable);
            markState("start-exception");
            showPairingReport(
                    "AP Activator Exception",
                    "Mode: " + apModeLabel + "\nException: " + e.getClass().getSimpleName() + "\nMessage: " + e.getMessage()
            );
            return;
        }
        markState("start-called");
        if (useMultiActivator) {
            mainHandler.postDelayed(apTimeoutSecondRunnable, AP_PAIRING_TIMEOUT_MS);
        } else {
            mainHandler.postDelayed(apTimeoutFirstRunnable, AP_PAIRING_TIMEOUT_MS);
        }
        mainHandler.post(timeoutWatchdogRunnable);

    }

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isLikelyDeviceHotspot(String ssid) {
        if (TextUtils.isEmpty(ssid) || "unknown".equalsIgnoreCase(ssid) || "<unknown ssid>".equalsIgnoreCase(ssid)) {
            return false;
        }
        return ssid.startsWith("SmartLife") || ssid.startsWith("SL-");
    }

    private void showContinueWithoutHotspotDialog(String currentSsid) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Device hotspot not detected")
                .setMessage("Detected Wi-Fi: " + currentSsid + "\nAP pairing expects SmartLife_* hotspot.\n\n"
                        + "Continue: l'app attende finché il sistema segnala SmartLife_* (il pannello Wi‑Fi può essere già connesso ma l'API è in ritardo).")
                .setNegativeButton("Back", null)
                .setPositiveButton("Continue", (dialog, which) -> {
                    pendingActivatorUseMulti = false;
                    settleSsidPollAttempt = 0;
                    mainHandler.removeCallbacks(hotspotSettlePollRunnable);
                    markState("dialog-continue-hotspot-poll");
                    logTuyaPairing("continue-without-hotspot-ui", "poll for SmartLife API");
                    mainHandler.post(hotspotSettlePollRunnable);
                })
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        //Exit the page to destroy some cache data and monitoring data.
        waitingForHotspot = false;
        mainHandler.removeCallbacks(apTimeoutFirstRunnable);
        mainHandler.removeCallbacks(apTimeoutSecondRunnable);
        mainHandler.removeCallbacks(hotspotCheckRunnable);
        mainHandler.removeCallbacks(hotspotSettleRunnable);
        mainHandler.removeCallbacks(hotspotSettlePollRunnable);
        mainHandler.removeCallbacks(timeoutWatchdogRunnable);
        timeoutWatchdogArmed = false;
        destroyCurrentActivator();
        pendingApStart = false;
        pendingActivatorUseMulti = false;
    }

    /**
     *
     * wifi setting
     */
    private void onClickSetting() {
        // Prefer inline Wi-Fi panel (Android 10+) to keep user in the same flow/activity.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent panelIntent = new Intent(Settings.Panel.ACTION_WIFI);
            if (panelIntent.resolveActivity(getPackageManager()) != null) {
                startActivity(panelIntent);
                return;
            }
        }
        Intent wifiSettingsIntent = new Intent("android.settings.WIFI_SETTINGS");
        if (null != wifiSettingsIntent.resolveActivity(getPackageManager())) {
            startActivity(wifiSettingsIntent);
        } else {
            wifiSettingsIntent = new Intent(Settings.ACTION_WIFI_SETTINGS);
            if (null != wifiSettingsIntent.resolveActivity(getPackageManager())) {
                startActivity(wifiSettingsIntent);
            }
        }
    }

    private void showPairingReport(String title, String message) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    /**
     * Stesso flusso di {@link com.tuya.appsdk.sample.device.config.ez.DeviceConfigEZActivity} ma con
     * {@link ActivatorModelEnum#THING_AP} e {@code newMultiActivator} (doc pairing “By Access Point”).
     */
    private void buildAndStartStandardThingAp(String currentSsid, boolean useMultiActivator) {
        ActivatorBuilder builder = new ActivatorBuilder()
                .setSsid(strSsid)
                .setContext(DeviceConfigAPActivity.this)
                .setPassword(strPassword)
                .setActivatorModel(ActivatorModelEnum.THING_AP)
                .setTimeOut(AP_SDK_TIMEOUT_SECONDS)
                .setToken(mToken)
                .setListener(new IThingSmartActivatorListener() {
                    @Override
                    public void onError(String errorCode, String errorMsg) {
                        apCallbackReceived = true;
                        timeoutWatchdogArmed = false;
                        mainHandler.removeCallbacks(apTimeoutFirstRunnable);
                        mainHandler.removeCallbacks(apTimeoutSecondRunnable);
                        mainHandler.removeCallbacks(timeoutWatchdogRunnable);
                        String msgSafe = errorMsg == null ? "" : errorMsg.replace('\n', ' ').trim();
                        logTuyaPairing("onError", "activator=THING_AP code=" + errorCode + " msg=" + msgSafe + " lastStep=" + lastStep);
                        Log.e(TAG, "Standard THING_AP onError code=" + errorCode + " msg=" + msgSafe + " lastStep=" + lastStep);
                        markState("error:" + errorCode + " msg=" + msgSafe);
                        cpiLoading.setVisibility(View.GONE);
                        btnSearch.setClickable(true);
                        showPairingReport(
                                "AP Pairing Failed (THING_AP)",
                                "Activator: ActivatorBuilder + THING_AP + newMultiActivator\nMode: " + apModeLabel
                                        + "\nCode: " + errorCode + "\nMessage: " + errorMsg + "\nLast step: " + lastStep
                        );
                        Toast.makeText(DeviceConfigAPActivity.this,
                                "Activate error-->" + errorMsg,
                                Toast.LENGTH_LONG
                        ).show();
                    }

                    @Override
                    public void onActiveSuccess(DeviceBean devResp) {
                        apCallbackReceived = true;
                        timeoutWatchdogArmed = false;
                        mainHandler.removeCallbacks(apTimeoutFirstRunnable);
                        mainHandler.removeCallbacks(apTimeoutSecondRunnable);
                        mainHandler.removeCallbacks(timeoutWatchdogRunnable);
                        cpiLoading.setVisibility(View.GONE);
                        btnSearch.setClickable(true);
                        logTuyaPairing("onActiveSuccess", "activator=THING_AP devId=" + devResp.getDevId()
                                + " name=" + devResp.getName() + " lastStep=" + lastStep);
                        Log.i(TAG, "Standard THING_AP onActiveSuccess devId=" + devResp.getDevId()
                                + " name=" + devResp.getName());
                        markState("success devId=" + devResp.getDevId());
                        showPairingReport(
                                "AP Pairing Success (THING_AP)",
                                "Activator: ActivatorBuilder + THING_AP\nMode: " + apModeLabel
                                        + "\nDevice: " + devResp.getName() + "\nDevId: " + devResp.getDevId()
                                        + "\nLast step: " + lastStep
                        );
                        Toast.makeText(DeviceConfigAPActivity.this,
                                "Activate success: " + devResp.getName(),
                                Toast.LENGTH_LONG
                        ).show();
                        finish();
                    }

                    @Override
                    public void onStep(String step, Object data) {
                        lastStep = step;
                        logTuyaPairing("onStep", "THING_AP step=" + step + " data=" + previewForLog(data, 160));
                        Log.i(TAG, "Standard THING_AP onStep " + step + " --> " + data);
                        markState("thing-ap-step:" + step);
                    }
                });

        mStandardApActivator = ThingHomeSdk.getActivatorInstance().newMultiActivator(builder);
        markState("standard-THING_AP-activator-created");
        logTuyaPairing("newMultiActivator", "THING_AP mode=" + apModeLabel + " phoneWifi=" + currentSsid);
        if (mStandardApActivator == null) {
            cpiLoading.setVisibility(View.GONE);
            btnSearch.setClickable(true);
            timeoutWatchdogArmed = false;
            mainHandler.removeCallbacks(timeoutWatchdogRunnable);
            markState("standard-activator-null");
            showPairingReport(
                    "AP Activator Error",
                    "Mode: " + apModeLabel + "\nnewMultiActivator(THING_AP) returned null.\nCurrent Wi-Fi: " + currentSsid
            );
            return;
        }
        try {
            mStandardApActivator.start();
            logTuyaPairing("activator.start", "path=THING_AP mode=" + apModeLabel);
            logTuyaPairing("activator.start.context",
                    "path=THING_AP mode=" + apModeLabel
                            + " phoneWifi=" + currentSsid
                            + " targetSsid=" + strSsid
                            + " " + passwordMetaForLog(strPassword)
                            + " sdkTimeoutSec=" + AP_SDK_TIMEOUT_SECONDS);
        } catch (Exception e) {
            logTuyaPairing("activator.start", "THING_AP exception " + e.getMessage());
            Log.e(TAG, "Standard THING_AP start exception mode=" + apModeLabel, e);
            cpiLoading.setVisibility(View.GONE);
            btnSearch.setClickable(true);
            timeoutWatchdogArmed = false;
            mainHandler.removeCallbacks(apTimeoutFirstRunnable);
            mainHandler.removeCallbacks(apTimeoutSecondRunnable);
            mainHandler.removeCallbacks(timeoutWatchdogRunnable);
            markState("start-exception-THING_AP");
            showPairingReport(
                    "AP Activator Exception (THING_AP)",
                    "Mode: " + apModeLabel + "\nException: " + e.getClass().getSimpleName() + "\nMessage: " + e.getMessage()
            );
            return;
        }
        markState("start-called-THING_AP");
        if (useMultiActivator) {
            mainHandler.postDelayed(apTimeoutSecondRunnable, AP_PAIRING_TIMEOUT_MS);
        } else {
            mainHandler.postDelayed(apTimeoutFirstRunnable, AP_PAIRING_TIMEOUT_MS);
        }
        mainHandler.post(timeoutWatchdogRunnable);
    }

    private String getCurrentSsidSafe() {
        try {
            WifiManager wifiManager = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wifiManager == null || wifiManager.getConnectionInfo() == null || wifiManager.getConnectionInfo().getSSID() == null) {
                return "unknown";
            }
            String ssid = wifiManager.getConnectionInfo().getSSID();
            if (ssid.startsWith("\"") && ssid.endsWith("\"") && ssid.length() >= 2) {
                ssid = ssid.substring(1, ssid.length() - 1);
            }
            return ssid;
        } catch (Exception e) {
            return "unknown";
        }
    }
}