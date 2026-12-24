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
import com.remoteyourcam.usb.ptp.PacketUtil;
import com.remoteyourcam.usb.ptp.PtpCamera;
import com.remoteyourcam.usb.ptp.PtpConstants;
import com.remoteyourcam.usb.ptp.SonyCamera;
import com.remoteyourcam.usb.ptp.commands.Command;
import com.remoteyourcam.usb.ptp.PtpConstants.Response;
//import com.remoteyourcam.usb.ptp.commands.sony.SonyCaptureCommand;

import java.nio.ByteBuffer;

/**
 * Sends Sony's SDIO_ControlDevice (0x9207) operation for remote button/control states
 * such as shutter half-press (S1) and full shutter release (S2).
 *
 * Verify control IDs and state values against libgphoto2's ptp2 Sony driver for your camera model.
 */
public class SonyControlDeviceCommand extends Command {

    private static final String TAG = SonyControlDeviceCommand.class.getSimpleName();
    // Representative control IDs / states used in Sony remote protocols (verify per camera/firmware)
    public static final int CONTROL_ID_S1_SHUTTER_HALF = 0xD2C1;
    public static final int CONTROL_ID_S2_SHUTTER_FULL = 0xD2C2;

    public static final int STATE_RELEASE = 0x0001;
    public static final int STATE_PRESS = 0x0002;

	private static final int AF_SETTLE_DELAY_MS = 250;
    private static final int SHUTTER_HOLD_DELAY_MS = 100;


    public int controlId;
    public int stateValue;

    public SonyControlDeviceCommand(PtpCamera camera, int controlId, int stateValue) {
        super(camera);
//        if(AppConfig.LOG_COMMANDS) Log.i (TAG, String.format("SonyControlDeviceCommand.constructor 0x%04X, 0x%04X", controlId, stateValue));
        this.controlId = controlId;
        this.stateValue = stateValue;
        this.hasDataToSend = true;
    }

    public static SonyControlDeviceCommand s1Press(PtpCamera camera) {
        return new SonyControlDeviceCommand(camera, CONTROL_ID_S1_SHUTTER_HALF, STATE_PRESS);
    }

    public static SonyControlDeviceCommand s1Release(PtpCamera camera) {
        return new SonyControlDeviceCommand(camera, CONTROL_ID_S1_SHUTTER_HALF, STATE_RELEASE);
    }

    public static SonyControlDeviceCommand s2Press(PtpCamera camera) {
        return new SonyControlDeviceCommand(camera, CONTROL_ID_S2_SHUTTER_FULL, STATE_PRESS);
    }

    public static SonyControlDeviceCommand s2Release(PtpCamera camera) {
        return new SonyControlDeviceCommand(camera, CONTROL_ID_S2_SHUTTER_FULL, STATE_RELEASE);
    }
	
	public static void startCaptureSequence (final SonyCamera targetCamera) {
        if (targetCamera == null) {
            return;
        }
        if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand.startCaptureSequence -> S1Press");
        targetCamera.enqueue(SonyControlDeviceCommand.s1Press(targetCamera), 0);
    }

    public static void onS1Pressed(PtpCamera camera) {
        if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand.onS1Pressed -> S2Press");
        camera.enqueue(SonyControlDeviceCommand.s2Press(camera), AF_SETTLE_DELAY_MS);
    }

    public static void onS2Pressed(PtpCamera camera) {
        if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand.onS2Pressed -> S2Release");
        camera.enqueue(SonyControlDeviceCommand.s2Release(camera), SHUTTER_HOLD_DELAY_MS);
    }

    public static void onS2Released(PtpCamera camera) {
        if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand.onS2Released -> S1Release");
//        camera.handler.post(new Runnable() {
//            @Override
//            public void run() {
//                if (camera.listener != null) {
//                    camera.listener.onSendMessage("USB Photo OK");
//                }
//            }
//        });
        camera.enqueue(SonyControlDeviceCommand.s1Release(camera), 50);
    }

    public static void onS1Released(PtpCamera camera) {
        if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand.onS1Released -> Shutter release complete");
        if (camera.getPtpProperty(SonyCamera.SONY_STILL_IMAGE_SAVE_DESTINATION) < 0x0010)
            ((SonyCamera)camera).onSendAlert(SonyCamera.WRONG_STILL_IMAGE_DESTINATION, SonyCamera.SONY_STILL_IMAGE_SAVE_DESTINATION);

		//Check SHOOTING_FILE_INFO whether File is created
		camera.enqueue(new SonySdioGetAllExtDevicePropInfoCommand(camera, SonyCamera.SONY_SHOOTING_FILE_INFO, 0), 400);
    }


    @Override
    public void encodeCommand(ByteBuffer b) {
//        if(AppConfig.LOG_COMMANDS) Log.i (TAG, String.format("SonyControlDeviceCommand.encodeCommand 0x%04X controlId: 0x%04X", SonyCamera.PTP_OC_SONY_SDIO_CONTROL_DEVICE, controlId));
        encodeCommand(b, SonyCamera.PTP_OC_SONY_SDIO_CONTROL_DEVICE, controlId);
    }

    @Override
    public void encodeData(ByteBuffer b) {
        // PTP Data Container Header (12 bytes) + 2-byte UINT16 stateValue
        b.putInt(14);
        b.putShort((short) PtpConstants.Type.Data);
        b.putShort((short) SonyCamera.PTP_OC_SONY_SDIO_CONTROL_DEVICE);
        b.putInt(camera.currentTransactionId());
        b.putShort((short) (stateValue & 0xFFFF));
        super.encodeData(b);
    }

    @Override
    public void exec(PtpCamera.IO io) {
//        if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand.exec");
        io.handleCommand(this);
        if (responseCode == Response.Ok) {
//            if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand.Response.Ok");
            if (controlId == CONTROL_ID_S1_SHUTTER_HALF) {
                if (stateValue == STATE_PRESS) {
					if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand S1_pressed OK");
                    onS1Pressed(camera);
                } else {
					if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand S1_released OK");
					onS1Released(camera);
				}
            } else if (controlId == CONTROL_ID_S2_SHUTTER_FULL) {
                if (stateValue == STATE_PRESS) {
					if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand S2_pressed OK");
                    onS2Pressed(camera);
                } else {
					if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand S2_released OK");
					onS2Released(camera);
					// Check for Image on SD:
					
				}
            }
        } else  if(AppConfig.LOG_COMMANDS) Log.i (TAG, "SonyControlDeviceCommand.Response: " + responseCode);
    }

}