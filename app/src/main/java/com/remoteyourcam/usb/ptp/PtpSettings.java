/**
 * Copyright 2024, 2026 by Wolfgang Strickling
 *
 * Methods for direct settings of shutter speed, iso, aperture, image quality
 * fr usage in module com.remoteyourcam.usb.ptp;
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *     http://www.apache.org/licenses/LICENSE-2.0
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.remoteyourcam.usb.ptp;

import android.util.Log;

import com.remoteyourcam.usb.AppConfig;

import java.util.HashMap;
import java.util.Map;

import static com.remoteyourcam.usb.ptp.commands.eos.EosSetQualityCommand.EOS_IMG_FORMAT_CRAW;
import static com.remoteyourcam.usb.ptp.commands.eos.EosSetQualityCommand.EOS_IMG_FORMAT_JPG;
import static com.remoteyourcam.usb.ptp.commands.eos.EosSetQualityCommand.EOS_IMG_FORMAT_RAW;

public class PtpSettings {

    public static final String TAG = PtpSettings.class.getSimpleName();;

    // Canon device specific numeric maps. Nikon values can be computed from key value itself
    private static final Map<Integer, Double> eosNumericShutterSpeedMap = new HashMap<Integer, Double>();
    private static final Map<Integer, Double> eosNumericApertureValueMap = new HashMap<Integer, Double>();
    private static final Map<Integer, Double> eosNumericIsoSpeedMap = new HashMap<Integer, Double>();

    private static final Map<Integer, Double> nikonNumericShutterSpeedMap = new HashMap<Integer, Double>();
//    private static final Map<Integer, Double> nikonNumericApertureValueMap = new HashMap<Integer, Double>();
//    private static final Map<Integer, Double> nikonNumericIsoSpeedMap = new HashMap<Integer, Double>();

    // property tables to be filled with supported values after onPropertyDescChanged event
    // (usually after new connection or change of camera settings)
    public static final Map<Integer, Double> numericShutterSpeedMap = new HashMap<Integer, Double>();
    public static final Map<Integer, Double> numericApertureValueMap = new HashMap<Integer, Double>();
    public static final Map<Integer, Double> numericIsoSpeedMap = new HashMap<Integer, Double>();


    /** fills the numeric maps with values gotten from onPropertyDescChanged. Called from Main app
     *
     * @param camera
     * @param virtualProperty
     * @param values
     */
    public static void fillPropertyMap (Camera camera, int virtualProperty, int [] values) {
        switch (virtualProperty) {
            case Camera.Property.ShutterSpeed:
                if (AppConfig.LOG_COMMANDS) Log.i (TAG, "fillPropertyMap: numericShutterSpeedMap");
                numericShutterSpeedMap.clear();
                long t0 = System.currentTimeMillis();


                for (int value : values ) {
                    if (camera instanceof EosCamera) {
                        if (eosNumericShutterSpeedMap.get(value) != null)
                            numericShutterSpeedMap.put(value, eosNumericShutterSpeedMap.get(value));
//                       Log.d (TAG, "Error parsing: " +s);

                    } else {  // Nikon, see PtpPropertyHelper.mapToString
                        int numerator = value >> 16 & 0xffff;
                        double denominator = (double) (value & 0xffff);
                        if (value != 0xFFFFFFFF && value != 0xFFFFFFFE) { // not Bulb and not Flash
                            numericShutterSpeedMap.put(value, numerator / denominator);
//                            Log.d (TAG, String.format ("* numericShutterSpeed (0x%04Xd) = %7.5f s", value, numerator / denominator));
                        }
                    }
                }
                if (AppConfig.LOG_COMMANDS) Log.i (TAG, "filled PropertyMap : " +PtpPropertyHelper.virtualPropertyToString(virtualProperty) +", entries: " +numericShutterSpeedMap.size() +" in [ms] " +(System.currentTimeMillis()-t0));
                break;

            case Camera.Property.ApertureValue:
                if (AppConfig.LOG_COMMANDS) Log.i (TAG, "fillPropertyMap: numericApertureValueMap");
                numericApertureValueMap.clear();
                for (int value : values ) {
                    if (camera instanceof EosCamera) {
                        if (eosNumericApertureValueMap.get(value) != null)
                            numericApertureValueMap.put(value, eosNumericApertureValueMap.get(value));
//                        Log.d (TAG, "Aperture : " +eosNumericApertureValueMap.get(value));
                    } else {  // Nikon, see PtpPropertyHelper.mapToString
                        numericApertureValueMap.put(value, value/100.0);
                    }
                }
                if (AppConfig.LOG ) Log.i (TAG, "filled PropertyMap : " +PtpPropertyHelper.virtualPropertyToString(virtualProperty) +", entries: " +numericApertureValueMap.size());
                break;

            case Camera.Property.IsoSpeed:
                if (AppConfig.LOG_COMMANDS) Log.i (TAG, "fillPropertyMap: numericIsoSpeedMap");
                numericIsoSpeedMap.clear();
                for (int value : values ) {
                    if (camera instanceof EosCamera) {
                        if (eosNumericIsoSpeedMap.get(value) != null)
                            numericIsoSpeedMap.put(value, eosNumericIsoSpeedMap.get(value));
//                        Log.d (TAG, "ISO : " +eosNumericIsoSpeedMap.get(value));
                    } else{  // Nikon, see PtpPropertyHelper.mapToString
                        numericIsoSpeedMap.put(value, (double) value); // Todo, ISO stored as clear integer value?
                }
            }
                if (AppConfig.LOG_COMMANDS) Log.i (TAG, "filled PropertyMap : " +PtpPropertyHelper.virtualPropertyToString(virtualProperty) +", entries: " +numericIsoSpeedMap.size());
                break;
            default:  if (AppConfig.LOG_COMMANDS) Log.i (TAG, "fillPropertyMap : " +PtpPropertyHelper.virtualPropertyToString(virtualProperty) +" map not present!");
        }
    }

    /**
     * should be called onCameraDetached
     */
    public static void clearNumericPropertyMaps () {
        numericShutterSpeedMap.clear();
        numericApertureValueMap.clear();
        numericIsoSpeedMap.clear();
    }


        public static int findBestValueLogarithmic (Map<Integer, Double> map, double value) {
         if  (map.containsValue (value)) {
//             PtpPropertyHelper.mapToString()
            // get exact value from table, duration 0 ms;
                for (Map.Entry<Integer, Double> entry : map.entrySet()) {
                    if (entry == null) Log.d (TAG, "entry == null!");
                    if (entry.getValue() == null) Log.d (TAG, "entry.getValue() == null! for key: " +entry.getKey ());
                    if (entry.getValue().equals(value)) return entry.getKey ();
                }
            }

        // exact value not in list, find nearest value
        double bestSpeedRatio = 1000;
        int bestValue = 0;
        for (Map.Entry<Integer, Double> entry : map.entrySet()) {
            // look for best value from table, duration 2 ms;
            double shutterSpeed = entry.getValue();
            int    key          = entry.getKey();
            double speedRatio   = Math.max(shutterSpeed, value) / Math.min(shutterSpeed, value);
            if (speedRatio < bestSpeedRatio) {
                bestSpeedRatio  = speedRatio;
                bestValue = key;
            }
        }
        return bestValue;
    }

    // methods from old CanonInitiator.java and NikonInitiator.java
    public static int setShutterSpeed (Camera camera, double time_s) {
        long t0 = System.currentTimeMillis();
        int value = -1;
        boolean found = true;
        if (camera != null) {
            if (camera instanceof EosCamera) {
//                value = (int) (Math.round(-Math.log(timeSeconds) / Math.log(2) * 4) * 2 + 0x38); // gives wrong values for 650D and RII
                if (numericShutterSpeedMap.isEmpty()) {
                    value = findBestValueLogarithmic (eosNumericShutterSpeedMap, time_s);
                } else value = findBestValueLogarithmic(numericShutterSpeedMap, time_s);
                if (found) camera.setProperty(Camera.Property.ShutterSpeed, value);  // takes 2 ms
            } else if (camera instanceof NikonCamera) {
                if (numericShutterSpeedMap.isEmpty()) {
                    value = findBestValueLogarithmic (nikonNumericShutterSpeedMap, time_s);
                } else value = findBestValueLogarithmic(numericShutterSpeedMap, time_s);
                if (found) camera.setProperty(Camera.Property.ShutterSpeed, value);  // takes 2 ms
            } else if (camera instanceof SonyCamera) {
                ((SonyCamera) camera).setShutterSpeed(time_s);

            }


//            Log.d(TAG, "* current duration ms: " +(System.currentTimeMillis() -t0));  //
            if (AppConfig.LOG) {
                    Log.i(TAG, String.format("setShutterSpeed %.3f s, value: %1d, 0x%02X", time_s, value, value));
            }

        } else if (AppConfig.LOG) Log.i (TAG, "PtpSettings.setShutterSpeed: Camera == null!");
//        Log.d(TAG, "* executed in ms: " +(System.currentTimeMillis() -t0));  // duration ~ 4 ms!
        return value;
    } //setShutterSpeed


    public static int setAperture (Camera camera, double apertureValue) {
        int value = -1;
        if (camera != null) {
            if (camera instanceof EosCamera) {
                if (numericApertureValueMap.isEmpty()) {
                    value = findBestValueLogarithmic (eosNumericApertureValueMap, apertureValue);
                } else value = findBestValueLogarithmic(numericApertureValueMap, apertureValue);
                camera.setProperty(Camera.Property.ApertureValue, value);
            } else if (camera instanceof NikonCamera) {
                if (numericApertureValueMap.isEmpty()) {
                    value = (int) (Math.round(apertureValue * 100));
                } else value = findBestValueLogarithmic(numericApertureValueMap, apertureValue);
                camera.setProperty(Camera.Property.ApertureValue, value);
            } else if (camera instanceof SonyCamera) {
                value = (int) (Math.round(apertureValue * 100));
                ((SonyCamera) camera).setAperture(apertureValue);
            }
            if (AppConfig.LOG) Log.i (TAG, String.format("PtpSettings.setAperture %.1f, value: %1d, 0x%02X", apertureValue, value, value));
        } else if (AppConfig.LOG) Log.i (TAG, "PtpSettings.setAperture: Camera == null!");
        return value;
    } // setAperture

    // Sets ISO to 50, 100, 200... or nearest value

    public static int setISO (Camera camera, double isoValue) {
        int value = -1;
        if (camera != null) {
            if (camera instanceof EosCamera) {
                if (isoValue > 1) {
                    if (numericIsoSpeedMap.isEmpty()) {
//                    value = (int) (Math.round(Math.log(isoValue / 100.) / Math.log(2)) * 8 + 72);
                        value = findBestValueLogarithmic(eosNumericIsoSpeedMap, isoValue);
                    } value = findBestValueLogarithmic(numericIsoSpeedMap, isoValue);
                } else value = 0; // ISO auto
                camera.setProperty(Camera.Property.IsoSpeed, value);
            } else if (camera instanceof NikonCamera) {
                if (numericIsoSpeedMap.isEmpty()) {
                    value = (int) isoValue;
                } else value = findBestValueLogarithmic(numericIsoSpeedMap, isoValue);
                camera.setProperty(Camera.Property.IsoSpeed, value);
            } else if (camera instanceof SonyCamera) {
                ((SonyCamera) camera).setIsoSpeed(isoValue);
                value = (int) isoValue;
            }
            if (AppConfig.LOG) Log.i (TAG, String.format("setISO %.1f, value: %1d, 0x%02X", isoValue, value, value));
        } else if (AppConfig.LOG) Log.i (TAG, "PtpSettings.setISO: Camera == null!");
        return value;
    } // setIso

    // Set exposure compensation
    public static int setExposure (Camera camera, double exposureValue) {
        if (exposureValue < -5) exposureValue = -5;
        if (exposureValue >  5) exposureValue =  5;
        int value = -1;
        if (camera != null) {
            if (camera instanceof EosCamera) {
                value = (int) (Math.round(exposureValue*8)) & 0xFF;
                camera.setProperty(Camera.Property.ExposureCompensation, value);
            } else if (camera instanceof NikonCamera) {
                value = (int) (Math.round(Math.round(exposureValue*3)*333.3333)) & 0xFFFF; //Does not work properly?
//                value = (int) (Math.round(Math.round(exposureValue*2)*500.)) & 0xFFFF; // alternative in case of error
                camera.setProperty(Camera.Property.ExposureCompensation, value);
            } else if (camera instanceof SonyCamera) {
                ((SonyCamera) camera).setExposureCompensation(exposureValue);
            }
            if (AppConfig.LOG) Log.i (TAG, String.format("setISO %.1f, value: %1d, 0x%02X", exposureValue, value, value));
        } else if (AppConfig.LOG) Log.i (TAG, "PtpSettings.setExposure: Camera == null!");
        return value;
    }


    public static void setQuality (Camera camera, String quality) {
        int value = -1;
        if (camera != null) {
            if (camera instanceof EosCamera) {
                setCanonImageQuality((EosCamera) camera, quality);
            } else if (camera instanceof NikonCamera) {
                setNikonImageQuality(camera, quality);
            } else if (camera instanceof SonyCamera) {
                ((SonyCamera) camera).sonySetImageQuality(quality);
            }
        }
    }

    /**  Selects image Quality from "S" to "RAW" in 4 steps
     *
     * @param quality  (eg "RAW", "L", "Medium", "s", LF, MN, SN, R+F)
     * @return
     * @
     */

    public static final int EOS_IMG_SIZE_L = 0; //  S = 2, M = 1, L = 0,
    public static final int EOS_IMG_SIZE_M = 1;
    public static final int EOS_IMG_SIZE_S = 2;
    public static final int EOS_IMG_SIZE_S1 = 0x0e;
    public static final int EOS_IMG_SIZE_S2 = 0x0f;
    public static final int EOS_IMG_SIZE_S3 = 0x10;

    public static void setCanonImageQuality (EosCamera camera, String quality) {
//        int value = -1;
//        camera.setQuality ( 2, false,  false,  1);
        quality = quality.toUpperCase().trim();

//        Log.d(TAG, "* setImageQuality, Quality: " + quality);
        // debugging option D, eg D113 = JPG, M, Fine
        if (quality.startsWith("D")) {
            String [] splitted = quality.split(" ");
            int int1  = Integer.parseInt(splitted [1]);  // RAW = 6, JPG = 1
            int int2  = Integer.parseInt(splitted [2]);  // S = 2, M = 1, L = 0
            int int3  = Integer.parseInt(splitted [3]);  // Fine = 3, normal = 2, raw = 4
            if (int2 > 4) int2+=8;
             camera.setQuality(int1, int2, int3, 1);
            Log.d(TAG, "* setEOSImgQualDebug s:" +int1 +" r:" +int2 +" f:" +int3); // eg.: d112 for M normal
//            return 1;
        } else {
            boolean fine = true;
            int     rawMode = EOS_IMG_FORMAT_JPG;
            if (quality.startsWith("R"))  rawMode =  EOS_IMG_FORMAT_RAW;
            if (quality.startsWith("CR")) rawMode =  EOS_IMG_FORMAT_CRAW;
            int formatsToSave = 1;
            if (quality.contains("+")) {  // RAW+...
                quality = quality.substring(quality.indexOf("+")+1);
                formatsToSave = 2;
            }
            fine = quality.contains("F");
            int imageSize = EOS_IMG_SIZE_L;
//            if (quality.startsWith("L"))
//                imageSize = EOS_IMG_SIZE_L;
            if (quality.startsWith("M"))
                imageSize = EOS_IMG_SIZE_M;
            if (quality.startsWith("S")) {
                if (quality.startsWith("S1")) {
                    imageSize = EOS_IMG_SIZE_S1;
                } else
                    if (quality.startsWith("S1")) {
                    imageSize = EOS_IMG_SIZE_S2;
                } else if (quality.startsWith("S2")) {
                        imageSize = EOS_IMG_SIZE_S2;
                } else if (quality.startsWith("S3")) {
                        imageSize = EOS_IMG_SIZE_S3;
                } else  imageSize = EOS_IMG_SIZE_S;
            }
            Log.d(TAG, "* setImageQuality, Quality: " + quality + ", Raw: " + rawMode +", Size: " +imageSize +", fine: " +fine);
            camera.setQuality(imageSize, rawMode, fine, formatsToSave);
//            return 1;
        }
    }

    // from C:\Users\Wolfgang\Documents\Android\PtpLib\com\android\ptplib\nikon\NikonEventConstants.java
    public static final int NK_Compression_BASIC = 0x00;
    public static final int NK_Compression_NORM  = 0x01;
    public static final int NK_Compression_FINE  = 0x02;
    public static final int NK_Compression_RAW   = 0x03; // not supported by D3000
    public static final int NK_Compression_RAW_B = 0x04; // RAW
    public static final int NK_Compression_RAW_BASIC = 0x05; // RAW + Basic

//    public static final int PTP_DPC_ImageSize					= 0x5003; // = PtpConstants.ImageSize
//    public static final int PTP_DPC_CompressionSetting		= 0x5004; // = PtpConstants.CompressionSetting

    public static int setNikonImageQuality (Camera camera, String quality){
        quality = quality.toUpperCase();
        int value = -1;
        int compression = NK_Compression_BASIC;
        if (quality.contains("FINE") || quality.substring(1).startsWith("F"))
            compression = NK_Compression_FINE;
        if (quality.contains("NORM") || quality.substring(1).startsWith("N"))
            compression = NK_Compression_NORM;
//
//        Response r = null;
        if (quality.startsWith("R")) {
//           setNikonImageSize ("L"); // not needed, will we overridden by any RAW compression
            if (quality.contains("+")) {
                compression = NK_Compression_RAW_BASIC;
            } else compression = NK_Compression_RAW_B;
            camera.setPtpProperty(PtpConstants.Property.CompressionSetting, compression);
        }
        if (quality.startsWith("L")) {
            setNikonImageSize ("L");
            if (quality.length() == 1) compression = NK_Compression_FINE;
            camera.setPtpProperty(PtpConstants.Property.CompressionSetting, compression);
        }
        if (quality.startsWith("M")) {
            setNikonImageSize ("M");
            if (quality.length() == 1) compression = NK_Compression_NORM;
            camera.setPtpProperty(PtpConstants.Property.CompressionSetting, compression);
        }
        if (quality.startsWith("S")) {
            setNikonImageSize ("S");
            camera.setPtpProperty(PtpConstants.Property.CompressionSetting, compression);
        }
        return  value; //setImageQuality (value);
    }

    /** Sets image size due to a symbolic value like ("S", "M", "L")
     *
     * @param  symbolic "S", "M", "L"
     */
    public static int setNikonImageSize (String symbolic)  {
        // reading possible image resolutions



//        DevicePropDesc info = new DevicePropDesc (this);
//        info = getPropValue (NikonEventConstants.PTP_DPC_ImageSize);
//
//        Vector v = (Vector) info.constraints;
//        boolean ascending = true;
//        if (v.size () > 1 && CameraManager.getNumeric((String) v.elementAt (0)) > CameraManager.getNumeric((String) (v.elementAt(v.size ()-1))))
//            ascending = false;
//
//        symbolic = symbolic.toUpperCase().trim().substring(0,1);
//        String resolution; // will contain a string like "3872x2592"
//
//        if (symbolic.equals("M")) {resolution = (String) v.elementAt ((int) (Math.round(v.size ()-0.1)/2));}
//        else if (symbolic.equals("S")) {
//            if (ascending) {resolution = (String) v.elementAt (0);}
//            else resolution = (String) v.elementAt (v.size ()-1);
//        } else {
//            if (ascending) {resolution = (String) v.elementAt (v.size ()-1);}
//            else resolution = (String) v.elementAt (0);
//        }
//        Log.d(TAG, "set imageSize: " +symbolic + "  Resolution: " +resolution);
//        return setDevicePropValueNikon(NikonEventConstants.PTP_DPC_ImageSize, resolution);
        return -1;
    }


    static {  // fill Canon EOS values from PtpPropertyHelper. Nikon values can be computed from Key value


//        Log.d (TAG, "Start filling Canon numeric maps");

        //  Canon numeric maps, get strings from maps in PtpPropertyHelper, convert and store numeric values
        // fill eosNumericApertureValueMap
        for (Map.Entry<Integer, String> entry : PtpPropertyHelper.eosApertureValueMap.entrySet()) {
            try{
                eosNumericApertureValueMap.put(entry.getKey(), Double.parseDouble(entry.getValue()));
            } catch (Exception e) {e.printStackTrace();}
        }

        // fill eosNumericIsoSpeedMap
        for (Map.Entry<Integer, String> entry : PtpPropertyHelper.eosIsoSpeedMap.entrySet()) {
            try {
                eosNumericIsoSpeedMap.put(entry.getKey(), Double.parseDouble(entry.getValue()));
            } catch (Exception e) {
                if (AppConfig.LOG) {Log.i (TAG, "No numeric value for: " +entry.getValue());}
//                e.printStackTrace();
            }
        }

        // fill eosNumericShutterSpeedMap
        for (Map.Entry<Integer, String> entry : PtpPropertyHelper.eosShutterSpeedMap.entrySet()) {
//            String s = "0";
            try {
                int    key = entry.getKey();
                String s   = entry.getValue().replace("\"", "."); // replace 1"3 by 1.3 etc
                double numerator = 0;
                double denominator = 1;
                int p = s.indexOf("/"); // eg. "1/100"
                if (p>0) {
                    numerator = Integer.parseInt(s.substring(0, p));
                    denominator = Double.parseDouble(s.substring(p +1));
                } else numerator = Double.parseDouble(s);
//                            Log.d(TAG, String.format("Parse 2: 0x%04X %s: %7.5f", value, s, numerator / denominator));
                if (denominator > 0 && numerator > 0) {
                    eosNumericShutterSpeedMap.put(key, numerator / denominator);
//                                Log.d(TAG, String.format("OK Parsed 0x%04X %s: %7.5f", value, s, numerator / denominator));
//                            numericShutterSpeedMap.put(value, eosNumericShutterSpeedMap.get(value));
                } else Log.d (TAG, "EParsing result = 0: " +s);
            } catch (Exception e) {
                if (AppConfig.LOG) {Log.i (TAG, "No numeric value for: " +entry.getValue());}
//                e.printStackTrace();
            }
        }

//        if (AppConfig.LOG) Log.d (TAG, String.format("End  filling Canon numeric maps Ap.: %2d, ISO: %2d, T: %2d", eosNumericApertureValueMap.size(), eosNumericIsoSpeedMap.size(), eosNumericShutterSpeedMap.size()));


        // fill nikonNumericShutterSpeedMap, take the canon String table and convert to Nikon format
        for (Map.Entry<Integer, String> entry : PtpPropertyHelper.eosShutterSpeedMap.entrySet()) {
            try {
                int    key = entry.getKey();
                String s   = entry.getValue().replace("\"", "."); // replace 1"3 by 1.3 etc
                double numerator = 0;
                double denominator = 1;
                int p = s.indexOf("/"); // eg. "1/100"
                if (p>0) {
                    numerator = Integer.parseInt(s.substring(0, p));
                    denominator = Double.parseDouble(s.substring(p +1));
                } else numerator = Double.parseDouble(s);
//                            Log.d(TAG, String.format("Parse 2: 0x%04X %s: %7.5f", value, s, numerator / denominator));
                if (denominator > 0 && numerator > 0) {
                    key = (int) (Math.round(numerator) * 0x10000 +Math.round(denominator));
                    nikonNumericShutterSpeedMap.put(key, numerator / denominator);
//                                Log.d(TAG, String.format("OK Parsed 0x%04X %s: %7.5f", value, s, numerator / denominator));
//                            numericShutterSpeedMap.put(value, eosNumericShutterSpeedMap.get(value));
                } else Log.d (TAG, "EParsing result = 0: " +s);
            } catch (Exception e) {
                if (AppConfig.LOG) {Log.i (TAG, "No numeric value for: " +entry.getValue());}
//                e.printStackTrace();
            }
        } // end filling nikonNumericShutterSpeedMap


        // fill nikonNumericIsoSpeedMap, calculate table 100, 200, 400 ... 6400
//        for (int i = 0; i <= 6; i++) {
//            int value = (int) Math.pow (2, i) * 100;
//            nikonNumericIsoSpeedMap.put (value, (double) value);
////            Log.d (TAG, String.format("* %4d, %4.1f",value, (double) value));
//        }

        // fill nikonNumericApertureValueMap, calculate table 1.4, 2 ...
//        for (double i = 0.5; i <= 4.5; i +=0.5) {
//            double value = Math.pow (2, i);
//            nikonNumericApertureValueMap.put ( value < 10 ? 10* (int) (value*10) : (int) (value)*100, value);
////            Log.d (TAG, String.format("* %4d, %4.1f", value < 10 ? 10* (int) (value*10) : (int) (value)*100, value));
//        }


//        if (AppConfig.LOG) Log.d (TAG, String.format("End  filling Nikon numeric map T: %2d", nikonNumericShutterSpeedMap.size()));
    }

}
