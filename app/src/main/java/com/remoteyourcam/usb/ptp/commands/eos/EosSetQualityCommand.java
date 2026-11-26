package com.remoteyourcam.usb.ptp.commands.eos;

import android.annotation.SuppressLint;
import android.util.Log;

import java.nio.ByteBuffer;

import com.remoteyourcam.usb.AppConfig;
import com.remoteyourcam.usb.ptp.EosCamera;
import com.remoteyourcam.usb.ptp.PtpCamera.IO;
import com.remoteyourcam.usb.ptp.PtpConstants.Operation;
import com.remoteyourcam.usb.ptp.PtpConstants.Response;
import com.remoteyourcam.usb.ptp.PtpConstants.Type;


public class EosSetQualityCommand extends EosCommand {

    public static final String TAG = "EosSetQualityCommand";
    private final int formatsToSave;
    private final int imageSize;
    private int rawMode;
//    private final boolean raw;
//    private final boolean fine; // for JPG compression quality
//    private final int formatSize;
    private final int imageFormat;
    private final int imageQuality;


    public static final int EOS_DPC_ImageQuality   = 0xD120;
    public static final int EOS_IMG_FORMAT_RAW     = 0x06;
    public static final int EOS_IMG_FORMAT_CRAW    = 0x03;
    public static final int EOS_IMG_FORMAT_JPG     = 0x01;
    public static final int EOS_IMG_QUALITY_MAX    = 0x04;  // introduced for 650D
    public static final int EOS_IMG_QUALITY_FINE   = 0x03;  // CRAW and JPG fine
    public static final int EOS_IMG_QUALITY_NORMAL = 0x02;
//    public static final int EOS_IMG_SIZE_L  = 0; //  S = 2, M = 1, L = 0,
//    public static final int EOS_IMG_SIZE_M  = 1;
//    public static final int EOS_IMG_SIZE_S  = 2;
//    public static final int EOS_IMG_SIZE_S1 = 0x0e;
//    public static final int EOS_IMG_SIZE_S2 = 0x0f;
//    public static final int EOS_IMG_SIZE_S3 = 0x10;

    public EosSetQualityCommand (EosCamera camera, int size, int rawMode, boolean fine, int formatsToSave) {
        super(camera);
        hasDataToSend = true;
//        this.property = EOS_DPC_ImageQuality;
        if (formatsToSave <= 0) formatsToSave = 1; // must be 1 at least
        this.formatsToSave = formatsToSave;
        this.imageSize  = size;
        this.rawMode    = rawMode;
//        this.raw   = raw;
        if (formatsToSave == 1) {
            if (rawMode >= EOS_IMG_FORMAT_CRAW) {
                imageFormat  = EOS_IMG_FORMAT_RAW;
                if (rawMode <= EOS_IMG_FORMAT_CRAW) {
                    imageQuality = EOS_IMG_FORMAT_CRAW;
                } else  imageQuality = EOS_IMG_QUALITY_FINE;
            } else {
                // JPG
                imageFormat = EOS_IMG_FORMAT_JPG;
                if (fine) {
                    imageQuality = EOS_IMG_QUALITY_FINE;
                } else imageQuality = EOS_IMG_QUALITY_NORMAL;

            }
        } else { // formatsToSave == 2
            // first image will be EOS_IMG_FORMAT_RAW, second EOS_IMG_FORMAT_JPG
            imageFormat = EOS_IMG_FORMAT_JPG;
            if (fine) {
                imageQuality = EOS_IMG_QUALITY_FINE;
            } else imageQuality = EOS_IMG_QUALITY_NORMAL;
        }
    }

    /**
     *
     * @param camera
     * @param imageFormat  eg. EOS_IMG_FORMAT_RAW
     * @param size         eg. EOS_IMG_SIZE_M
     * @param imageQuality eg. EOS_JPG_QUALITY_FINE
     * @param formatsToSave
     */
    public EosSetQualityCommand (EosCamera camera, int imageFormat, int size, int imageQuality, int formatsToSave) {
        super(camera);
        hasDataToSend = true;
        if (formatsToSave <= 0) formatsToSave = 1; // must be 1 at least
        if (formatsToSave > 2)  formatsToSave = 2; // must be 2 at maximum
        this.formatsToSave = formatsToSave;
        this.imageSize     = size;
        this.imageFormat   = imageFormat;
        this.imageQuality  = imageQuality;
        rawMode = imageFormat;
        if (imageQuality == EOS_IMG_FORMAT_CRAW) rawMode = EOS_IMG_FORMAT_CRAW;
     }



    @Override
    public void exec(IO io) {
        io.handleCommand(this);
        if (responseCode == Response.DeviceBusy) {
            camera.onDeviceBusy(this, true);
            return;
        }
    }

    @Override
    public void encodeCommand(ByteBuffer b) {
//        Log.i (TAG, "* EosSetQuality.encodeCommand");
        encodeCommand(b, Operation.EosSetDevicePropValue);  // puts header etc to command
    }

    @SuppressLint("SuspiciousIndentation")
    @Override
    public void encodeData(ByteBuffer b) {
        // Compare: ptplib EosInitiator.setEOSImgQual
//         Log.i (TAG, "* EosSetQuality.encodeData, formatsToSave: " +formatsToSave +", RAW: " +raw +", Fine: " +fine +", Size: " +size);
        if (AppConfig.LOG) Log.i (TAG, "* EosSetQuality.encodeData, formatsToSave: " +formatsToSave +", rawMode: " +rawMode +", Format: " +imageFormat +", Size: " +imageSize +", Quality: " +imageQuality);

        int dataBlockLength = 12 +16* formatsToSave;
        // header 12 Bytes
        b.putInt(dataBlockLength+12); //Total length incl. header
        b.putShort((short) Type.Data);
        b.putShort((short) Operation.EosSetDevicePropValue); // 0x9110
        b.putInt(camera.currentTransactionId());

        // specific Data block: 12 bytes data header
        b.putInt(dataBlockLength); // Byte length, Bytes 13-16
        b.putInt(EOS_DPC_ImageQuality);   // Bytes 17-20, EOS_DPC_ImageQuality = 0xD120
        b.putInt(formatsToSave);      // Bytes 21-24

        // data block for first (or single) image
        b.putInt(0x10); // Bytes 25-28, block length info
        // Bytes 29-32
        if (formatsToSave == 2) { // && imageFormat == EOS_IMG_FORMAT_RAW) {
//            Log.i (TAG, "* EosSetQuality.encodeData, Format1 RAW");
            b.putInt (EOS_IMG_FORMAT_RAW);
        } else b.putInt (imageFormat);	// RAW = 6, JPG = 1

        if (rawMode < EOS_IMG_FORMAT_CRAW) {
            b.putInt (imageSize);	// Bytes 33-36 ;  S = 2, M = 1, L = 0, S1 = 0x0e, S2 = 0x0f, S3 = 0x10
        } else b.putInt (0);

        // Bytes 37-40
//        if (formatsToSave == 1 ) {
            if (rawMode < EOS_IMG_FORMAT_CRAW) {
                // put image Quality for JPG
                b.putInt(imageQuality);  // Fine = 3, normal = 2
            } else { // RAW and CRAW
                if (rawMode == EOS_IMG_FORMAT_CRAW) {
                    b.putInt(EOS_IMG_FORMAT_CRAW);
//                Log.i (TAG, "* EosSetQuality.encodeData, Quality1 RAW");
                } else b.putInt(EOS_IMG_QUALITY_MAX);
            }
//        } // formatsToSave == 1

        if (formatsToSave == 2){	// Append second data Block, indication Raw for Raw + L
            b.putInt (0x10);	// second block length info
            b.putInt (EOS_IMG_FORMAT_JPG);     // RAW = 6, JPG = 1
            b.putInt (imageSize);		// S = 2, M = 1, L = 0,
            b.putInt (imageQuality);   // Fine = 3, normal = 2,
        }
        super.encodeData(b); // only for hexdump
    }
}
