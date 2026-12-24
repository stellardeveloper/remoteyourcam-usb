/**
 * Copyright 2013 Nils Assbeck, Guersel Ayaz and Michael Zoech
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
package com.remoteyourcam.usb.ptp.commands.eos;

import android.util.Log;

import com.remoteyourcam.usb.ptp.EosCamera;
import com.remoteyourcam.usb.ptp.EosConstants;
import com.remoteyourcam.usb.ptp.PtpAction;
import com.remoteyourcam.usb.ptp.EosConstants.EvfMode;
import com.remoteyourcam.usb.ptp.PtpCamera.IO;
import com.remoteyourcam.usb.ptp.PtpConstants;
import com.remoteyourcam.usb.ptp.PtpConstants.Property;
import com.remoteyourcam.usb.ptp.PtpConstants.Response;
import com.remoteyourcam.usb.ptp.PtpUsbService;
import com.remoteyourcam.usb.ptp.SonyCamera;

public class EosSetLiveViewAction implements PtpAction {

    private final String TAG = PtpUsbService.class.getSimpleName();
    private final EosCamera camera;
    private final boolean enabled;

    private int liveViewDelay = 0;

    private final int mode = PtpConstants.Property.EosEvfOutputDevice; // 0xD1B0,  EosEvfOutputDevice, EosEvfMode?

    public EosSetLiveViewAction(EosCamera camera, boolean enabled) {
//        Log.d(TAG, "EosSetLiveViewAction: enabled: "+ enabled);
        this.camera = camera;
        this.enabled = enabled;
        liveViewDelay = 0;
    }
    public EosSetLiveViewAction(EosCamera camera, boolean enabled, int delay_ms) {
//        Log.d(TAG, "EosSetLiveViewAction: enabled: "+ enabled +", delay: "+delay_ms);
        this.camera = camera;
        this.enabled = enabled;
        liveViewDelay = delay_ms;
    }

    String liveViewMessage = "** LV-Message: **";
    @Override
    public void exec(IO io) {
        int evfMode = camera.getPtpProperty(Property.EosEvfMode); // EosEvfOutputDevice, EosEvfMode?
//        Log.d(TAG, "LiveView, set EvfMode1: enabled: "+ enabled +", delay: "+liveViewDelay);

        //only send EvfMode.ENABLE before EosEvfOutputDevice enables Lifeview.
        // to disable lifeView send EvfMode.ENABLE after EosEvfOutputDevice
        if (enabled && evfMode != EvfMode.ENABLE ){ // || !enabled && evfMode != EvfMode.DISABLE) {
            EosSetPropertyCommand setEvfMode = new EosSetPropertyCommand(camera, Property.EosEvfMode, //EvfMode.ENABLE);
                    enabled ? EvfMode.ENABLE : EvfMode.DISABLE);

//            EosSetPropertyCommand setEvfMode = new EosSetPropertyCommand(camera, Property.EosEvfOutputDevice,
//                    enabled ? 2 : EvfMode.DISABLE);
            // TODO was PC

            io.handleCommand(setEvfMode);

            if (setEvfMode.getResponseCode() == Response.DeviceBusy) {
                camera.onDeviceBusy(this, true);
                liveViewMessage += "\nDeviceBusy 1";
                postMessage();
                return;
            } else if (setEvfMode.getResponseCode() != Response.Ok) {
                camera.onPtpWarning("Couldn't open liveView 1");
                liveViewMessage += "\nCouldn't open liveView 1";
                postMessage();
                return;
            }
            try {
                Thread.sleep(liveViewDelay);
//                Log.d(TAG, "LiveView enabled: "+ enabled+", slept: "+liveViewDelay);
            } catch (Exception e) {e.printStackTrace();}
        }

        int outputDevice = camera.getPtpProperty(Property.EosEvfOutputDevice);

        if (enabled) {
            outputDevice   |= EosConstants.EvfOutputDevice.PC;  // TODO was PC
        } else {
            outputDevice   &= ~EosConstants.EvfOutputDevice.PC;  // PC=0X02 TODO was PC
        }
//        Log.d(TAG, String.format("LiveView: Prop: 0x%04x, outputDevice: 0x%04x", Property.EosEvfOutputDevice, outputDevice));
        EosSetPropertyCommand setOutputDevice = new EosSetPropertyCommand(camera, Property.EosEvfOutputDevice,
                outputDevice);
        io.handleCommand(setOutputDevice);

        if (setOutputDevice.getResponseCode() == Response.DeviceBusy) {
            camera.onDeviceBusy(this, true);
            liveViewMessage += "\nDeviceBusy 1";
        } else if (setOutputDevice.getResponseCode() == Response.Ok) {
            if (!enabled) {
                camera.onLiveViewStopped();
                liveViewMessage += "\ncamera.onLiveViewStopped";
            } else {
                camera.onLiveViewStarted();
                liveViewMessage += "\ncamera.onLiveViewStarted";
            }
//            return;
        } else {
            camera.onPtpWarning("Couldn't open liveView 2");
            liveViewMessage += "\nCouldn't open liveView 2";
        }

        // send EvfMode.DISABLE AFTER  EosEvfOutputDevice command
        if ( !enabled && evfMode != EvfMode.DISABLE) {
            try {
//                Log.d(TAG, "LiveView disabled, sleeping: "+liveViewDelay);
                Thread.sleep(liveViewDelay);
            } catch (Exception e) {e.printStackTrace();}
//            Log.d(TAG, "LiveView, set EvfMode2: enabled: "+ enabled+", delay: "+liveViewDelay);
            EosSetPropertyCommand
                    setEvfMode = new EosSetPropertyCommand(camera, Property.EosEvfMode,
                    enabled ? EvfMode.ENABLE : EvfMode.DISABLE);
            io.handleCommand(setEvfMode);

            if (setEvfMode.getResponseCode() == Response.DeviceBusy) {
                camera.onDeviceBusy(this, true);
                liveViewMessage += "\nDeviceBusy 2";
                postMessage();
                return;
            } else if (setEvfMode.getResponseCode() != Response.Ok) {
                camera.onPtpWarning("Couldn't open liveView 3");
                liveViewMessage += "\nCouldn't open liveView 3: " + setEvfMode.getResponseCode();
                postMessage();
                return;
            }
        } else {
//            Log.d (TAG, "LiveView disable, wrong mode!!");
//            liveViewMessage += "\nLiveView disable, wrong mode: " + evfMode;
        }
        postMessage();
    }

    public void postMessage () {
        final String msg = liveViewMessage;
        camera.handler.post(new Runnable() {
            @Override
            public void run() {
                if (camera.listener != null) {
                    camera.listener.onSendMessage(msg);
                }
            }
        });
    }


    @Override
    public void reset() {
    }
}
