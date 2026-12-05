package dev.labyvc.protocol.type;

public enum ConnectionState {
    TIMEOUT,
    KICK,
    DISCONNECT,
    AUTHENTICATION_FAILED,
    ALREADY_CONNECTED,
    ERROR;
}
