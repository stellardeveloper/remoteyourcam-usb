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




package com.remoteyourcam.usb.ptp;

import android.hardware.usb.UsbDevice;
import android.util.Log;

import com.remoteyourcam.usb.AppConfig;
import com.remoteyourcam.usb.ptp.commands.SimpleCommand;
import com.remoteyourcam.usb.ptp.commands.sony.SonyControlDeviceCommand;
import com.remoteyourcam.usb.ptp.commands.sony.SonyEventCheckCommand;
import com.remoteyourcam.usb.ptp.commands.sony.SonySdioConnectCommand;
import com.remoteyourcam.usb.ptp.commands.sony.SonySdioGetAllExtDevicePropInfoCommand;
import com.remoteyourcam.usb.ptp.commands.sony.SonySdioGetExtDeviceInfoCommand;
import com.remoteyourcam.usb.ptp.commands.sony.SonySdioSetExtDevicePropValueCommand;
import com.remoteyourcam.usb.ptp.model.LiveViewData;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.remoteyourcam.usb.ptp.PtpConstants.Property.ExposureBiasCompensation;


/**
 * Starter PTP implementation for Sony cameras supporting Sony SDIO (0x92xx / 0xD2xx) extensions.
 *
 * Uses PtpCamera.enqueue(Command, int) without Command.OnCommandExecutedListener.
 * Adjust base-class method/listener names to match your local PtpCamera.java.
 * https://gemini.google.com/app/01dcf27d1ced130a
 */
public class SonyCamera extends PtpCamera {

    private final String TAG = SonyCamera.class.getSimpleName();

//    public static final int SONY_VENDOR_ID = 0x054C; now in PtpConstants.SonyVendorId

    // Common Sony SDIO PTP Operation Codes
    public static final int PTP_OC_SONY_SDIO_CONNECT = 0x9201;
    public static final int PTP_OC_SONY_SDIO_GET_EXT_DEVICE_INFO = 0x9202;
    public static final int PTP_OC_SONY_SDIO_GET_DEVICE_PROP_DESC = 0x9203;
    public static final int PTP_OC_SONY_SDIO_GET_DEVICE_PROP_VALUE = 0x9204;
    public static final int PTP_OC_SONY_SDIO_SET_EXT_DEVICE_PROP_VALUE = 0x9205;
    public static final int PTP_OC_SONY_SDIO_CONTROL_DEVICE = 0x9207;
    public static final int PTP_OC_SONY_SDIO_GET_ALL_EXT_DEVICE_PROP_INFO = 0x9209;

    // Common Sony PTP Event Codes
    public static final int PTP_EC_SONY_OBJECT_ADDED = 0xC201;
    public static final int PTP_EC_SONY_OBJECT_REMOVED = 0xC202;
    public static final int PTP_EC_SONY_PROPERTY_CHANGED = 0xC203;

    // Common Sony  Device Property Codes (0xD2xx)
    public static final int SonyShutterSpeed = 0xD20D;
    public static final int SonyIsoSpeed = 0xD21E;

    public static final int SonyImageSize = 0xD203;

    // Common Sony Extended Device Property Codes (0xD2xx) ***************

    //    public static final int PTP_DPC_SONY_F_NUMBER = 0xD20D;
//    public static final int PTP_DPC_SONY_EXPOSURE_TIME = 0xD20E;
//    public static final int PTP_DPC_SONY_BATTERY_LEVEL = 0xD211;
    public static final int PTP_DPC_SONY_SHUTTER_SPEED_TABLE = 0xD21D; //?!?
    public static final int PTP_DPC_SONY_ISO_SENSITIVITY = 0xD21E;
    public static final int PTP_DPC_SONY_FOCUS_MODE = 0xD21F;
	public static final int SONY_STILL_IMAGE_SAVE_DESTINATION = 0xD222; // 0x0001 Host Device (e.g., PC),  0x0010 Camera (Memory Card),  0x0011 Host Device & Camera (Memory Card), only GET, set manually in the camera!!
    public static String    WRONG_STILL_IMAGE_DESTINATION = "Warning: Images will NOT be saved on memory card! Select \"Memory Card\" as still image save destination in your camera!";

    public static final int SONY_SHOOTING_FILE_INFO = 0xD215; // PropValue, should be checked after shooting
    // 0x0000: Transferable file does not exit
    // 0x0001-0x7FFF: File exists
    // If the value is over 0x8001 (MSB is 0b01), the host can send GetObjectInfo/GetObject to get the shot files, number of files is value -0x8000


    private static final int SDIO_PHASE_1 = 1;
    private static final int SDIO_PHASE_2 = 2;
    private static final int SDIO_PHASE_3 = 3;

    public static final int SONY_PTP_V3 = 300;
    public int sonyPtpVersion = 0; // unknown, PTP2 = 200, PTP3 300

    //    private final Map<Integer, Integer> sonyProperties = new HashMap<>();
    public boolean sdioConnected = false;
    public boolean sonyCameraInitialized = false;
    public static long propertyTimeoutMillis = 2000; // ms until stop for step-by-step value corrections (eg. Aperture, Shutter... in PTP2)
    public double propertyEvStep           = 0.0;   // invalid init. value, valid EV steps may be 0.33 or 0.5 (for Aperture, Shutter, ISO, ExposureCompensation)


    public SonyCamera(PtpUsbConnection connection, CameraListener listener, WorkerListener workerListener, UsbDevice device) {
        super(connection, listener, workerListener, device);

        // add Sony specific properties (for PtpPropertyHelper)
        addPropertyMapping(Property.ShutterSpeed, SonyShutterSpeed);              // only Get, Get/Set in PTP3
        addPropertyMapping(Property.ApertureValue, PtpConstants.Property.FNumber); // only Get, Get/Set in PTP3
        addPropertyMapping(Property.IsoSpeed, SonyIsoSpeed);                  // only Get, Get/Set in PTP3
        addPropertyMapping(Property.Whitebalance, PtpConstants.Property.WhiteBalance); // Get/Set directly
        addPropertyMapping(Property.PictureStyle, PtpConstants.Property.CompressionSetting); // Get/Set	directly
        addPropertyMapping(Property.ExposureCompensation, ExposureBiasCompensation); // Get only in PTP2, Get/Set in PTP3
    }


    @Override
    protected void onOperationCodesReceived(Set<Integer> operations) {
        Log.d(TAG, "SonyCamera.onOperationCodesReceived");
    }

    @Override
    public void onSessionOpened() {
        Log.d(TAG, "SonyCamera.onSessionOpened");
        super.onSessionOpened();
        startSdioHandshakePhase1();
    }

    @Override
    protected void queueEventCheck() {
//        if (AppConfig.LOG_COMMANDS) Log.d (TAG, "SonyCamera.queueEventCheck: put new SonyEventCheckCommand to queue");
        queue.add(new SonyEventCheckCommand(this)); // never happens anything?
    }

    @Override
    public boolean isBulbCurrentShutterSpeed() {
        return false;
    }

    @Override
    public void focus() {
    }

    @Override
    public void setLiveView(boolean enabled) {
    }

    @Override
    public void setLiveView(boolean enabled, int delay_ms) {

    }

    @Override
    public void getLiveViewPicture(LiveViewData reuse) {
    }

    @Override
    public void setLiveViewAfArea(float posx, float posy) {
    }

    @Override
    public void driveLens(int driveDirection, int pulses) {
    }

    @Override
    public boolean isSettingPropertyPossible(int property) {
        return false;
    }

    @Override
    public List<FocusPoint> getFocusPoints() {
        return Collections.emptyList();
    }

    @Override
    public PtpUsbConnection getConnection() {
        return connection;
    }

        @Override
    public void shutdown() {
        sonyCameraInitialized = false;
        sonyPtpVersion = 0;
        super.shutdown();
        ptpProperties.clear();
//        sonyProperties.clear();
        sdioConnected = false;
    }

    /* For establishing a connection start with SonySdioConnectCommand SDIO_PHASE_1
     *  after Result.Ok 	connect SDIO_PHASE_2, SonySdioGetExtDeviceInfoCommand,
     *  at last SDIO_PHASE_3
     */
    public void startSdioHandshakePhase1() {
        Log.d(TAG, "Sony startSdioHandshakePhase1");
        sonyCameraInitialized = false;
//        queue.add (new GetDeviceInfoCommand(this));
//        queue.add(new SimpleCommand(this, PTP_OC_SONY_SDIO_CONNECT, SDIO_PHASE_1));
        enqueue(new SonySdioConnectCommand(this, SDIO_PHASE_1, 0, 0), 0);
    }

    public void onSdioPhase1Complete() {
        if (AppConfig.LOG)
            Log.d(TAG, "onSdioPhase1Complete: Sony SDIO Phase 1 complete, Start Phase2");
        enqueue(new SonySdioConnectCommand(this, SDIO_PHASE_2, 0, 0), 0);
    }

    public void onSdioPhase2Complete() {
        sdioConnected = true;
        if (AppConfig.LOG) Log.d(TAG, "onSdioPhase2Complete: Sony SDIO handshake Phase 2 complete");
        enqueue(new SonySdioGetExtDeviceInfoCommand(this, 0x0128), 0); // reads and inits sonyPtpVersion
    }

    public void onSdioExtDeviceInfoComplete() {
        if (AppConfig.LOG)
            Log.i(TAG, String.format("SonyCamera.onSdioExtDeviceInfoComplete PtpVersion: %s ", String.format(Locale.US, "%.2f", sonyPtpVersion / 100.0)));
        if (AppConfig.LOG) Log.d(TAG, "onSdioExtDeviceInfoComplete: Sony SDIO Send Phase 3");

        enqueue(new SonySdioConnectCommand(this, SDIO_PHASE_3, 0, 0), 0);
    }

    public void onSdioPhase3Complete() {
        if (AppConfig.LOG)
            Log.d(TAG, "onSdioExtDeviceInfoComplete: Sony SDIO Phase 3 complete, Refresh Properties");
        refreshSonyProperties(); // calls SonySdioGetAllExtDevicePropInfoCommand, Callback updateSonyProperties
        if (sonyCameraInitialized) onCameraInitialized(); // will call listener.onCameraStarted
    }


    public void handleSonyEvent(int eventCode, int param1, int param2, int param3) {
        switch (eventCode) {
            case PTP_EC_SONY_PROPERTY_CHANGED:
                if (AppConfig.LOG_COMMANDS) Log.d(TAG, "handleSonyEvent Sony property changed event, refresh Properties (enqueue SonySdioGetAllExtDevicePropInfoCommand)");
                refreshSonyProperties();
                break;

            case PTP_EC_SONY_OBJECT_ADDED:
                if (AppConfig.LOG) Log.d(TAG, "handleSonyEvent Sony object added, handle=" + Integer.toHexString(param1));
                onObjectAdded(param1, 0);
                break;

            case PTP_EC_SONY_OBJECT_REMOVED:
                if (AppConfig.LOG) Log.d(TAG, "handleSonyEvent Sony object removed, handle=" + Integer.toHexString(param1));
                break;

            default:
                if (AppConfig.LOG) Log.v(TAG, String.format("handleSonyEvent Unhandled Sony event: 0x%04X (%d, %d, %d)", eventCode, param1, param2, param3));
                break;
        }
    }

    public void onSendMessage (final String message) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (listener != null) {
                    listener.onSendMessage(message);
                }
            }
        });
    }

    public void onSendAlert (final String message, final int alertID) {
        if (AppConfig.LOG) Log.d(TAG, String.format("SonyCamera.onSendAlert: %s  (0x%04X) ", message, alertID));
        handler.post(new Runnable() {
            @Override
            public void run() {
                if (listener != null) {
                    listener.onSendAlert(message, alertID);
                }
            }
        });
    }

    @Override
    public void onPtpError(final String message) {
        if (message.contains("SessionAlreadyOpen")) {
            if (AppConfig.LOG) Log.d(TAG, "SonyCamera.onPtpError: Session already open.  " + message);
//            if (AppConfig.LOG) Log.d(TAG, "SonyCamera.onPtpError 1: " + message);
            super.onSessionOpened(); // do not call this.onSessionOpened() if session was already opened before! Otherwise, no captures possible
            onSdioPhase2Complete (); //skip phase 1 + 2 and go directly to SonySdioGetExtDeviceInfoCommand

//            closeSession(); // TODO does only not work on every second app launch, must be here if not onSessionOpened
//            onSessionOpened(); // must be here, remove closeSession // Blocks Capture Images until USB cable was not removed
//            super.onPtpError(message); // remove!
//            openSession(); // useless
//            startSdioHandshakePhase1(); // useless
            return; // must be here
        } else
        if (message.contains("SonySdioGetExtDeviceInfoCommand")) {
            if (AppConfig.LOG) Log.d(TAG, "SonyCamera.onPtpError 2: " + message);
            onSdioPhase2Complete();
        }
        else super.onPtpError(message);
    }


//    @Override
//    public void onPtpError(final String message) {
//        if (message.contains("SessionAlreadyOpen")) {
//            if (AppConfig.LOG) Log.d(TAG, "SonyCamera.onPtpError: Session already open, refreshing properties and completing initialization");
//
//            onSdioPhase2Complete ();
//
//
////            sdioConnected = true;
////            refreshSonyProperties();
////            onCameraInitialized();
//            return;
//        } else if (message.contains("SonySdioGetExtDeviceInfoCommand")) {
//            if (AppConfig.LOG) Log.d(TAG, "SonyCamera.onPtpError 2: " + message);
//            onSdioPhase2Complete();
//        } else {
//            super.onPtpError(message);
//        }
//    }

    @Override
    protected void onUsbError(final String message) {
        if (AppConfig.LOG) Log.d(TAG, "SonyCamera.onUsbError 3: " + message);
//        if (message.contains("GetDeviceInfoCommand")) {
//            if (AppConfig.LOG) Log.d(TAG, "SonyCamera.onUsbError 3: " + message);
//            onSdioPhase2Complete();
//        } else
        super.onUsbError(message);
    }

    // Calls listener.onCameraStarted
    protected void onCameraInitialized() {
        if (AppConfig.LOG) Log.d(TAG, "SonyCamera.onCameraInitialized, sonyCameraStarted: " + sonyCameraInitialized);
        // Hook into your existing CameraListener / PtpCamera ready callback
        if (sonyCameraInitialized) handler.post(new Runnable() {
            @Override
            public void run() {
                if (listener != null) {
                    listener.onCameraStarted(SonyCamera.this);
                }
            }
        });
    }

    protected int last_STILL_IMAGE_SAVE_DESTINATION = 0;
    protected int last_SHOOTING_FILE_INFO = 0;
    protected double lastPropertyEvStep = 0;
    protected void notifySonyPropertiesUpdated() {
//        if (AppConfig.LOG) Log.d(TAG, "SonyCamera.notifySonyPropertiesUpdated");
//        listener.onPropertyChanged();


        if (checkValidIsoProperty() ) { // now properties are initialized
            if (getProperty(SONY_STILL_IMAGE_SAVE_DESTINATION) != last_STILL_IMAGE_SAVE_DESTINATION) {
                // property (SONY_STILL_IMAGE_SAVE_DESTINATION) Must be 0x0010 Camera (Memory Card) or 0x0011 Host Device & Camera (Memory Card)
                // otherwise no captures stored on SD-Card!!
                Log.d(TAG, String.format("SONY_STILL_IMAGE_SAVE_DESTINATION: 0x%04X", getProperty(SONY_STILL_IMAGE_SAVE_DESTINATION)));
                last_STILL_IMAGE_SAVE_DESTINATION = getProperty(SONY_STILL_IMAGE_SAVE_DESTINATION);
                if (last_STILL_IMAGE_SAVE_DESTINATION <0x0010) onSendAlert(WRONG_STILL_IMAGE_DESTINATION, SONY_STILL_IMAGE_SAVE_DESTINATION);
                String sonyDevice = String.format("Sony camera %s, PTP version: %s", getDeviceName(), getSonyPtpVersion());
                if (sonyPtpVersion < 300) sonyDevice += ", caution: exposure property change could be very slow and may block capture commands!";
                onSendAlert(sonyDevice, PTP_OC_SONY_SDIO_SET_EXT_DEVICE_PROP_VALUE);
            }


            if (getProperty(SONY_SHOOTING_FILE_INFO) != last_SHOOTING_FILE_INFO) {
                Log.w(TAG, String.format("SONY_SHOOTING_FILE_INFO: 0x%04X, buffered transferable files : %d", getProperty(SONY_SHOOTING_FILE_INFO), getProperty(SONY_SHOOTING_FILE_INFO)-0x8000));
                last_SHOOTING_FILE_INFO = getProperty(SONY_SHOOTING_FILE_INFO);
            }

            // try calibrating the propertyEvStep (valid values: 1/2 EV or 1/3 EV)
            if (getProperty(ExposureBiasCompensation) % 1000 != 0) {
                if (getProperty(ExposureBiasCompensation) % 500 == 0) {
                    propertyEvStep = 0.5;
                } else propertyEvStep = 1/3.0;
                if (AppConfig.LOG && propertyEvStep != lastPropertyEvStep)
                    Log.i(TAG, String.format("  SonyCamera.notifySonyPropertiesUpdated, calibrated propertyEvStep with ExpBias:  %.2f EV, ExBias: %+.3f sec", propertyEvStep, getProperty(ExposureBiasCompensation) / 1000.0));
                lastPropertyEvStep = propertyEvStep;
            }

            if (propertyEvStep == 0)
            { // try using shutter speed if not calibrated yet, exclude not unique values like 1/20 (may be in 1/3 AND 1/2 EV table)
                double shutterSpeed = shutterSpeedToSeconds (getProperty(SonyShutterSpeed));
                if (! Arrays.asList(30.0, 20.0, 10.0, 6.0, 1.0, 0.1, 0.05, 1/6.0).contains(shutterSpeed)) { // list contains not unique values
                    double ev = Math.round (Math.abs (Math.log(shutterSpeed)/Math.log(2) %1.0) *100.0)/100.0;
                    if (ev > 0.4 && ev < 0.6) {
                        propertyEvStep = 0.5;
                    } else if (ev < 0.9 && ev > 0.1) propertyEvStep =1/3.0;
                    if (AppConfig.LOG) Log.i(TAG, String.format("  SonyCamera.notifySonyPropertiesUpdated, calibrated propertyEvStep with ShutterSpeed: %.2f EV, Shutter: %.3f (1/%.0f) s, ev: %.2f", propertyEvStep, shutterSpeed, 1.0/shutterSpeed, ev));
                }
            }
        }

        // scanning virtual properties 1-4
//            // display basic properties
//            for (int virtualProperty = 1; virtualProperty <= 4; virtualProperty++) {
//            Integer ptpProperty = virtualToPtpProperty.get(virtualProperty);
//            if (ptpProperty != null) {
//                Integer val = ptpProperties.get(ptpProperty);
//                if (val != null) {
//                    if (AppConfig.LOG) Log.d(TAG, String.format("notifySonyPropertiesUpdated, Property %s = %d (0x%04X)", PtpPropertyHelper.virtualPropertyToString(virtualProperty), val, val));
//                    onPropertyChanged(ptpProperty, val);
//                }
//            }
//        }
        // Hook into your existing property-changed listener callbacks
    } // notifySonyPropertiesUpdated

    protected void onObjectAdded(int handle, int format) {
        if (AppConfig.LOG)
            Log.d(TAG, "Sony onObjectAdded handle=" + Integer.toHexString(handle) + ", format=" + format);
        // Hook into your existing object-added / capture-completed callback
    }

    public String getSonyPtpVersion() {
//        if (AppConfig.LOG) Log.d(TAG, String.format("SonyCamera.getSonyPtpVersion %s ", String.format(Locale.US, "%.2f", sonyPtpVersion / 100.0)));
        return String.format(Locale.US, "%.2f", sonyPtpVersion / 100.0);
    }

    // ******************************************** Sony  commands *************************


    public void capture() { // TODO
        if (AppConfig.LOG) Log.d(TAG, "SonyCamera.capture calling");
        // queue.add(new SonyCaptureCommand(this));
//		enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, SONY_STILL_IMAGE_SAVE_DESTINATION, 0), 0);
			// SONY_STILL_IMAGE_SAVE_DESTINATION = 0xD222; // 0x0001 Host Device (e.g., PC),  0x0010 Camera (Memory Card),

        long t0 = System.currentTimeMillis();
        boolean postMessage = false;
        while ((targetApertureInt > 0 || targetExpInt != invalidExpInt || targetIsoInt > 0 || targetShutterInt > 0)
                && (System.currentTimeMillis() - t0 < propertyTimeoutMillis)) {
            try {
                postMessage = true;
//                if (AppConfig.LOG) Log.d(TAG, String.format("SonyCamera.capture waiting for property values A: %d, E: %d, I: %d, S: %d", targetApertureInt, targetExpInt, targetIsoInt, targetShutterInt));
                Thread.sleep(100);
            } catch (InterruptedException e) {
                e.printStackTrace();
            }
        }
        SonyControlDeviceCommand.startCaptureSequence (this);
        if (postMessage) onSendMessage(String.format("Waiting for exposure values setting before capturing image: %d ms", System.currentTimeMillis() - t0));
    }

    public void refreshSonyProperties() {
        if (!sdioConnected) {
            return;
        }
        if (AppConfig.LOG_COMMANDS)
            Log.i(TAG, "SonyCamera.refreshSonyProperties, call SonySdioGetAllExtDevicePropInfoCommand");
        enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, SonyIsoSpeed, null), 0);
//        enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this), 0); // Callback: updateSonyProperties
    }

    public void refreshSonyProperty(int ptpProperty, int value) { // calls SonySdioGetAllExtDevicePropInfoCommand  // TODO
        if (!sdioConnected) {
            return;
        }
        if (ptpProperty == SonyIsoSpeed) value = targetIsoInt;
        if (ptpProperty == SonyShutterSpeed) value = targetShutterInt;
        if (ptpProperty == PtpConstants.Property.FNumber) value = targetApertureInt;
        String s = "";
        Integer virtualProp = ptpToVirtualProperty.get(ptpProperty);
        if (virtualProp != null) s = PtpPropertyHelper.virtualPropertyToString(virtualProp);
        if (AppConfig.LOG)
            Log.d(TAG, String.format("SonyCamera.refreshSonyProperty:  %s 0x%04X %d", s, ptpProperty, value));
        enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, ptpProperty, value), 0); // Callback: SonyCamera.onPropertyRead
    }

    public void updateSonyProperties(Map<Integer, Integer> updated) {
        // Callback from  refreshSonyProperties via SonySdioGetAllExtDevicePropInfoCommand

        if (updated != null) {
            if (AppConfig.LOG) Log.i(TAG, "  SonyCamera.updateSonyProperties 1: " + updated.size() + ", sonyCameraInitialized: " + sonyCameraInitialized);
//            if (AppConfig.LOG) Log.i (TAG, "  SonyCamera.updateSonyProperties: " + updated.toString());
            ptpProperties.putAll(updated);
//            boolean valid = checkValidIsoProperty ();
            if (checkValidIsoProperty ()){  // Check for valid ISO != 0
                if (!sonyCameraInitialized) {
                sonyCameraInitialized = true;
                    // Now valid ISO Setting is available, refresh properties
                if (AppConfig.LOG) Log.i(TAG, "  SonyCamera.updateSonyProperties 2: valid ISO available, call onCameraInitialized ");
                if (getPtpProperty(SONY_STILL_IMAGE_SAVE_DESTINATION) < 0x0010) onSendAlert(WRONG_STILL_IMAGE_DESTINATION, SONY_STILL_IMAGE_SAVE_DESTINATION);
                onCameraInitialized();
                }
//                int value = getProperty(SONY_SHOOTING_FILE_INFO);
//                    // 0x0000: Transferable file does not exit
//                    // 0x0001-0x7FFF: File exists
//                    // If the value is over 0x8001 (MSB is 0b01), the host can send GetObjectInfo/GetObject to get the shot files
//                if (value == 0) {
//                    if (AppConfig.LOG_COMMANDS) Log.w (TAG, String.format("Sony Capture Error: no transferable file, (0x%04X)", value));
//                } else if (value > 0) {
//                    if (AppConfig.LOG_COMMANDS) Log.d (TAG, String.format("Sony Capture File exists, (0x%04X)", value));
//                } else if (AppConfig.LOG_COMMANDS) Log.d (TAG, String.format("Sony Capture File transferable, (0x%04X)", value));

            notifySonyPropertiesUpdated();
            }
        } else if (AppConfig.LOG)
            Log.i(TAG, "  SonyCamera.updateSonyProperties 3: done nothing because updated = null!");
    }

    public void setSonyPropertyValue(int propertyCode, byte[] encodedValue) {
        enqueue(new SonySdioSetExtDevicePropValueCommand(this, propertyCode, encodedValue), 0);
    }


    // Callback from SonySdioGetAllExtDevicePropInfoCommand.exec
    public void onPropertyRead(int property, Integer value, Integer targetValue) {
        if (AppConfig.LOG_COMMANDS && (property != SonyIsoSpeed || (property == SonyIsoSpeed && targetValue != null)))
            Log.i(TAG, String.format("  Property 0x%04X read, Current value = %d", property, value) + ", targetValue != null: " + (targetValue != null));

        // targetValue == null indicates unspecific call
        if (targetValue == null && property == SonyIsoSpeed) {
            // after connection it takes appr. 600 ms until correct values (not zero) are available
            // Loop, waiting until value is set to valid value != 0
            if (value == 0) {
                enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, SonyIsoSpeed, null), 200);
                return;
            } else {
                if (!sonyCameraInitialized) {
                    sonyCameraInitialized = true;
                    onCameraInitialized();
                }
            }
        }
		if (property == SONY_STILL_IMAGE_SAVE_DESTINATION) { // 0x0001 Host Device (e.g., PC),  0x0010 Camera (Memory Card),  0x0011 Host Device & Camera (Memory Card), only GET, set manually in the camera!!
			if (value == 1) {
                if (AppConfig.LOG_COMMANDS) Log.d (TAG, String.format("SONY_STILL_IMAGE_SAVE_DESTINATION property: PC, Device cannot store file on mobile device! (0x%04X)", value));
			} else if (value == 0x0010) {
                if (AppConfig.LOG_COMMANDS) Log.d (TAG, String.format("SONY_STILL_IMAGE_SAVE_DESTINATION property: Memory Card (0x%04X)", value));
			} else if (AppConfig.LOG_COMMANDS) Log.d (TAG, String.format("SONY_STILL_IMAGE_SAVE_DESTINATION property: Device +Memory Card (0x%04X)", value));
		}

        // here specific callback handling for Set Iso etc. with valid targetValue
		if (property == SONY_SHOOTING_FILE_INFO) {
			// 0x0000: Transferable file does not exit
			// 0x0001-0x7FFF: File exists
			// If the value is over 0x8001 (MSB is 0b01), the host can send GetObjectInfo/GetObject to get the shot files
			
			if (value == 0) {
                if (AppConfig.LOG_COMMANDS) Log.w (TAG, "Sony Capture Error: No File Stored");
			} else {
                if (value > 0x8000) {
                    if (AppConfig.LOG_COMMANDS) Log.d (TAG, String.format("Sony Capture, Files downloadable  (0x%04X): %d", value, (value & 0x7FFF)));
                } else if (AppConfig.LOG_COMMANDS) Log.d (TAG, String.format("Sony Capture, File exists (0x%04X)", value));
                enqueue (new SimpleCommand(this,  0x1008, 0xFFFFC001), 800);
                setPtpProperty(SONY_STILL_IMAGE_SAVE_DESTINATION, 0x0010); // sets to 0x0011 Device + Camera
//                try {
//                    enqueue (new GetObjectCommand(this, 0xFFFFC001 , 1), 800);
//                } catch (Exception e) {
//                    e.printStackTrace();
//                }
            }
			
		}
        if (property == PtpConstants.Property.FNumber) setAperture(value, targetApertureInt);
        if (property == SonyShutterSpeed) setShutterSpeed(value, targetShutterInt);
        if (property == SonyIsoSpeed) setIsoSpeed(value, targetIsoInt);
        if (property == ExposureBiasCompensation && value != null)
            setExposureCompensation((value << 16) / 0x10000, targetExpInt); // may occur negative 2-Byte values, convert 2-Byte to 4-Byte
    }

    public static double correctionTolerance = 1.2; // Stop criterion for value setting cycles
    protected int targetApertureInt = 0; // if setting sequence running, set  to != 0
    protected int lastApertureInt = 0; // to estimate increment (1/3 EV or 1/2 EV)
//    protected byte lastApertureNotches = 0;
    protected long apertureStartTime = 0;

    public void setAperture(double fNumber) {

        int targetValue = (int) (fNumber * 100);
        if (AppConfig.LOG_COMMANDS) {
            Log.i(TAG, "SonyCamera.setAperture target: " + targetValue);
        }
        if (sonyPtpVersion >= SONY_PTP_V3) { // directly set Device Property for PTP3.
            setPtpProperty(PtpConstants.Property.FNumber, targetValue);
            return;
        }
        targetApertureInt   = targetValue;
        lastApertureInt     = 0;
        apertureStartTime   = System.currentTimeMillis();
        // on first call request the current value in the camera
        enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, PtpConstants.Property.FNumber, targetValue), 0);
        // on success returns to handler onPropertyRead
    }

    public void setAperture(int current, int targetValue) {
        //  targetValue = fNumber *100
        // int PPTP2 Aperture cannot be set directly by setPtpProperty(FNumber, targetValue), but increasing or decreasing by multiple notches is possible
        //   => Increase/Decrease value, Wait until Property is changed, next Increase/Decrease cycle until targetValue is reached
        //  one cycle takes appr 750 ms!

        if (current != lastApertureInt || (System.currentTimeMillis() - apertureStartTime) > propertyTimeoutMillis) {

            // try calibrating the propertyEvStep does not work! identical notches may result in different values
//            if (lastApertureInt != 0  && lastApertureNotches != 0) { //TODO insert again  && propertyEvStep == 0
//                if (AppConfig.LOG) Log.i(TAG, String.format("  SonyCamera.setExposureCompensation, calibrated from aperture: log: %.3f, notches: %d, last: %d, current: %d", Math.log(current/(double)lastApertureInt)/Math.log(2), lastApertureNotches, lastApertureInt, current));
//
//                propertyEvStep = Math.log(current/(double)lastApertureInt)/Math.log(2) *lastApertureNotches*0.5;
//                if (AppConfig.LOG) Log.i(TAG, String.format("  SonyCamera.setExposureCompensation, calibrated propertyEvStep from aperture: %+.2f EV, last: %d, current: %d, notches: %d", propertyEvStep, lastApertureInt, current, lastApertureNotches));
//            }

            double correction = (double) Math.max(current, targetValue) / Math.min(current, targetValue);
            correction = correction * correction; // square value, since aperture is logarithmic
            double lastCorrection = (double) Math.max(lastApertureInt, targetValue) / Math.min(lastApertureInt, targetValue);
            lastCorrection = lastCorrection * lastCorrection;

            byte notches = (byte) (Math.max((int) Math.round(5 * Math.log(correction) / Math.log(2) - 1), 1));
            if (correction < 1.8) notches = 1; // avoid overcorrection

//            notches = 4; //TODO remove!
            if (AppConfig.LOG_COMMANDS)
                Log.i(TAG, String.format("SonyCamera.setAperture, current: %1d, target %1d, correction: %4.2f, lastCorr: %4.2f,  EV: %5.2f notches: %2d", current, targetValue, correction, lastCorrection, Math.log(correction) / Math.log(2), notches));
            if (correction > correctionTolerance && targetApertureInt > 0 && lastCorrection > correction
                && (System.currentTimeMillis() - apertureStartTime) < propertyTimeoutMillis) { // continue correcting values
                if (current > targetValue)  notches *=-1;
//                lastApertureNotches = notches;
                if (AppConfig.LOG_COMMANDS) Log.i(TAG, String.format("SonyCamera.setAperture, Aperture correct steps (0x02X) ", notches));
                    // caution:  SetExtDeviceProp calls GetExtDeviceProp and GetExtDeviceProp will return notches, not target!
                enqueue(SonySdioSetExtDevicePropValueCommand.fromUint8(this, PtpConstants.Property.FNumber, notches), 0);
//                } else if (current > targetValue) {
//                    if (AppConfig.LOG_COMMANDS) Log.i(TAG, "Aperture step down (0xFF)");
//                    enqueue(SonySdioSetExtDevicePropValueCommand.fromUint8(this, PtpConstants.Property.FNumber, (byte) (-1 * notches)), 0);
//                }
                lastApertureInt = current;
            } else {  // finish loop
                targetApertureInt = 0;
                lastApertureInt = 0;
//                lastApertureNotches = 0;
                if (correction > 1.1) onSendMessage(String.format("Set Aperture to f/%4.1f", current/100.0));
                if (AppConfig.LOG_COMMANDS)
                    Log.i(TAG, String.format("Aperture already at target, current: %4d, target: %4d, correction: %4.2f, lastCorr: %4.2f", current, targetValue, correction, lastCorrection));
                onPropertyChanged(PtpConstants.Property.FNumber, current);
            }
        } else {
            if (AppConfig.LOG_COMMANDS) Log.i(TAG, "  SonyCamera.setAperture waiting for updated current value: " + current);
            enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, PtpConstants.Property.FNumber, targetValue), 250);
        }
    }

    /**
     * Converts Sony 32-bit shutter speed integer into seconds (double).
     * Upper 16 bits: Numerator
     * Lower 16 bits: Denominator
     */
    public static double shutterSpeedToSeconds(int shutterSpeedInt) {
        int numerator = (shutterSpeedInt >> 16) & 0xFFFF;
        int denominator = shutterSpeedInt & 0xFFFF;
        if (denominator == 0) {
            return 0.0; // Avoid division by zero (e.g., Bulb)
        }
        return (double) numerator / (double) denominator;
    }

    protected int targetShutterInt = 0;
    protected int lastShutterInt = 0; // to evaluate property change in camera before sending next cycle
    protected long shutterStartTime = 0;


    public void setShutterSpeed(double speed) {
        //Camera Control PTP 3 does not use this code as a Control Code.
        // Use Device Property for Get/Set operations instead. See Shutter Speed (0xD20D)

        //  Bulb = 0,   shutter speed: Upper two bytes: numerator, Lower two bytes: denominator
        // In the case of the shutter speed is displayed as "Real Number" on the camera >= 0.4",
        //    the denominator is fixed 10 = 0x000A. Eg: 0x000F000A: 0x000F (means 15) / 0x0000A (means 10) = 1.5"
        // In the case of the shutter speed is displayed as "Fraction Number" on the camera <= 1/3,
        //    the numerator is fixed 0x0001. Eg: 0x000103E8: 0x0001 (means 1) / 0x03E8 (means 1000) = 1/1000

        int targetValue = 0x10000 + ((int) (1.0 / speed));
        if (speed > 0.38) targetValue = ((int) (10.0 * speed)) * 0x10000 + 0x0000A;
        if (sonyPtpVersion >= SONY_PTP_V3) {  // directly set Device Property for PTP3.
            setPtpProperty(SonyShutterSpeed, targetValue);
            return;
        }
        targetShutterInt = targetValue;
        lastShutterInt = 0;
        shutterStartTime = System.currentTimeMillis();
        if (AppConfig.LOG_COMMANDS) {
            Log.d(TAG, String.format("SonyCamera.setShutterSpeed to %6.4f s, target: 0x%08X ", speed, targetValue));
        }
        enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, SonyShutterSpeed, targetValue), 0);
        // on success returns to onPropertyRead
    }

    public void setShutterSpeed(int current, int targetValue) {
//        if (AppConfig.LOG_COMMANDS)  Log.i (TAG, String.format("SonyCamera.setShutterSpeed current: 0x%08X, target 0x%08X", current, targetValue));
        if (current != lastShutterInt || (System.currentTimeMillis() - shutterStartTime) > propertyTimeoutMillis) {
            double shutterSecTarget = shutterSpeedToSeconds(targetValue);
            double shutterSecCurrent = shutterSpeedToSeconds(current);
            if (shutterSecCurrent == 0)
                shutterSecCurrent = 30; // Avoid division by zero (e.g., Bulb)
            double correction = Math.max(shutterSecCurrent, shutterSecTarget) / Math.min(shutterSecCurrent, shutterSecTarget);
            double lastCorrection = (double) Math.max(lastShutterInt, targetValue) / Math.min(lastShutterInt, targetValue);
            if (correction > correctionTolerance && targetShutterInt > 0 && lastCorrection > correction
                && (System.currentTimeMillis() - shutterStartTime) < propertyTimeoutMillis  ) {
                byte notches = (byte) (Math.max((int) Math.round(5 * Math.log(correction) / Math.log(2) - 1), 1));
                if (correction < 2) notches = 1;

                if (AppConfig.LOG_COMMANDS) Log.i(TAG, String.format("SonyCamera.setShutterSpeed current: %6.4fs (1/%.1fs), target %6.4fs, correction: %5.2f,   EV: %5.2f notches: %2d", shutterSecCurrent, 1.0/shutterSecCurrent, shutterSecTarget, correction, Math.log(correction) / Math.log(2), notches));

                // correction may include multiple notches
                if (shutterSecCurrent > shutterSecTarget) {
//                    if (AppConfig.LOG_COMMANDS) Log.i(TAG, " SonyCamera.setShutterSpeed step up (0x01) by notches: " + notches);
                    enqueue(SonySdioSetExtDevicePropValueCommand.fromUint8(this, SonyShutterSpeed, notches), 0);
                } else if (shutterSecCurrent < shutterSecTarget) {
                    if (AppConfig.LOG_COMMANDS)
                        Log.i(TAG, String.format(" ShutterSonyCamera.setShutterSpeedpeed step down 0x02X by notches: %d", (byte) (-1 * notches)));
                    enqueue(SonySdioSetExtDevicePropValueCommand.fromUint8(this, SonyShutterSpeed, (byte) (-1 * notches)), 0);
                }
                lastShutterInt = current;
                // do a new request to get the new value
//            setShutterSpeed (shutterSecTarget);
            } else {
                if (AppConfig.LOG_COMMANDS)
                    Log.i(TAG, String.format("SonyCamera.setShutterSpeed already near targetValue1 : correction: %4.2f, lastCorr: %4.2f, time [ms]: %d", correction, lastCorrection, System.currentTimeMillis()-shutterStartTime));
                targetShutterInt = 0;
                lastShutterInt = 0;
                if (correction > 1.1) {
                    if (shutterSecCurrent > 0.3) {
                        onSendMessage(String.format("Set Shutter to %4.1f s instead of %4.1f s", shutterSecCurrent, shutterSecTarget));
                    } else onSendMessage(String.format("Set Shutter to 1/%.0f s instead of 1/%.0f s", 1.0/shutterSecCurrent, 1.0/shutterSecTarget));
                }
                if (AppConfig.LOG_COMMANDS)
                    Log.i(TAG, String.format("SonyCamera.setShutterSpeed already near targetValue value: %6.4fs (1/%.0fs), current %6.4fs (1/%.0fs), correction: %5.3f", shutterSecTarget, 1.0/shutterSecTarget, shutterSecCurrent, 1/shutterSecCurrent, correction));
                onPropertyChanged(SonyShutterSpeed, current);
            }
        } else {
//            if (AppConfig.LOG_COMMANDS) Log.i(TAG, "  SonyCamera.setShutterSpeed waiting for updated current value: " + current);
            enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, SonyShutterSpeed, targetValue), 250);
        }

    }

    protected int targetIsoInt = 0; // if setting sequence running, set  to != 0
    protected int lastIsoInt = 0;   // to evaluate property change in camera before sending next cycle
    protected long isoStartTime = 0;


    public void setIsoSpeed(double speed) {
        // Camera Control PTP 3 does not use this code as a Control Code.
        //Use Device Property for Get/Set operations instead.  See ISO Sensitivity 0xD21E
        if (targetIsoInt > 0) {
            if (AppConfig.LOG) {
                Log.d(TAG, "SonyCamera.SetIsoSpeed already running");
            }
            return;
        }
        int targetValue = (int) (speed); // ISO = integer value
        if (sonyPtpVersion >= SONY_PTP_V3) {  // directly set Device Property for PTP3.  See ISO Sensitivity 0xD21E
            setPtpProperty(SonyIsoSpeed, targetValue);
            return;
        }

        targetIsoInt = targetValue;
        lastIsoInt = 0;
        isoStartTime = System.currentTimeMillis();
        if (AppConfig.LOG_COMMANDS) {
            Log.d(TAG, "** SonyCamera.SetIsoSpeed start to target: " + targetValue);
        }
//        setPtpProperty(SonyIsoSpeed, targetValue);
        enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, SonyIsoSpeed, targetValue), 0);
        // on success returns to onPropertyRead
    }

    public void setIsoSpeed(int current, Integer targetValue) {
        // ISO = integer value, Auto = 0x00FFFFFF
        // int PPTP2 ISO cannot be set directly by setPtpProperty(SonyIsoSpeed, targetValue), only increasing or decreasing by 1 notch is possible
        //   => Increase/Decrease value, Wait until Property is changed, next Increase/Decrease cycle until targetValue is reached
        //  one cycle takes appr 750 ms!  only one notch possible
        if (targetValue == null || targetValue == 0) {
//            Log.d(TAG, "SonyCamera.setIsoSpeed  targetValue == null. Returning, doing nothing");
            return;
        }
        if (current != lastIsoInt || (System.currentTimeMillis() - isoStartTime) > propertyTimeoutMillis) {
            double correction = (double) Math.max(current, targetValue) / Math.min(current, targetValue);
            double lastCorrection = (double) Math.max(lastIsoInt, targetValue) / Math.min(lastIsoInt, targetValue);
            if (correction > correctionTolerance && targetIsoInt > 0 && lastCorrection > correction
                && (System.currentTimeMillis() - isoStartTime) < propertyTimeoutMillis) {
                if (AppConfig.LOG_COMMANDS)
                    Log.i(TAG, String.format("SonyCamera.setIsoSpeed, current: %1d, target %1d, correction: %4.2f,   EV: %5.2f", current, targetValue, correction, Math.log(correction) / Math.log(2)));

                // now value has changed, since only 1 notch change possible update expStartTime
                isoStartTime = System.currentTimeMillis();

                if (current < targetValue) {
//                   if (AppConfig.LOG_COMMANDS) Log.i(TAG, "  SonyCamera.setIsoSpeed ISO step up: " +0x01);
                    enqueue(SonySdioSetExtDevicePropValueCommand.fromUint8(this, SonyIsoSpeed, 1), 0);
                } else if (current > targetValue) {
//                   if (AppConfig.LOG_COMMANDS) Log.i(TAG, "  SonyCamera.setIsoSpeed ISO step down (0xFF)");
                    enqueue(SonySdioSetExtDevicePropValueCommand.fromUint8(this, SonyIsoSpeed, 0xFF), 0);
                }
                lastIsoInt = current;
            } else {
                targetIsoInt = 0;
                lastIsoInt = 0;
                if (correction > 1.1) onSendMessage(String.format("Set ISO to %d", current));
                if (AppConfig.LOG_COMMANDS)
                    Log.i(TAG, String.format("SonyCamera.setIsoSpeed reached target: %1d, target %1d, correction: %4.2f, lastCorr: %4.2f", current, targetValue, correction, lastCorrection));
//               if (AppConfig.LOG_COMMANDS) Log.i(TAG, "SonyCamera.setIsoSpeed already at targetValue: " + targetValue);
                onPropertyChanged(SonyIsoSpeed, current);
            }
        } else {
//           if (AppConfig.LOG_COMMANDS) Log.i(TAG, "  SonyCamera.setIsoSpeed waiting for updated current value: " + current);
            enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, SonyIsoSpeed, targetValue), 250);
        }
    }

    public boolean checkValidIsoProperty() {
        // returns true, if ptpProperties.get(SonyIsoSpeed) has valid non zero value
        // valid values are only available after some 100 ms
        if (ptpProperties.containsKey(SonyIsoSpeed)) {
            return sonyCameraInitialized = ptpProperties.get(SonyIsoSpeed) != 0;
        } else return false;
    }

    protected final int invalidExpInt = 33000;
    protected int targetExpInt = invalidExpInt; // if setting sequence running, set  to != 0
    protected int lastExpInt   = invalidExpInt; // to evaluate property change in camera before sending next cycle
    protected long expStartTime = 0;
	public void setExposureCompensation(double compensation) {   //TODO
	   // Camera Control PTP 3 does not use this code as a Control Code. 
		//Use Device Property for Get/Set operations instead.  See ISO Sensitivity 0xD21E

        int targetValue = (int) ((Math.round(compensation *12.0)/12.0)*1000);
		
		if (sonyPtpVersion >= SONY_PTP_V3) { // directly set Device Property for PTP3.
			setPtpProperty (Property.ExposureCompensation, targetValue);
			return;
		}	
        targetExpInt = targetValue; // if setting sequence running, set  to != 0
        lastExpInt   = invalidExpInt;
        expStartTime = System.currentTimeMillis();
        if (AppConfig.LOG_COMMANDS) Log.d(TAG, "SonyCamera.setExposureCompensation target: " + targetValue);
        enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, ExposureBiasCompensation, targetValue), 0);
         // on success returns to onPropertyRead
    }
	
   public void setExposureCompensation (int current, int targetValue) { 
		// The value is obtained by multiplying a real Exposure Bias Compensation value by 1000.
		//  0xEC78 = -5000 (means -5.0Ev) ;    0x0000 = 0 (means 0.0Ev) ,   0x1388 = 5000 (means 5.0Ev), values are 0, 300, 500, 700, 1000...
       //  only correction by 1 notch possible!

       if (current != lastExpInt || current == invalidExpInt || (System.currentTimeMillis() - expStartTime) > propertyTimeoutMillis) {
           // current value has changed and is valid
           if ((propertyEvStep == 0.5) && ((targetExpInt % 500) != 0)) {
               targetExpInt = (int) (Math.round(targetExpInt/500.0)*500);
               if (AppConfig.LOG_COMMANDS) Log.i(TAG, String.format("  SonyCamera.setExposureCompensation, correct old %1d, new: %d", targetValue, targetExpInt));
               targetValue = targetExpInt;
           }
           if ((propertyEvStep == 1/3.0) && (Math.abs(targetExpInt % 333) > 50)) {
               targetExpInt = (int) (Math.round(targetExpInt/333.0)*333);
               if (AppConfig.LOG_COMMANDS) Log.i(TAG, String.format("  SonyCamera.setExposureCompensation, correct old %1d, new: %d", targetValue, targetExpInt));
               targetValue = targetExpInt;
           }
           double correction = Math.abs(current-targetValue) / 1000.0;
           if (correction > correctionTolerance-1 && targetExpInt != invalidExpInt
                && (System.currentTimeMillis() - expStartTime) < propertyTimeoutMillis) {
               if (AppConfig.LOG_COMMANDS) Log.i(TAG, String.format("  SonyCamera.setExposureCompensation, current: %1d, target %1d, correction: %4.2f", current, targetValue, correction));

               // now value has changed, since only 1 notch change possible update expStartTime
               expStartTime = System.currentTimeMillis();

               if (current < targetValue) {
//                   Log.i(TAG, "  SonyCamera.setExposureCompensation step up (0x01)");
                   enqueue(SonySdioSetExtDevicePropValueCommand.fromUint8(this, ExposureBiasCompensation, 0x01), 0);
               } else if (current > targetValue) {
//                   if (AppConfig.LOG_COMMANDS) Log.i(TAG, "  SonyCamera.setExposureCompensation step down (0xFF)");
                   enqueue(SonySdioSetExtDevicePropValueCommand.fromUint8(this, ExposureBiasCompensation, 0xFF), 0);
               }
               lastExpInt = current;
           } else {
               targetExpInt = invalidExpInt;
               lastExpInt   = invalidExpInt;
               if (correction > 1.1) onSendMessage(String.format("Set ExposureCompensation to %+3.1f EV", current/1000.0));
               if (AppConfig.LOG_COMMANDS) Log.i(TAG, "SonyCamera.setExposureCompensation already at targetValue value: " + targetValue);
               onPropertyChanged(ExposureBiasCompensation, current);
           }
       } else  {
           if (AppConfig.LOG_COMMANDS) Log.i(TAG, "  SonyCamera.setExposureCompensation waiting for updated current value: " + current);
           enqueue(new SonySdioGetAllExtDevicePropInfoCommand(this, ExposureBiasCompensation, targetValue), 250);
       }

    }

    /*  PTP2:
					 0x10 RAW                             0x20 RAW(compression)  CR
    0x01 ECO/LIGHT   E              0x11 RAW+JPG(LIGHT)                  
    0x02 STD S                             0x12 RAW+JPG(STD) 
    0x03 FINE F, M                       0x13 RAW+JPG(FINE)       0x23 RAW(compression)+JPG(FINE)
    0x04 XFINE  X                        0x14 RAW+JPG(XFINE) 
	
    0x31 HEIF(ECO/LIGHT)   H
    0x32 HEIF(STD)
    0x33 HEIF(FINE)
    0x34 HEIF(XFINE)
    0x41 RAW+HEIF(LIGHT)

    image size:
    0x01 L
    0x02 M
    0x03 S
	
*/


    public void sonySetImageQuality (String quality) {
        /*  This code does not exist in Camera Control PTP 3.
        Please use “Still Image Quality (0xD252),” “File Format (Still) (0xD253),”
        “Compression File Format (Still) (0xD287),” and “RAW File Type (0xD288)”
         */
        quality = quality.toUpperCase().trim();
        if (quality.contains("HEIF")) {
            int p = quality.indexOf("EIF"); // remove EIF from quality String to avoid "E" or "F" occurrence
            quality = quality.substring(0, p) + quality.substring(p + 3, quality.length());
        }


        int formatInt  = 0x10; // RAW = 0x10, cRaw = 0x20, HEIF = 0x30, JPG = 0x01 .. 0x04
        int qualityInt = 0x00;
        int imageSize  = 0x00; // for PTP2 + PTP3
        // following constants are for PTP3
        int compressionInt =0x01;   // 0x01 JPEG (default),  0x02 HEIF (4:2:2), 0x02 HEIF (4:2:0)
        int rawFileType = 0x00;     // 0x01 Compression, 0x05 uncompressed
        int fileFormatStill = 0x03; // RAW = 0x01, RAW+JPEG = 0x02, JPG = 0x03 (default), Raw+HEIF = 0x04, HEIF = 0x05

        // debugging option D, eg D13 = Raw, Fine
        if (quality.startsWith("D")) {
            int int1  = Integer.parseInt(quality.substring(1, 2));  // HEIF = 0x30, cRaw = 0x20, RAW = 0x10, JPG = 0x01 .. 0x04
            int int2  = Integer.parseInt(quality.substring(2));  // S = 3, M = 2, L = 1
            qualityInt = int1*16 + int2;

        } else {
            // formatInt:  RAW = 0x10, cRaw = 0x20, HEIF = 0x30, JPG = 0x01 .. 0x04
            if (quality.startsWith("R")) {
                formatInt = 0x10; // RAW = 0x10, cRaw = 0x20, HE
                rawFileType = 0x05; // RAW uncompressed
                fileFormatStill = 0x01; // RAW = 0x01, RAW+JPEG = 0x02, JPG = 0x03 (default), Raw+HEIF = 0x40 HEIF = 0x04
            }
            else if (quality.startsWith("C")) {
                formatInt = 0x20; // RAW = 0x10, cRaw = 0x20,
                rawFileType = 0x02; // RAW Lossless L
                fileFormatStill = 0x01;
            }
            else if (quality.startsWith("H")) { // HEIF
				formatInt = 0x30; // RAW = 0x10, cRaw = 0x20, HEIF = 0x30, JPG = 0x01 .. 0x04
                compressionInt = 0x02; // HEIF (4:2:2), 0x01 = JPEG
                fileFormatStill = 0x05; // HEIF
			}
            else formatInt = 0;
            if (quality.contains("+")) {  // RAW+...
                quality = quality.substring(quality.indexOf("+") + 1).trim();
            }
            if (quality.contains(",")) {  // RAW,...
                quality = quality.substring(quality.indexOf(",") + 1).trim();
            }
            else if (quality.contains("H") && fileFormatStill == 1) { // Raw+HEIF
                compressionInt = 0x02; // 0x02 = HEIF (4:2:2), 0x01 = JPEG
                fileFormatStill = 0x04; // HEIF
            }

            if (quality.contains("X")) {
                qualityInt += 4;
                imageSize  = 1;
                if (fileFormatStill == 1) fileFormatStill = 0x02; //RAW +JPG, for PTP3
            }
            else if (quality.contains("F") || quality.contains("M")) {
                qualityInt += 3;
                imageSize  = 2;
                if (fileFormatStill == 1) fileFormatStill = 0x02; //RAW +JPG, for PTP3
            }
            else if (quality.contains("S") /*|| quality.startsWith("M")*/) {
                qualityInt += 2;
                imageSize  = 3;
                if (fileFormatStill == 1) fileFormatStill = 0x02; //RAW +JPG, for PTP3
            }
            else if (quality.contains("E")) {
                qualityInt += 1;
                imageSize  = 4;
                if (fileFormatStill == 1) fileFormatStill = 0x02; //RAW +JPG, for PTP3
            }

        }
		if (sonyPtpVersion >= SONY_PTP_V3) { // directly set Device Property for PTP3.
			sonySetPtp3ImageQuality (5-imageSize, compressionInt, rawFileType, fileFormatStill);
		}	else { // PTP2
            if (AppConfig.LOG_COMMANDS) Log.i(TAG, String.format("* SonyCamera.sonySetImageQuality  %s  QualityInt = 0x%02X Size: %d", quality, qualityInt, imageSize));
			qualityInt += formatInt;
			if (qualityInt > 0) setPtpProperty(PtpConstants.Property.CompressionSetting, qualityInt);
		}
    } // sonySetImageQuality

/*	
PTP3: 
    Still Image Quality 0xD252:  |  FileFormatStill:  0xD253
    0x01 Extra Fine              |  0x01 RAW
    0x02 Fine                    |  0x02 RAW+JPEG
    0x03 Standard                |  0x03 JPEG
    0x04 Light                   |  0x04 RAW+HEIF
                                 |  0x05 HEIF

    RAW File Type (0xD288)       | Compression File Format (Still) (0xD287):
    0x01 Compression    x        | 0x01 JPEG
    0x02 LossLessL      x        | 0x02 HEIF (4:2:2)
    0x03 LossLessM               | 0x03 HEIF (4:2:0), less chroma information than 4:2:2
    0x04 LossLessS
    0x05 Uncompression  x
    0x06 LossLess
    0x07 Compressed(HQ)


	*/
	public void sonySetPtp3ImageQuality (int imageSizeInt, int compressionInt, int rawFileType, int fileFormatStill) {
		// valid input Strings: RAW RF, RX
        if (AppConfig.LOG_COMMANDS) Log.i(TAG, String.format("SonyCamera.sonySetPtp3ImageQuality: Size %d, Compr %d, RawType %d, FileFormats %d", imageSizeInt, compressionInt, rawFileType, fileFormatStill));
        if (imageSizeInt > 0)    setPtpProperty(0xD252, imageSizeInt);
        if (compressionInt > 0)  setPtpProperty(0xD287, compressionInt);
        if (rawFileType > 0)     setPtpProperty(0xD288, rawFileType);
        if (fileFormatStill > 0) setPtpProperty(0xD253, fileFormatStill);
	}

    @Override
    public void setProperty(int virtualProperty, int value) {  // sets a virtual property (virtual > converted to ptpProperty)
        Integer ptpProperty = virtualToPtpProperty.get(virtualProperty);
        if (ptpProperty != null) {
            if (AppConfig.LOG_COMMANDS) Log.i(TAG, String.format("SonyCamera.setProperty: Property: %d, Value: %d", virtualProperty, value));
            setPtpProperty(ptpProperty, value);
        }
    }

    @Override
    public void setPtpProperty(int ptpProperty, int value) {  // sets a PTP property directly (Get/Set properties, eg. WhiteBalance)
        if (AppConfig.LOG) {
            Log.d(TAG, String.format("SonyCamera.setPtpProperty: PtpProperty: 0x%04X, Value: %d", ptpProperty, value));
        }
        enqueue(new SonySdioSetExtDevicePropValueCommand(this, ptpProperty, value), 0);
    }


}