package io.github.joroizin.callrecorder.shell;

import android.os.ParcelFileDescriptor;

/**
 * Implemented by ShellCaptureService, which Shizuku runs as the ADB shell user. The interface is
 * deliberately tiny: the privileged process only captures raw audio and hands it back through a
 * pipe. Encoding, storage and everything else stay in the app.
 */
interface IShellCapture {
    /**
     * Starts capturing the call; mode is CaptureStream.MODE_PHONE or MODE_INTERNET. Returns the
     * read end of a pipe that carries a 16-byte header (see CaptureStream) followed by 16-bit
     * PCM, or null if capture could not start.
     */
    ParcelFileDescriptor start(int mode) = 1;

    /** Stops capturing and closes the pipe. Safe to call more than once. */
    void stop() = 2;

    /** Why the last start() returned null, or why capture ended early. Null if nothing failed. */
    String lastError() = 3;

    /** Reserved by Shizuku: called when the service is removed. Exits the process. */
    void destroy() = 16777114;
}
