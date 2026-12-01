package com.akashic.mirrorprogress.nms;

/** Something server-internal that MirrorProgress needs is missing or behaves differently than expected. */
public class NmsException extends Exception {

    private static final long serialVersionUID = 1L;

    public NmsException(String message) {
        super(message);
    }

    public NmsException(String message, Throwable cause) {
        super(message, cause);
    }
}
