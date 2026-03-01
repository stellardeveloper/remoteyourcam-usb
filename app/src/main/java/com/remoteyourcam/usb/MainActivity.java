/**
 * Copyright 2013 Nils Assbeck, Guersel Ayaz and Michael Zoech, 2024 Wolfgang Strickling
 * <p>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * from fork: https://github.com/Kitjdeh/remoteyourcam-usb/tree/master/app
 * original:  https://github.com/michaelzoech/remoteyourcam-usb
 * first tested with Canon R6 II
 * stellardeveloper
 *
 */
package com.remoteyourcam.usb;

import android.app.AlertDialog;
import android.app.Dialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.DialogInterface.OnClickListener;
import android.content.Intent;
import android.graphics.Bitmap;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.mtp.MtpDevice;
import android.mtp.MtpObjectInfo;
import android.mtp.MtpStorageInfo;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.Toast;

import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;

import com.remoteyourcam.usb.ptp.Camera;
import com.remoteyourcam.usb.ptp.Camera.CameraListener;
import com.remoteyourcam.usb.ptp.EosCamera;
import com.remoteyourcam.usb.ptp.PtpConstants;
import com.remoteyourcam.usb.ptp.PtpPropertyHelper;
import com.remoteyourcam.usb.ptp.PtpService;
import com.remoteyourcam.usb.ptp.PtpUsbConnection;
import com.remoteyourcam.usb.ptp.model.LiveViewData;
import com.remoteyourcam.usb.view.SessionActivity;
import com.remoteyourcam.usb.view.SessionView;
import com.remoteyourcam.usb.view.TabletSessionFragment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MainActivity extends SessionActivity implements CameraListener {

    private static final int DIALOG_PROGRESS = 1;
    private static final int DIALOG_NO_CAMERA = 2;

    public static final String TAG = MainActivity.class.getSimpleName();
    private final Handler handler = new Handler();

    private PtpService ptp;
    private Camera camera;

    private boolean isInStart;  // set true before initialize, false at onStop
    private boolean isInResume; // lifeView, ste false at onPause
    private SessionView sessionFrag;
    private boolean isLarge;
    private AppSettings settings;
    private Toolbar toolbar;

    @Override
    public Camera getCamera() {
        return camera;
    }

    @Override
    public void setSessionView(SessionView view) {
        sessionFrag = view;
    }

    @Override
    public AppSettings getSettings() {
        return settings;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (AppConfig.LOG) {
            Log.i(TAG, "** MainActivity.onCreate, is task root: " +isTaskRoot());
        }

        getWindow().setFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        settings = new AppSettings(this);

        setContentView(R.layout.activity_main);
        toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        ptp = PtpService.Singleton.getInstance(this);

        Fragment f = new TabletSessionFragment();
        getSupportFragmentManager()
                .beginTransaction()
                .add(R.id.fragment_container, f)
                .commit();

        // change the app's title  // todo not working at present
        String versionName = "";
        try {
            versionName = " v. " +getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {}
        String title = getString(R.string.app_name) +"   " +versionName +"  " +getResources().getString(R.string.build_date);
        toolbar.setTitle(title);
//        Log.i (TAG, "  Set Title: " +title);
    } // onCreate


    @Override
    protected void onNewIntent(Intent intent) {
        // called if Device attached and android:launchMode="singleTask" or android:launchMode="singleTask"
        super.onNewIntent(intent);
        if (AppConfig.LOG) {
            Log.i(TAG, "** MainActivity.onNewIntent " + intent.getAction());
        }
        this.setIntent(intent);
        String message = getString (R.string.toast_connect);
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        if (isInStart) {
            ptp.initialize(this, intent);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.toolbar_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();

        if (id == R.id.action_reload) {
            if (AppConfig.LOG) {
                Log.i(TAG, "** MainActivity.onOptionsItemSelected, is task root: " +isTaskRoot());
            }

            isInStart = true;
            ptp.setCameraListener(this);
            ptp.initialize(this, getIntent());
            return true;
        }

        return super.onOptionsItemSelected(item);
    }


    @Override
    protected void onStart() {
        super.onStart();
        if (AppConfig.LOG) {
            Log.i(TAG, "**  MainActivity.onStart, Looking for compatible device");
        }

        isInStart = true;
        ptp.setCameraListener(this);
        ptp.initialize(this, getIntent()); // Look for compatible device
//            Log.d(TAG, "  .onStart, ptp.initialize");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (AppConfig.LOG) {
            Log.i(TAG, "**  MainActivity.onResume");
        }
        isInResume = true;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (AppConfig.LOG) {
            Log.i(TAG, "** MainActivity.onPause");
        }        isInResume = false;
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (AppConfig.LOG) {
            Log.i(TAG, "** MainActivity.onStop");
        }
        isInStart = false;
        ptp.setCameraListener(null);
        if (isFinishing()) {
            ptp.unregisterUsbReceiver(this);
            ptp.shutdown();
        }
    }



    @Override
    protected Dialog onCreateDialog(int id) {
        switch (id) {
            case DIALOG_PROGRESS:
                return ProgressDialog.show(this, "", "Generating information. Please wait...", true);
            case DIALOG_NO_CAMERA:
                AlertDialog.Builder b = new AlertDialog.Builder(this);
                b.setTitle(R.string.dialog_no_camera_title);
                b.setMessage(R.string.dialog_no_camera_message);
                b.setNeutralButton(R.string.ok, new OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                    }
                });
                return b.create();
        }
        return super.onCreateDialog(id);
    }

    @Override
    public void onCameraStarted(final Camera camera) {
        this.camera = camera;
        if (AppConfig.LOG) {
            Log.i(TAG, "**  MainActivity.onCameraStarted: camera started");
        }
        try {
            dismissDialog(DIALOG_NO_CAMERA);
        } catch (IllegalArgumentException e) {
        }
        if (camera instanceof EosCamera) {
            final EosCamera eosCamera = (EosCamera) camera;
            final PtpUsbConnection connection = eosCamera.getConnection();
            Button btn = findViewById(R.id.load_sd_btn);
            btn.setVisibility(View.VISIBLE);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (AppConfig.LOG) Log.i (TAG, "** Button clicked");
//                    double expT_s = 1/4000;
//                    int value = (int) (Math.round(-Math.log(expT_s)/Math.log(2)*4)*2 +0x38);
//                    Log.d (TAG, "Test set ShutterSpeed to value: " +value);
//                    camera.setProperty(Camera.Property.ShutterSpeed, value);  // 20 = 25", 2 = 0.8"
//                    camera.capture();

                    // does not work on R6:
                    MtpDevice device = new MtpDevice(eosCamera.device);
                    device.open(connection.connection);
                    ArrayList<String> filenames = new ArrayList<>();
                    List<MtpObjectInfo> infos = getObjectList(device, 131073, -1879048192);
                    for (MtpObjectInfo info : infos) {
                        filenames.add(info.getName()); // TODO build tree of files with handles fd
                    }
                    Intent i = new Intent(MainActivity.this, FilenameActivity.class);
                    i.putExtra("filenames", filenames);
                    startActivity(i);
                }
            });
        }
        String title = getString(R.string.app_name) +", connected: ";
        getSupportActionBar().setTitle(title +camera.getDeviceName());
        camera.setCapturedPictureSampleSize(settings.getCapturedPictureSampleSize());
        sessionFrag.cameraStarted(camera);
    } // onCameraStarted

    @Override
    public void onCameraStopped(Camera camera) {
        if (AppConfig.LOG) {
            Log.i(TAG, "MainActivity.onCameraStarted: camera stopped");
        }
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                ~WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        this.camera = null;
        sessionFrag.cameraStopped(camera);
    }

    @Override
    public void onNoCameraFound() {  // called by PtpUsbService
        Toast.makeText(this, R.string.gallery_no_camera_connected, Toast.LENGTH_LONG).show();
        String title = getString(R.string.app_name)  +"  " +getResources().getString(R.string.build_date)+"   " +getString (R.string.gallery_no_camera_connected);
        toolbar.setTitle(title);
//        showDialog(DIALOG_NO_CAMERA);
    }


    @Override
    public void onError(String message) {
        sessionFrag.enableUi(false);
        sessionFrag.cameraStopped(null);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onPropertyChanged(int property, int value) {
        if (AppConfig.LOG) {
            Log.i(TAG, "MainActivity.onPropertyChanged, Property: " +property +", value: " +value);
        }

        sessionFrag.propertyChanged(property, value); // calls TabletSessionFragment.propertyChanged
    }

    @Override
    public void onPropertyStateChanged(int property, boolean enabled) {
        // TODO
    }

    @Override
    public void onPropertyDescChanged(int property, int[] values) {
        // willbe called by PtpCamera
        if (AppConfig.LOG) {
            Log.i(TAG, "MainActivity.onPropertyDescChanged, Property: " + PtpPropertyHelper.virtualPropertyToString(property) +", value: " + Arrays.toString(values));
        }
        sessionFrag.propertyDescChanged(property, values);
    }

    @Override
    public void onLiveViewStarted() {
        sessionFrag.liveViewStarted();
    }

    @Override
    public void onLiveViewStopped() {
        sessionFrag.liveViewStopped();
    }

    @Override
    public void onLiveViewData(LiveViewData data) {
        if (!isInResume) {
            return;
        }
        sessionFrag.liveViewData(data);
    }

    @Override
    public void onCapturedPictureReceived(int objectHandle, String filename, Bitmap thumbnail, Bitmap bitmap) {
        if (thumbnail != null) {
            Log.d(TAG, "MainActivity.onCapturedPictureReceived: Create photo file");
            Log.d("image bitmap", String.valueOf(bitmap.getAllocationByteCount()));
            Log.d("image thumbnail", String.valueOf(thumbnail.getAllocationByteCount()));
            sessionFrag.capturedPictureReceived(objectHandle, filename, thumbnail, bitmap);
        } else {
            Log.d(TAG, "MainActivity.onCapturedPictureReceived");
            Toast.makeText(this, "No thumbnail available", Toast.LENGTH_SHORT).show();
        }
    }

    public Bitmap fetchBitmap(int objectHandle, String filename, Bitmap thumbnail, Bitmap bitmap) {
        return bitmap;
    }


    @Override
    public void onBulbStarted() {
        sessionFrag.setCaptureBtnText("0");
    }

    @Override
    public void onBulbExposureTime(int seconds) {
        sessionFrag.setCaptureBtnText("" + seconds);
    }

    @Override
    public void onBulbStopped() {
        sessionFrag.setCaptureBtnText("Fire");
    }

    @Override
    public void onFocusStarted() {
        sessionFrag.focusStarted();
    }

    @Override
    public void onFocusEnded(boolean hasFocused) {
        sessionFrag.focusEnded(hasFocused);
    }

    @Override
    public void onFocusPointsChanged() {
        // TODO onFocusPointsToggleClicked(null);
    }

    @Override
    public void onObjectAdded(int handle, int format) {
        sessionFrag.objectAdded(handle, format);
    }

    public List<MtpStorageInfo> getStorageList(MtpDevice device) {
        if (device == null) {
            return null;
        }
        int[] storageIds = device.getStorageIds();
        if (storageIds == null) {
            return null;
        }

        int length = storageIds.length;
        ArrayList<MtpStorageInfo> storageList = new ArrayList<MtpStorageInfo>(length);
        for (int i = 0; i < length; i++) {
            MtpStorageInfo info = device.getStorageInfo(storageIds[i]);
            if (info == null) {
                Log.w(TAG, "getStorageInfo failed");
            } else {
                storageList.add(info);
            }
        }
        return storageList;
    }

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
