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

import java.nio.ByteBuffer;

import com.remoteyourcam.usb.AppConfig;
import com.remoteyourcam.usb.ptp.EosCamera;
import com.remoteyourcam.usb.ptp.PtpCamera.IO;
import com.remoteyourcam.usb.ptp.PtpConstants.Operation;
import com.remoteyourcam.usb.ptp.PtpConstants.Response;
import com.remoteyourcam.usb.ptp.PtpConstants.Type;

public class EosSetPropertyCommand extends EosCommand { // abstract class EosCommand (does nearly nothing) extends Command

// property constants and values inx

    private final int property;
    private final int value;

    public EosSetPropertyCommand(EosCamera camera, int property, int value) {
        super(camera);
        hasDataToSend = true;
        this.property = property;
        this.value = value;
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
        if (AppConfig.LOG_COMMANDS) {Log.i ("EosSetPropertyCommand", "* encodeCommand");}
        encodeCommand // Command.encodeCommand
                (b,
                Operation.EosSetDevicePropValue); // 0x9110
    }

    @Override
    public void encodeData(ByteBuffer b) {
        if (AppConfig.LOG_COMMANDS) {Log.i ("EosSetPropertyCommand", "* encodeData");}
        // header
        b.putInt(24); // 24 = 0x18
        b.putShort((short) Type.Data); // Data = 2, command = 1, response = 3, event = 4
        b.putShort((short) Operation.EosSetDevicePropValue); // 0x9110
        b.putInt(camera.currentTransactionId());
        // specific block
        b.putInt(0x0C); // Byte length
        b.putInt(property);
        b.putInt(value);
        super.encodeData(b); // only for hexdump
    }
}
