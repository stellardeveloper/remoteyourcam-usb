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

import com.remoteyourcam.usb.ptp.PtpCamera;
import com.remoteyourcam.usb.ptp.PtpConstants;
import com.remoteyourcam.usb.ptp.PtpUsbService;
import com.remoteyourcam.usb.ptp.SonyCamera;
import com.remoteyourcam.usb.ptp.commands.Command;
import com.remoteyourcam.usb.ptp.PtpConstants.Response;
import com.remoteyourcam.usb.ptp.model.DevicePropDesc;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Sets a Sony extended device property value via 0x9205 or step control via 0x9207.
 */
public class SonySdioSetExtDevicePropValueCommand extends Command {

    private final String TAG = SonySdioSetExtDevicePropValueCommand.class.getSimpleName();
    private final int propertyCode;
    private final byte[] valueBytes;
//    private static int value = 0;

    public SonySdioSetExtDevicePropValueCommand(PtpCamera camera, int propertyCode, byte[] valueBytes) {
        super(camera);
        this.propertyCode = propertyCode;
        this.valueBytes = valueBytes != null ? valueBytes : new byte[0];
        this.hasDataToSend = this.valueBytes.length > 0;
    }

    public SonySdioSetExtDevicePropValueCommand(PtpCamera camera, int property, int value) {
        super(camera);
        Integer mappedProperty = camera != null ? camera.virtualToPtpProperty.get(property) : null;
        this.propertyCode = mappedProperty != null ? mappedProperty : property;

        int resolvedDatatype = PtpConstants.Datatype.uint16;
        if (camera != null) {
            DevicePropDesc desc = camera.getDevicePropDesc(this.propertyCode);
            if (desc != null) {
                resolvedDatatype = desc.datatype;
            } else if (this.propertyCode == SonyCamera.SonyShutterSpeed || this.propertyCode == PtpConstants.Property.ExposureTime) {
                resolvedDatatype = PtpConstants.Datatype.uint32;
            }
        }

        if (PtpConstants.getDatatypeSize(resolvedDatatype) == 4 || resolvedDatatype == PtpConstants.Datatype.uint32 || resolvedDatatype == PtpConstants.Datatype.int32) {
            ByteBuffer buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
            buf.putInt(value);
            this.valueBytes = buf.array();
        } else if (PtpConstants.getDatatypeSize(resolvedDatatype) == 1 || resolvedDatatype == PtpConstants.Datatype.uint8 || resolvedDatatype == PtpConstants.Datatype.int8) {
            this.valueBytes = new byte[] { (byte) value };
        } else {
            ByteBuffer buf = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN);
            buf.putShort((short) (value & 0xFFFF));
            this.valueBytes = buf.array();
        }
        this.hasDataToSend = this.valueBytes.length > 0;
    }

    public static SonySdioSetExtDevicePropValueCommand fromUint8(PtpCamera camera, int propertyCode, int value) {
        byte[] bytes = new byte[] { (byte) (value & 0xFF) };
        return new SonySdioSetExtDevicePropValueCommand(camera, propertyCode, bytes);
    }

    public static SonySdioSetExtDevicePropValueCommand fromUint16(PtpCamera camera, int propertyCode, int value) {
        ByteBuffer buf = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN);
        buf.putShort((short) (value & 0xFFFF));
        return new SonySdioSetExtDevicePropValueCommand(camera, propertyCode, buf.array());
    }

    public static SonySdioSetExtDevicePropValueCommand fromUint32(PtpCamera camera, int propertyCode, int value) {
        ByteBuffer buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(value);
        return new SonySdioSetExtDevicePropValueCommand(camera, propertyCode, buf.array());
    }

    /**
     * Extracts the integer value from valueBytes based on its byte length (little-endian).
     */
    public int getIntValue() {
        if (valueBytes == null || valueBytes.length == 0) {
            return 0;
        }
        ByteBuffer buf = ByteBuffer.wrap(valueBytes).order(ByteOrder.LITTLE_ENDIAN);
        if (valueBytes.length == 1) {
            return buf.get() & 0xFF;
        } else if (valueBytes.length == 2) {
            return buf.getShort() & 0xFFFF;
        } else if (valueBytes.length >= 4) {
            return buf.getInt();
        }
        return 0;
    }

    private int getOpCode() {
        if (valueBytes.length == 1) {
            return SonyCamera.PTP_OC_SONY_SDIO_CONTROL_DEVICE; // 0x9207
        }
        return SonyCamera.PTP_OC_SONY_SDIO_SET_EXT_DEVICE_PROP_VALUE; // 0x9205
    }

    @Override
    public void encodeCommand(ByteBuffer b) {
        encodeCommand(b, getOpCode(), propertyCode);
    }

    @Override
    public void encodeData(ByteBuffer b) {
        int opCode = getOpCode();
        // PTP Data Container Header (12 bytes)
        b.putInt(12 + valueBytes.length);
        b.putShort((short) PtpConstants.Type.Data);
        b.putShort((short) opCode);
        b.putInt(camera.currentTransactionId());
        if (valueBytes.length > 0) {
            b.put(valueBytes);
        }
        super.encodeData(b);
    }

    @Override
    public void exec(PtpCamera.IO io) {
        io.handleCommand(this);
        if (responseCode == Response.Ok && camera instanceof SonyCamera) {
            int value = getIntValue();
            Log.i(TAG, String.format("Successfully set property 0x%04X to value %d", propertyCode, value));
            ((SonyCamera) camera).refreshSonyProperty (propertyCode, value);
        }
    }
}
