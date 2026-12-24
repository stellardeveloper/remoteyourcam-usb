/*	 Copyright 2026 by Dr. W. Strickling
 * Library for interacting with Sony cameras via PTP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.remoteyourcam.usb.ptp.commands.sony;

import android.util.Log;

import com.remoteyourcam.usb.AppConfig;
import com.remoteyourcam.usb.ptp.PtpCamera;
import com.remoteyourcam.usb.ptp.PtpConstants;
import com.remoteyourcam.usb.ptp.SonyCamera;
import com.remoteyourcam.usb.ptp.commands.Command;
import com.remoteyourcam.usb.ptp.model.DevicePropDesc;

import java.nio.ByteBuffer;

/**
 * Queries Sony's SDIO_GetDevicePropDesc (0x9203) to retrieve property description
 * and current value for a given Sony device property, logs the current value to logcat,
 * and optionally performs step-up (0x01) or step-down (0xFF) adjustments for testAperture.
 */
public class SonyGetDevicePropDescCommand extends Command {

    private final String TAG = SonyGetDevicePropDescCommand.class.getSimpleName();
    private final int property;
    private final Integer targetValue;
    private DevicePropDesc devicePropDesc;

    public SonyGetDevicePropDescCommand(PtpCamera camera, int property) {
        super(camera);
        this.property = property;
        this.targetValue = null;
    }

    public SonyGetDevicePropDescCommand(PtpCamera camera, int property, int targetValue) {
        super(camera);
        this.property = property;
        this.targetValue = targetValue;
    }

    @Override
    public void encodeCommand(ByteBuffer b) {
        encodeCommand(b, SonyCamera.PTP_OC_SONY_SDIO_GET_DEVICE_PROP_DESC, property);
    }

    @Override
    protected void decodeData(ByteBuffer b, int length) {
        if (b != null && length > 2) {
            // Skip 2 prefix bytes (0xC8 0x00) specific to Sony GetDevicePropdesc (0x9203)
            b.getShort();
            devicePropDesc = new DevicePropDesc(b, length - 2);
        } else if (b != null && length > 0) {
            devicePropDesc = new DevicePropDesc(b, length);
        }
    }

    @Override
    public void exec(PtpCamera.IO io) {
        io.handleCommand(this);
        if (responseCode == PtpConstants.Response.DeviceBusy) {
            camera.onDeviceBusy(this, true);
            return;
        }
        if (responseCode == PtpConstants.Response.Ok && devicePropDesc != null) {
            Log.i(TAG, String.format("SonyGetDevicePropDescCommand: Property 0x%04X current value = %d (f/%.2f)",
                    property, devicePropDesc.currentValue, devicePropDesc.currentValue / 100.0));
            camera.onPropertyDescChanged(property, devicePropDesc);
            camera.onPropertyChanged(property, devicePropDesc.currentValue);

            if (targetValue != null && camera instanceof SonyCamera) {
                SonyCamera sonyCamera = (SonyCamera) camera;
                if (devicePropDesc.currentValue != targetValue) {
                    int step = (targetValue > devicePropDesc.currentValue) ? 0x01 : 0xFF;
                    Log.i(TAG, String.format("Sony step adjustment for Property 0x%04X: current=%d, target=%d, step=0x%02X",
                            property, devicePropDesc.currentValue, targetValue, step));
                    sonyCamera.enqueue(new SonySdioSetExtDevicePropValueCommand(sonyCamera, property, step), 0);
                }
            }
        } else {
            if (AppConfig.LOG_COMMANDS) {
                Log.w(TAG, String.format("SonyGetDevicePropDescCommand failed for 0x%04X, response=0x%04X", property, responseCode));
            }
        }
    }

    public DevicePropDesc getDevicePropDesc() {
        return devicePropDesc;
    }
}
