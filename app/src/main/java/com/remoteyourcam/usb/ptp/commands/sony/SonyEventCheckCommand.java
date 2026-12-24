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
import com.remoteyourcam.usb.ptp.PtpUsbService;
import com.remoteyourcam.usb.ptp.SonyCamera;
import com.remoteyourcam.usb.ptp.commands.Command;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Polls Sony camera events / property updates when interrupt/event polling is driven
 * by queueEventCheck() in SonyCamera.
 *
 * Adjust the operation code and payload parser to match your target Sony body
 * and how your PtpCamera event loop dispatches events.
 */
public class SonyEventCheckCommand extends Command {
    private final String TAG = SonyEventCheckCommand.class.getSimpleName();

    public SonyEventCheckCommand(PtpCamera camera) {
        super(camera);
//        if (AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyEventCheckCommand inititator");
    }

    @Override
    public void encodeCommand(ByteBuffer b) {
        // Depending on Sony firmware/protocol, event polling may use SDIO_GET_ALL_EXT_DEVICE_PROP_INFO
        // or a dedicated Sony event/get-event opcode; verify against libgphoto2's ptp2 driver.
        encodeCommand(b, SonyCamera.PTP_OC_SONY_SDIO_GET_ALL_EXT_DEVICE_PROP_INFO);
    }

    @Override
    protected void decodeData(ByteBuffer b, int length) {
        if (AppConfig.LOG_COMMANDS) Log.i (TAG, "Sony decodeData, length: " +length);
        if (b == null || length <= 0) {
            return;
        }
        b.order(ByteOrder.LITTLE_ENDIAN);
        // Optional: parse any returned event/property entries here if your poll opcode returns data
    }

    @Override
    public void exec(PtpCamera.IO io) {
//        if (AppConfig.LOG_COMMANDS) Log.i (TAG, "Sony SonyEventCheckCommand exec");
        if (((SonyCamera) camera).sonyCameraInitialized)  io.handleCommand(this); // calls PtpCamera.handleCommand, PTP error and disconnect, if not yet initialized

        if (responseCode == PtpConstants.Response.DeviceBusy) {
            if (AppConfig.LOG_COMMANDS) Log.i (TAG, "Sony SonyEventCheckCommand.exec, responseCode: DeviceBusy ");
            camera.onDeviceBusy(this, false);
        } else

        if (responseCode == PtpConstants.Response.Ok && camera instanceof SonyCamera) {
            if (AppConfig.LOG_COMMANDS) Log.i (TAG, "Sony SonyEventCheckCommand.exec, responseCode: oK ");
            // Notify SonyCamera that properties/events may have changed
            ((SonyCamera) camera).handleSonyEvent(SonyCamera.PTP_EC_SONY_PROPERTY_CHANGED, 0, 0, 0);
        } else if (AppConfig.LOG_COMMANDS && responseCode != 0) {
            if (AppConfig.LOG_COMMANDS) Log.i (TAG, "Sony SonyEventCheckCommand.exec, responseCode: " +responseCode);
        }
    }
}