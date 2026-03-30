/*
 * The MIT License (MIT)
 *
 * Copyright (c) 2014-2021 Tuya Inc.
 */

package com.tuya.appsdk.sample.main;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.tuya.appsdk.sample.R;
import com.tuya.appsdk.sample.resource.HomeModel;

import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

/**
 * Diagnostica per parità con Smart Life: package, SHA firma (console Tuya), home corrente, checklist test.
 */
public final class TuyaPairingDiagnosticsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_tuya_pairing_diagnostics);

        TextView tvReport = findViewById(R.id.tv_diagnostics_report);
        Button btnCopy = findViewById(R.id.btn_copy_diagnostics);

        String report = buildReport();
        tvReport.setText(report);

        btnCopy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Tuya diagnostics", report));
                Toast.makeText(this, R.string.tuya_diag_copied, Toast.LENGTH_SHORT).show();
            }
        });

        ScrollView sv = findViewById(R.id.sv_diagnostics);
        sv.post(() -> sv.fullScroll(ScrollView.FOCUS_UP));
    }

    private String buildReport() {
        String pkg = getPackageName();
        StringBuilder sb = new StringBuilder();

        sb.append("=== Identity (Tuya IoT console) ===\n");
        sb.append("packageName: ").append(pkg).append("\n");
        sb.append("versionName: ").append(getVersionNameSafe()).append("\n");
        sb.append("SDK_INT: ").append(Build.VERSION.SDK_INT).append("\n\n");

        sb.append("=== App key (manifest meta-data) ===\n");
        sb.append(maskAppKey(readMetaDataString("THING_SMART_APPKEY"))).append("\n\n");

        sb.append("=== Signing certificate (register SHA256 on Tuya) ===\n");
        try {
            List<String> sha256List = collectCertShaHex("SHA-256");
            List<String> sha1List = collectCertShaHex("SHA-1");
            if (sha256List.isEmpty()) {
                sb.append("(could not read signatures)\n");
            } else {
                for (int i = 0; i < sha256List.size(); i++) {
                    sb.append("SHA256[").append(i).append("]: ").append(sha256List.get(i)).append("\n");
                }
                for (int i = 0; i < sha1List.size(); i++) {
                    sb.append("SHA1[").append(i).append("]: ").append(sha1List.get(i)).append("\n");
                }
            }
        } catch (Exception e) {
            sb.append("Error: ").append(e.getMessage()).append("\n");
        }
        sb.append("\n");

        long homeId = HomeModel.getCurrentHome(this);
        sb.append("=== Current home (app) ===\n");
        sb.append("HomeModel currentHomeId: ").append(homeId == 0L ? "(not set)" : String.valueOf(homeId)).append("\n\n");

        sb.append(getString(R.string.tuya_diag_checklist));

        return sb.toString();
    }

    private String getVersionNameSafe() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "n/a";
        } catch (PackageManager.NameNotFoundException e) {
            return "n/a";
        }
    }

    private String readMetaDataString(String name) {
        try {
            ApplicationInfo ai = getPackageManager().getApplicationInfo(getPackageName(), PackageManager.GET_META_DATA);
            if (ai.metaData != null) {
                Object v = ai.metaData.get(name);
                if (v != null) {
                    return String.valueOf(v);
                }
            }
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        return "";
    }

    /** Mostra solo inizio/fine per non esporre la chiave intera negli screenshot. */
    private String maskAppKey(String key) {
        if (TextUtils.isEmpty(key)) {
            return "THING_SMART_APPKEY: (missing — check local.properties appKey + rebuild)";
        }
        if (key.length() <= 8) {
            return "THING_SMART_APPKEY: " + key;
        }
        return "THING_SMART_APPKEY: " + key.substring(0, 4) + "…" + key.substring(key.length() - 4)
                + " (length=" + key.length() + ")";
    }

    private List<String> collectCertShaHex(String algorithm) throws Exception {
        List<String> out = new ArrayList<>();
        Signature[] sigs = getSignaturesCompat();
        if (sigs == null) {
            return out;
        }
        CertificateFactory cf = CertificateFactory.getInstance("X509");
        MessageDigest md = MessageDigest.getInstance(algorithm);
        for (Signature sig : sigs) {
            X509Certificate cert = (X509Certificate) cf.generateCertificate(
                    new java.io.ByteArrayInputStream(sig.toByteArray()));
            byte[] hash = md.digest(cert.getEncoded());
            out.add(bytesToHex(hash));
        }
        return out;
    }

    private Signature[] getSignaturesCompat() throws PackageManager.NameNotFoundException {
        PackageManager pm = getPackageManager();
        String pkg = getPackageName();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
            SigningInfo si = pi.signingInfo;
            if (si != null) {
                Signature[] apk = si.getApkContentsSigners();
                if (apk != null && apk.length > 0) {
                    return apk;
                }
                Signature[] hist = si.getSigningCertificateHistory();
                if (hist != null && hist.length > 0) {
                    return hist;
                }
            }
            return null;
        }
        @SuppressWarnings("deprecation")
        PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
        return pi.signatures;
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }
}
