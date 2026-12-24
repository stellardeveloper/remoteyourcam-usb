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
import com.remoteyourcam.usb.ptp.PtpUsbService;
import com.remoteyourcam.usb.ptp.SonyCamera;
import com.remoteyourcam.usb.ptp.commands.Command;
import com.remoteyourcam.usb.ptp.PtpConstants.Response;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Sends Sony's SDIO_Connect (0x9201) operation with up to three 32-bit parameters. This is for the authentication handshake
 * In Sony's handshake, cameras typically expect sequential connect phases (e.g., phase 1, then phase 2).
 */
public class SonySdioConnectCommand extends Command {

//    private final SonyCamera sonyCamera;
    private final String TAG = SonySdioConnectCommand.class.getSimpleName();
    private final int param1;
    private final int param2;
    private final int param3;

    public SonySdioConnectCommand(SonyCamera camera, int param1, int param2, int param3) {
        super(camera);
//        this.sonyCamera = camera;
        this.param1 = param1;
        this.param2 = param2;
        this.param3 = param3;
    }

    @Override
    public void encodeCommand(ByteBuffer b) {
//        if (AppConfig.LOG_COMMANDS) Log.d (TAG, "Sony encodeCommand PTP_OC_SONY_SDIO_CONNECT");
        encodeCommand(b, SonyCamera.PTP_OC_SONY_SDIO_CONNECT, param1, param2, param3);
    }
//    @Override
    public void onReceiveData(ByteBuffer data, int length) {
//        if (AppConfig.LOG_COMMANDS) Log.d (TAG, "Sony onReceiveData, length: " +length);
        if (data != null && length > 0) {
            data.order(ByteOrder.LITTLE_ENDIAN);
            // Optional: parse any returned capability/session payload if present
        }
    }

//    @Override
    public void onPtpCommandComplete() {
//        Gemini writes: Wiring the Handshake Steps in the Command Classes
//        In each command's onPtpCommandComplete() when responseCode == PtpCamera.PTP_RC_OK, call the matching SonyCamera hook (casting camera to SonyCamera if camera instanceof SonyCamera):
//        SonySdioConnectCommand:
//        If param1 == 1, call sonyCamera.onSdioPhase1Complete();
//        if param1 == 2, call sonyCamera.onSdioPhase2Complete().

        SonyCamera sonyCamera = (SonyCamera) camera;
        if (responseCode == Response.Ok) {
            if (param1 == 1) sonyCamera.onSdioPhase1Complete();
            if (param1 == 2) sonyCamera.onSdioPhase2Complete();
            if (param1 == 3) sonyCamera.onSdioPhase3Complete();
//            onSuccess();
        } else {
            sonyCamera.onPtpError(String.format("Sony onPtpCommandComplete failed (phase=%d), response=0x%04X", param1, responseCode));
        }
    }

    @Override
    public void exec(PtpCamera.IO io) {
//        if (AppConfig.LOG_COMMANDS) Log.d (TAG, "Sony exec");
        io.handleCommand(this);
        if (responseCode == Response.Ok && camera instanceof SonyCamera) {
            SonyCamera sony = (SonyCamera) camera;
            if (param1 == 1) {
                sony.onSdioPhase1Complete();
            } else if (param1 == 2) {
                sony.onSdioPhase2Complete();
            } else if (param1 == 3) {
                sony.onSdioPhase3Complete();
            }
        }
    }

}