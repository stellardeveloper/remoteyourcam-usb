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
package com.remoteyourcam.usb.ptp;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.mtp.MtpDevice;
import android.mtp.MtpObjectInfo;
import android.os.Build;
import android.os.Handler;
import android.util.Log;

import com.remoteyourcam.usb.AppConfig;
import com.remoteyourcam.usb.ptp.Camera.CameraListener;
import com.remoteyourcam.usb.ptp.PtpCamera.State;

import static com.remoteyourcam.usb.ptp.PtpConstants.useSony;

public class PtpUsbService implements PtpService { // instance: singleton = new PtpUsbService(context); called in main application onCreate

    private final String TAG = PtpUsbService.class.getSimpleName();

    private static final String ACTION_USB_PERMISSION = "com.android.ptp.USB_PERMISSION";
    private static boolean permissionRequestPending = false;
    private static UsbDevice deviceRequested = null;
    public static UsbDevice usbDevice = null;

    private final BroadcastReceiver mUsbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (AppConfig.LOG) Log.i (TAG, "**  PtpUsbService.onReceive1, action: " +action);

            if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action) /*|| (device != null)*/) {
                if (AppConfig.LOG) Log.i (TAG, "**  PtpUsbService.onReceive2, USB_DEVICE_ATTACHED, init: "); // +device.getDeviceName());
                UsbDevice device = (UsbDevice) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                deviceRequested = device;

                if (! usbManager.hasPermission(device)) {
                    requestPermission(context, device);
                } else connect(context, device);  // SecurityException if no permission
//                } catch (Exception e) {e.printStackTrace();}
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                if (AppConfig.LOG) Log.i (TAG, "* PtpUsbService.onReceive3, USB_DEVICE_DETACHED");
                usbDevice = null;
                try {
                    listener.onCameraDetached();
                } catch (Exception e) {}
            } else if (ACTION_USB_PERMISSION.equals(action)) {
                    permissionRequestPending = false;
                synchronized (this) {
                    UsbDevice device = (UsbDevice) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                    if (device != null && usbManager.hasPermission(device)) {
                        if (AppConfig.LOG) Log.i (TAG, "**  PtpUsbService.onReceive4 permission, has permission: " + device.getDeviceName() + "  ");
                        connect(context, device);
                    }
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                        if (device != null) {
                            if (AppConfig.LOG) Log.i (TAG, "**  PtpUsbService.onReceive5 permission granted to: " + device.getDeviceName() + "  => connect");
                            connect(context, device);
                        } else {
                            Log.d(TAG, "**  PtpUsbService.onReceive6 permission granted, but device == null!"  +" try connect saved device");
                            if (deviceRequested != null && usbManager.hasPermission(deviceRequested)) {
                                device = deviceRequested;
                                Log.d(TAG, "**    but deviceRequested has permission: " + device.getDeviceName() + ".  Try connection");
                                connect(context, device); //TODO delete
                            }
//                            Log.d(TAG, "**  PtpUsbService.onReceive permission, has permission: " + device.getDeviceName() + "  ");
                        }
                    } else {
                        Log.d (TAG, "PtpUsbService.onReceive7a Intent : " +intent.toString());
                        if (AppConfig.LOG) Log.i (TAG, "**  PtpUsbService.onReceive7 b:  no permission, Device = null? : " +(device == null));
                        if (deviceRequested != null && usbManager.hasPermission(deviceRequested)) {
                            device = deviceRequested;
                            if (AppConfig.LOG) Log.i (TAG, "**    but deviceRequested has permission: " + device.getDeviceName() + "  ");
                            connect(context, device); //TODO delete
                        }
                    }
                }
            }
        }
    };

    private final Handler handler = new Handler();
    private final UsbManager usbManager;
    private PtpCamera camera;
    private CameraListener listener;

    Runnable shutdownRunnable = new Runnable() {
        @Override
        public void run() {
            shutdown();
        }
    };

    public PtpUsbService(Context context) {
        this.usbManager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
    }

    @Override
    public void setCameraListener(CameraListener listener) {
        this.listener = listener;
        if (camera != null) {
            Log.d (TAG, "PtpUsbService.setCameraListener to: " +camera.getDeviceName());
            camera.setListener(listener);
        } else Log.d (TAG, "PtpUsbService.setCameraListener, device = null!");
    }

    public void initializeCamera () {
        if (camera != null) {
            if (AppConfig.LOG) Log.i(TAG, "* PtpUsbService.initializeCamera 1: camera available, state: " +camera.getState() ); // +", Device: " +usbDevice.getDeviceName());

            if (camera.getState() == State.Active) {
                if (camera instanceof SonyCamera) {
                    ((SonyCamera) camera).refreshSonyProperties();
                }
                if (listener != null) {
                    listener.onCameraStarted(camera);
                }
                return;
            }
            camera.shutdownHard();
            if (AppConfig.LOG) {
                Log.i(TAG, "* PtpUsbService.initializeCamera 2, after shutdownHard(), camera state: " + camera.getState());
            }
        }
    }

    /** initialize a device directly
     *
     * @param context
     * @param device
     */
    public void initialize (Context context, UsbDevice device) {
        if (camera != null) initializeCamera ();
        if (device != null) {
            Log.d (TAG, "**  PtpUsbService.initialize 1 from device, Connect to: " + device.getDeviceName() +", Permission: " +usbManager.hasPermission(device));
            connect(context, device);
        } else {
            initialize (context, new Intent());
        }
    }

        @Override
    public void initialize(Context context, Intent intent) {
//            if (AppConfig.LOG) Log.i(TAG, "**  PtpUsbService.initialize 2");
       // originally initializeCamera was here

        initializeCamera ();
        try {
            unregisterUsbReceiver(context);
        } catch (Exception e) {} //e.printStackTrace();}
        registerUsbReceiver(context);
        handler.removeCallbacks(shutdownRunnable);
        UsbDevice device = null;
        try {device = (UsbDevice) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE); } catch (Exception e) {e.printStackTrace();}
        if (device != null) {
            if (AppConfig.LOG) {  Log.i(TAG, "**  PtpUsbService.initialize 3a: got device through intent, device: " +device.getDeviceName() +", hasPermission: " +usbManager.hasPermission(device)); }
            if (! usbManager.hasPermission(device)) {
                if (AppConfig.LOG)  Log.i(TAG, "**  PtpUsbService.initialize 3b: request missing permission");
                requestPermission(context, device);
            } else connect(context, device);
        } else { // device == null
            if (AppConfig.LOG) {
                Log.i(TAG, "**  PtpUsbService.initialize 4: looking for compatible camera, device = null");
            }
            device = lookupCompatibleDevice(usbManager);
            if (device != null) {
                Log.i(TAG, "**  PtpUsbService.initialize 5: device found: " +device.getDeviceName() +", hasPermission: " +usbManager.hasPermission(device));
                if (! usbManager.hasPermission(device)) {
                    requestPermission(context, device);
                } else connect(context, device); // Todo, inserted, otherwise no recognition onStart with device already attached, crashes, if no permission granted
            } else {
                Log.i(TAG, "**  PtpUsbService.initialize 6: onNoCameraFound, device = null!");
                listener.onNoCameraFound();
            }
        }
    }  // initialize

    public void requestPermission (Context context, UsbDevice device) {

        Log.d (TAG, "** PTPUsbService.requestPermission for device " +device.getDeviceName() +", hasPermission: " +usbManager.hasPermission(device) +", permissionRequestPending: " +permissionRequestPending);
        if (! permissionRequestPending && ! usbManager.hasPermission(device)) {
            permissionRequestPending = true;

//            // try avoiding app coverage of permission request window, does not work
            Timer        timer = new Timer();
            timer.schedule(new TimerTask() {
                @Override
                public void run() {
                    PendingIntent mPermissionIntent = PendingIntent.getBroadcast(context, 0, new Intent(
                            ACTION_USB_PERMISSION), PendingIntent.FLAG_IMMUTABLE);
                    usbManager.requestPermission(device, mPermissionIntent);                }
            }, 500); // delay, period  for only one call after 2000 ms do:  "}, 2000);"
        }
    }


    @Override
    public void shutdown() {
        if (AppConfig.LOG) {
            Log.i(TAG, "* PtpUsbService.shutdown");
        }
        if (camera != null) {
            camera.shutdown();
            camera = null;
        }
    }

    @Override
    public void lazyShutdown() {
        if (AppConfig.LOG) {
            Log.i(TAG, "* PtpUsbService.lazy shutdown");
        }
        handler.postDelayed(shutdownRunnable, 4000);
    }

    private void registerUsbReceiver(Context context) {
        if (AppConfig.LOG) {
            Log.i(TAG, "register mUsbReceiver");
        }
        IntentFilter filter = new IntentFilter();
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        filter.addAction(ACTION_USB_PERMISSION);
        if (Build.VERSION.SDK_INT >= 34 && context.getApplicationInfo().targetSdkVersion >= 34) {
            context.registerReceiver(mUsbReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(mUsbReceiver, filter);
        }
        //context.registerReceiver(mUsbReceiver, filter); // crash java.lang.SecurityException https://stackoverflow.com/questions/77371855/fatal-exception-java-lang-securityexception-one-of-receiver-exported-or-receive
    }

    @Override
    public void unregisterUsbReceiver(Context context) {
        if (AppConfig.LOG) {
            Log.i(TAG, "unregister mUsbReceiver");
        }
        context.unregisterReceiver(mUsbReceiver);
    }

    private UsbDevice lookupCompatibleDevice(UsbManager manager) {
        Map<String, UsbDevice> deviceList = manager.getDeviceList();
        for (Map.Entry<String, UsbDevice> e : deviceList.entrySet()) {
            UsbDevice d = e.getValue();
            if (d.getVendorId() == PtpConstants.CanonVendorId
                    || d.getVendorId() == PtpConstants.NikonVendorId
                    || (d.getVendorId() == PtpConstants.SonyVendorId && useSony)) {
                return d;
            }
        }
        return null;
    }

    private boolean connect(Context context, UsbDevice device) {
        if (device == null) {
            if (AppConfig.LOG) { Log.i (TAG, "**  PTPUsbService.connect 1, device == null!");}
            return false;
        }

        // TODO inserted, no reconnection needed, if camera state is active ? => onError: Error in USB communication: Code CP -1 12
        if (device.equals(usbDevice))  Log.i(TAG, "**  PTPUsbService.connect 2, device already connected!");
        if (camera != null) {
            if (camera.state == State.Active && device.equals(usbDevice)) {
                if (AppConfig.LOG) {
                    Log.i(TAG, "**  PTPUsbService.connect 3, Camera is already in State actice and connected!");
                }
                return true;
            }
        }

        if (AppConfig.LOG) {
            Log.i (TAG, "**  PTPUsbService.connect 4a, device: " +device.getDeviceName() +", has Permission: " +usbManager.hasPermission(device));
        }
        if (camera != null) {
            Log.i (TAG, "   PTPUsbService.connect 4b, camera != null!, Shutdown Camera");
            camera.shutdown();
            camera = null;
        }
        for (int i = 0, n = device.getInterfaceCount(); i < n; ++i) {
            UsbInterface intf = device.getInterface(i);

            if (intf.getEndpointCount() != 3) {
                continue;
            }

            UsbEndpoint in = null;
            UsbEndpoint out = null;

            for (int e = 0, en = intf.getEndpointCount(); e < en; ++e) {
                UsbEndpoint endpoint = intf.getEndpoint(e);
                if (endpoint.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (endpoint.getDirection() == UsbConstants.USB_DIR_IN) {
                        in = endpoint;
                    } else if (endpoint.getDirection() == UsbConstants.USB_DIR_OUT) {
                        out = endpoint;
                    }
                }
            }

            if (in == null || out == null) {
                continue;
            }

            if (AppConfig.LOG) Log.i(TAG, "PTPUsbService.connect 4c Found compatible USB interface, class " + intf.getInterfaceClass() +", subclass " + intf.getInterfaceSubclass() +", protocol " + intf.getInterfaceProtocol());
            if (AppConfig.LOG_COMMANDS) Log.i(TAG, "PTPUsbService.connect 4d Bulk out max size " + out.getMaxPacketSize() +", Bulk in max size " + in.getMaxPacketSize());

            try {
                if (device.getVendorId() == PtpConstants.CanonVendorId) {
                    //getObjectList(mtpDevice)
                    PtpUsbConnection connection = null;

                    try {
                         connection = new PtpUsbConnection(usbManager.openDevice(device), in, out,
                                device.getVendorId(), device.getProductId());  // // SecurityException if no permission
                        camera = new EosCamera(connection, listener, new WorkerNotifier(context), device);
                    } catch (Exception e) {
                        if (e.toString().contains("SecurityException") || e.toString().contains ("permission") ) {
                            Log.e(TAG, "** PTPUsbService.connect 4f: no permission SecurityException");
                        } else Log.e(TAG, "** PTPUsbService.connect 4g: other Exception");
                    }

                } else if (device.getVendorId() == PtpConstants.NikonVendorId) {
                    PtpUsbConnection connection = new PtpUsbConnection(usbManager.openDevice(device), in, out,
                            device.getVendorId(), device.getProductId());
                    camera = new NikonCamera(connection, listener, new WorkerNotifier(context), device);
                } else if (device.getVendorId() == PtpConstants.SonyVendorId) {
                    // TODO Implementation Sony here
                    try {
                        Log.d (TAG, "PtpUsbService.connect 5: Try connection to SONY camera");
                        PtpUsbConnection connection = new PtpUsbConnection(usbManager.openDevice(device), in, out,
                                device.getVendorId(), device.getProductId());  // // SecurityException if no permission
                        camera = new SonyCamera(connection, listener, new WorkerNotifier(context), device);
                        Log.d (TAG, "PtpUsbService.connect 6: SONY camera connected");
                    } catch (Exception e) {
                        if (e.toString().contains("SecurityException") || e.toString().contains ("permission") ) {
                            Log.e(TAG, "** connect to SONY: no permission SecurityException");
                        } else Log.e(TAG, "** connect to SONY: other Exception");
                    }
                }
                usbDevice = device;
            } catch (Exception e) {
                requestPermission(context, device);
                listener.onError("No Permission");
                if (AppConfig.LOG) { Log.i (TAG, "** connect: no permission");}
                return false;
            }
            return true;
        }

        if (listener != null) {
            listener.onError("**  PTtpUsbService: connect No compatible camera found");
        }

        return false;
    } // connect

    public List<MtpObjectInfo> getObjectList(MtpDevice device, int storageId, int objectHandle) {

        if (device == null) {
            return null;
        }
        if (objectHandle == 0) {
            // all objects in root of storage
            objectHandle = 0xFFFFFFFF;
        }
        int[] handles = device.getObjectHandles(storageId, 0, objectHandle);
        if (handles == null) {
            return null;
        }

        int length = handles.length;
        ArrayList<MtpObjectInfo> objectList = new ArrayList<MtpObjectInfo>(length);
        for (int i = 0; i < length; i++) {
            MtpObjectInfo info = device.getObjectInfo(handles[i]);
            if (info == null) {
                Log.w(TAG, "getObjectInfo failed");
            } else {
                objectList.add(info);
            }
        }
        return objectList;
    }
}
