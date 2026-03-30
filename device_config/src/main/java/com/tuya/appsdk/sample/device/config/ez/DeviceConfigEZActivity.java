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

package com.tuya.appsdk.sample.device.config.ez;

import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.tuya.appsdk.sample.device.config.R;
import com.tuya.appsdk.sample.resource.HomeModel;
import com.thingclips.smart.home.sdk.ThingHomeSdk;
import com.thingclips.smart.home.sdk.builder.ActivatorBuilder;
import com.thingclips.smart.sdk.api.IThingActivator;
import com.thingclips.smart.sdk.api.IThingActivatorGetToken;
import com.thingclips.smart.sdk.api.IThingSmartActivatorListener;
import com.thingclips.smart.sdk.bean.DeviceBean;
import com.thingclips.smart.sdk.enums.ActivatorModelEnum;

/**
 * Device Configuration EZ Mode Sample
 *
 * @author chuanfeng <a href="mailto:developer@tuya.com"/>
 * @since 2021/2/18 11:20 AM
 */
public class DeviceConfigEZActivity extends AppCompatActivity implements View.OnClickListener {
    public static final String TAG = "DeviceConfigEZ";

    public CircularProgressIndicator cpiLoading;
    public Button btnSearch;
    private TextView mContentTv;
    private String lastStep = "n/a";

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
        toolbar.setTitle(getString(R.string.device_config_ez_title));

        cpiLoading = findViewById(R.id.cpiLoading);
        btnSearch = findViewById(R.id.btnSearch);
        btnSearch.setOnClickListener(this);
        mContentTv=findViewById(R.id.content_tv);
        mContentTv.setText(getString(R.string.device_config_ez_description));
    }

    @Override
    public void onClick(View v) {
        EditText etSsid = findViewById(R.id.etSsid);
        String strSsid = etSsid.getText().toString().trim();
        EditText etPassword = findViewById(R.id.etPassword);
        String strPassword = etPassword.getText().toString().trim();

        if (v.getId() == R.id.btnSearch) {
            if (strSsid.isEmpty()) {
                Toast.makeText(this, "Wi-Fi SSID is required", Toast.LENGTH_LONG).show();
                return;
            }
            long homeId = HomeModel.getCurrentHome(this);
            if (homeId == 0L) {
                Toast.makeText(this, "Please select current home first", Toast.LENGTH_LONG).show();
                return;
            }
            Log.i(TAG, "EZ start: homeId=" + homeId + ", ssid=" + strSsid);

            // Get Network Configuration Token
            ThingHomeSdk.getActivatorInstance().getActivatorToken(homeId,
                    new IThingActivatorGetToken() {
                        @Override
                        public void onSuccess(String token) {
                            Log.i(TAG, "EZ token received: homeId=" + homeId);
                            // Start network configuration -- EZ mode
                            ActivatorBuilder builder = new ActivatorBuilder()
                                    .setSsid(strSsid)
                                    .setContext(v.getContext())
                                    .setPassword(strPassword)
                                    .setActivatorModel(ActivatorModelEnum.THING_EZ)
                                    .setTimeOut(100)
                                    .setToken(token)
                                    .setListener(new IThingSmartActivatorListener() {
                                        @Override
                                        public void onError(String errorCode, String errorMsg) {
                                            Log.e(TAG, "EZ activate error: code=" + errorCode + ", msg=" + errorMsg);
                                            cpiLoading.setVisibility(View.GONE);
                                            btnSearch.setClickable(true);
                                            showPairingReport(
                                                    "EZ Pairing Failed",
                                                    "Code: " + errorCode + "\nMessage: " + errorMsg + "\nLast step: " + lastStep
                                            );
                                            Toast.makeText(DeviceConfigEZActivity.this,
                                                    "Activate error-->" + errorMsg,
                                                    Toast.LENGTH_LONG
                                            ).show();

                                        }

                                        @Override
                                        public void onActiveSuccess(DeviceBean devResp) {
                                            cpiLoading.setVisibility(View.GONE);

                                            Log.i(TAG, "EZ activate success: devId=" + devResp.getDevId() + ", name=" + devResp.getName() + ", homeId=" + homeId);
                                            showPairingReport(
                                                    "EZ Pairing Success",
                                                    "Device: " + devResp.getName() + "\nDevId: " + devResp.getDevId() + "\nHomeId: " + homeId + "\nLast step: " + lastStep
                                            );
                                            Toast.makeText(DeviceConfigEZActivity.this,
                                                    "Activate success: " + devResp.getName(),
                                                    Toast.LENGTH_LONG
                                            ).show();

                                            finish();
                                        }

                                        @Override
                                        public void onStep(String step, Object data) {
                                            lastStep = step;
                                            Log.i(TAG, "EZ step: " + step + " --> " + data);
                                        }
                                    });

                            IThingActivator mTuyaActivator =
                                    ThingHomeSdk.getActivatorInstance().newMultiActivator(builder);

                            //Start configuration
                            mTuyaActivator.start();

                            //Show loading progress, disable btnSearch clickable
                            cpiLoading.setVisibility(View.VISIBLE);
                            btnSearch.setClickable(false);

                            //Stop configuration
//                                mTuyaActivator.stop()
                            //Exit the page to destroy some cache data and monitoring data.
//                                mTuyaActivator.onDestroy()
                        }


                        @Override
                        public void onFailure(String errorCode, String errorMsg) {
                            Log.e(TAG, "EZ token failure: code=" + errorCode + ", msg=" + errorMsg + ", homeId=" + homeId);
                            showPairingReport(
                                    "EZ Token Failed",
                                    "Code: " + errorCode + "\nMessage: " + errorMsg + "\nHomeId: " + homeId
                            );
                            Toast.makeText(DeviceConfigEZActivity.this,
                                    "Get token failed --> " + errorMsg,
                                    Toast.LENGTH_LONG
                            ).show();
                        }
                    });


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
}