package org.telegram.messenger.voip;

/** Compatibility hooks for call state updates. Diagnostics stay in existing local log files. */
public class VoIPDebugToSend {
    public VoIPDebugToSend(int account) {
    }

    public void push(long callId, long access_hash, Instance.FinalState state, String logPath) {
        // Do not retain call identifiers or collect log contents for a remote upload.
    }

    public void done(long callId, boolean need_debug) {
        // A server's need_debug flag is not an explicit user export request.
    }
}
