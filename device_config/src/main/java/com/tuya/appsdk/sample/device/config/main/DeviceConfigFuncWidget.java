/*
 * Scope roulette: solo EZ, AP, QR dispositivo (per aggiungere camera — PROCESSO_OPERATIVO_TUYA_VIDEO).
 * BLE, ZigBee, Mesh, QR generico rimossi dall'UI.
 */

package com.tuya.appsdk.sample.device.config.main;

import android.content.Context;
import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Toast;

import com.tuya.appsdk.sample.device.config.R;
import com.tuya.appsdk.sample.device.config.ap.DeviceConfigAPActivity;
import com.tuya.appsdk.sample.device.config.ez.DeviceConfigEZActivity;
import com.tuya.appsdk.sample.device.config.scan.DeviceConfigQrCodeDeviceActivity;
import com.tuya.appsdk.sample.resource.HomeModel;

public class DeviceConfigFuncWidget {
    public final View render(Context context) {
        View rootView = LayoutInflater.from(context).inflate(R.layout.device_config_view_func, null, false);
        initView(rootView);
        return rootView;
    }

    private void initView(View rootView) {
        setClickListener(rootView, R.id.tvEzMode, DeviceConfigEZActivity.class);
        setClickListener(rootView, R.id.tvApMode, DeviceConfigAPActivity.class);
        setClickListener(rootView, R.id.tv_qrcode_subDevice, DeviceConfigQrCodeDeviceActivity.class);

        // Scope roulette: nascondi BLE, ZigBee, Mesh, QR generico
        rootView.findViewById(R.id.tv_ble).setVisibility(View.GONE);
        rootView.findViewById(R.id.tv_zigBee_gateway).setVisibility(View.GONE);
        rootView.findViewById(R.id.tv_zigBee_subDevice).setVisibility(View.GONE);
        rootView.findViewById(R.id.tv_mesh).setVisibility(View.GONE);
        rootView.findViewById(R.id.tv_qr_code).setVisibility(View.GONE);
    }

    private void setClickListener(View rootView, int viewId, Class<?> activityClass) {
        rootView.findViewById(viewId).setOnClickListener(v -> {
            if (HomeModel.getCurrentHome(v.getContext()) == 0) {
                Toast.makeText(
                        v.getContext(),
                        v.getContext().getString(R.string.home_current_home_tips),
                        Toast.LENGTH_LONG
                ).show();
            } else {
                v.getContext().startActivity(new Intent(v.getContext(), activityClass));
            }
        });
    }
}