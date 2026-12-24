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
import com.remoteyourcam.usb.ptp.SonyCamera;
import com.remoteyourcam.usb.ptp.commands.Command;
import com.remoteyourcam.usb.ptp.PtpConstants.Response;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Queries Sony's SDIO_GetAllExtDevicePropInfo (0x9209) to retrieve extended property
 * descriptors and current values in a single transfer.
 */
public class SonySdioGetAllExtDevicePropInfoCommand extends Command {

    private final Map<Integer, Integer> parsedProperties = new LinkedHashMap<>();
    private byte[] rawPayload;
    private final Integer targetValue;
    private final Integer requestedProperty;
    private final String TAG = SonySdioGetAllExtDevicePropInfoCommand.class.getSimpleName();

    public SonySdioGetAllExtDevicePropInfoCommand(PtpCamera camera) {
        super(camera);
        this.requestedProperty = null;
        this.targetValue       = null;
    }

    public SonySdioGetAllExtDevicePropInfoCommand(PtpCamera camera, Integer requestedProperty) {
        super(camera);
        this.requestedProperty = requestedProperty;
        this.targetValue       = null;
    }

    public SonySdioGetAllExtDevicePropInfoCommand(PtpCamera camera, Integer requestedProperty, Integer targetValue) {
        super(camera);
        this.requestedProperty = requestedProperty;
        this.targetValue       = targetValue;
    }

    @Override
    public void encodeCommand(ByteBuffer b) {
        encodeCommand(b, SonyCamera.PTP_OC_SONY_SDIO_GET_ALL_EXT_DEVICE_PROP_INFO);
    }

    @Override
    protected void decodeData(ByteBuffer b, int length) {
        parsedProperties.clear();
        if (b == null || length <= 0) {
            return;
        }

        b.order(ByteOrder.LITTLE_ENDIAN);
        int payloadLen = Math.min(length, b.remaining());
        rawPayload = new byte[payloadLen];
        int startPos = b.position();
        b.get(rawPayload);
        b.position(startPos);

        parsePropertyPayload(b, startPos + payloadLen);
    }

    private void parsePropertyPayload(ByteBuffer buf, int length) {
        int endPos = buf.position() + length;
        if (buf.remaining() < 8) {
            return;
        }

        int entryCount = buf.getInt();
        buf.getInt(); // skip padding

//        if (AppConfig.LOG_COMMANDS) Log.d(TAG, String.format("parsePropertyPayload: entryCount=%d, startPos=%d, endPos=%d", entryCount, buf.position(), endPos));

        for (int i = 0; i < entryCount && buf.position() + 6 <= endPos; i++) {
            int startEntryPos = buf.position();
            int propCode = buf.getShort() & 0xFFFF;
            int dataType = buf.getShort() & 0xFFFF;
            int getSet = buf.get() & 0xFF;
            int unknown = buf.get() & 0xFF;

            int factoryDefault = readValue(buf, dataType);
            int currentValue = readValue(buf, dataType);
            parsedProperties.put(propCode, currentValue);

            int formFlag = (buf.position() < endPos) ? (buf.get() & 0xFF) : 0;
            int numValues = 0;
            if (formFlag == 1) { // Range
                readValue(buf, dataType); // min
                readValue(buf, dataType); // max
                readValue(buf, dataType); // step
            } else if (formFlag == 2 && buf.position() + 2 <= endPos) { // Enum
                numValues = buf.getShort() & 0xFFFF;
                for (int j = 0; j < numValues && buf.position() < endPos; j++) {
                    readValue(buf, dataType);
                }
            }
//            if (AppConfig.LOG && (i < 10 || propCode == SonyCamera.SonyShutterSpeed || propCode == PtpConstants.Property.FNumber || propCode == SonyCamera.SonyIsoSpeed || propCode == PtpConstants.Property.WhiteBalance)) {
//                Log.d(TAG, String.format("Entry %d: pos=%d, prop=0x%04X, type=0x%04X, getSet=%d, default=%d, current=%d, form=%d, enumCount=%d, endPos=%d",
//                        i, startEntryPos, propCode, dataType, getSet, factoryDefault, currentValue, formFlag, numValues, buf.position()));
//            }
        }
    }

    private int readValue(ByteBuffer buf, int dataType) {
        if (!buf.hasRemaining()) return 0;
        switch (dataType) {
            case 0x0001: // INT8
                return buf.get();
            case 0x0002: // UINT8
                return buf.get() & 0xFF;
            case 0x0003: // INT16
                if (buf.remaining() >= 2) return buf.getShort();
                break;
            case 0x0004: // UINT16
                if (buf.remaining() >= 2) return buf.getShort() & 0xFFFF;
                break;
            case 0x0005: // INT32
            case 0x0006: // UINT32
                if (buf.remaining() >= 4) return buf.getInt();
                break;
            case 0x0007: // INT64
            case 0x0008: // UINT64
                if (buf.remaining() >= 8) return (int) buf.getLong();
                break;
            case 0x0009: // INT128
            case 0x000A: // UINT128
                if (buf.remaining() >= 16) {
                    buf.position(buf.position() + 16);
                }
                return 0;
            case 0x4001: // AINT8
            case 0x4002: // AUINT8
                return skipArray(buf, 1);
            case 0x4003: // AINT16
            case 0x4004: // AUINT16
                return skipArray(buf, 2);
            case 0x4005: // AINT32
            case 0x4006: // AUINT32
                return skipArray(buf, 4);
            case 0x4007: // AINT64
            case 0x4008: // AUINT64
                return skipArray(buf, 8);
            case 0xFFFF: // String
            case 0x0000: // String / Empty
                return readStringValue(buf);
            default:
                Log.w(TAG, String.format("Unknown PTP datatype 0x%04X at position %d", dataType, buf.position()));
                break;
        }
        return 0;
    }

    private int skipArray(ByteBuffer buf, int elemSize) {
        if (buf.remaining() >= 4) {
            int count = buf.getInt();
            int bytesToSkip = count * elemSize;
            if (buf.remaining() >= bytesToSkip) {
                buf.position(buf.position() + bytesToSkip);
            } else {
                buf.position(buf.limit());
            }
        }
        return 0;
    }

    private int readStringValue(ByteBuffer buf) {
        if (buf.hasRemaining()) {
            int len = buf.get() & 0xFF;
            int bytesToSkip = len * 2; // UTF-16
            if (buf.remaining() >= bytesToSkip) {
                buf.position(buf.position() + bytesToSkip);
            } else {
                buf.position(buf.limit());
            }
        }
        return 0;
    }

    @Override
    public void exec(PtpCamera.IO io) {
        io.handleCommand(this);
        if (responseCode == Response.Ok && camera instanceof SonyCamera) {
            ((SonyCamera) camera).updateSonyProperties(parsedProperties);

            if (requestedProperty != null) {
                if (parsedProperties.get(requestedProperty) != null) {
                    Integer currentObj = parsedProperties.get(requestedProperty);
//                    int current = currentObj;
//                    Log.i(TAG, String.format("Sony refreshed properties. Property 0x%04X Current value = %d", requestedProperty, current));
                    ((SonyCamera)camera).onPropertyRead(requestedProperty, currentObj, targetValue); // != null ? targetValue : 0);
                } else {
                    Log.w(TAG, String.format("SonySdioGetAllExtDevicePropInfoCommand.exec value is null for property 0x%04X", requestedProperty));
                }
            }
        } else {
            Log.w(TAG, String.format("SonySdioGetAllExtDevicePropInfoCommand failed or empty, responseCode=0x%04X", responseCode));
        }
    }

    public Map<Integer, Integer> getParsedProperties() {
        return parsedProperties;
    }

    public byte[] getRawPayload() {
        return rawPayload;
    }
}
