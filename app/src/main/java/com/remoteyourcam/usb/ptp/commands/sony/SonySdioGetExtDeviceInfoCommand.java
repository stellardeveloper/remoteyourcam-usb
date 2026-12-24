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
import com.remoteyourcam.usb.ptp.PtpConstants.Response;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Get the protocol version and the supported properties of the connected device.
 * Queries Sony's SDIO_GetExtDeviceInfo (0x9202) to retrieve extended device info
 * such as protocol/extension version and supported property/control lists.
 */
public class SonySdioGetExtDeviceInfoCommand extends Command {
//    private final SonyCamera sonyCamera;

    private final String TAG = PtpUsbService.class.getSimpleName();
    private final int infoType;
    private byte[] rawExtDeviceInfo;
    private int protocolVersion;

    public SonySdioGetExtDeviceInfoCommand(SonyCamera camera, int infoType) {
        super(camera);
//        this.sonyCamera = camera;
        this.infoType = infoType;
    }

    @Override
    public void encodeCommand(ByteBuffer b) {
        encodeCommand(b, SonyCamera.PTP_OC_SONY_SDIO_GET_EXT_DEVICE_INFO, infoType);
    }


    @Override
    protected void decodeData(ByteBuffer b, int length) {
        if (b == null || length <= 0) {
            return;
        }
        b.order(ByteOrder.LITTLE_ENDIAN);
        int payloadLen = Math.min(length, b.remaining());
        rawExtDeviceInfo = new byte[payloadLen];
        int startPos = b.position();
        b.get(rawExtDeviceInfo);

        b.position(startPos);
        if (b.remaining() >= 2) {
            int extVersion16 = b.getShort() & 0xFFFF;
            SonyCamera sc = (SonyCamera) camera;
            sc.sonyPtpVersion = extVersion16;
            if (AppConfig.LOG) Log.i(TAG, String.format("SDIO_GetExtDeviceInfo Extension Version (UINT16): 0x%04X (%d)", extVersion16, extVersion16));
            // 0x00C8 (200) is PTP2, 0x012C (300) is PTP3
            // Access programmatically via getProtocolVersion() or inspect the raw payload via getRawExtDeviceInfo().
        }
        b.position(startPos);
        if (b.remaining() >= 4) {
            protocolVersion = b.getInt();
            if (AppConfig.LOG) Log.i(TAG, String.format("SDIO_GetExtDeviceInfo Protocol Version (UINT32): 0x%08X (%d)", protocolVersion, protocolVersion));
        }
    }

//    @Override
    public void onPtpCommandComplete() {
        if (responseCode == Response.Ok) {
            if ( AppConfig.LOG_COMMANDS) Log.i (TAG, "Sony onPtpCommandComplete, Response Ok");
            ((SonyCamera) camera).onSdioExtDeviceInfoComplete();
        } else if (responseCode == Response.DeviceBusy) {
            if ( AppConfig.LOG_COMMANDS) Log.i (TAG, "Sony onPtpCommandComplete, Response DeviceBusy");
            camera.onDeviceBusy(this, true);
        }
        else {
            camera.onPtpError(String.format("SDIO_GetExtDeviceInfo failed (type=0x%04X), response=0x%04X",
                    infoType, responseCode));
        }
    }

    @Override
    public void exec(PtpCamera.IO io) {
        io.handleCommand(this);
        if (responseCode == Response.Ok && camera instanceof SonyCamera) {
            ((SonyCamera) camera).onSdioExtDeviceInfoComplete();
        }
    }

    public byte[] getRawExtDeviceInfo() {
        return rawExtDeviceInfo;
    }

    public int getProtocolVersion() {
        return protocolVersion;
    }
}