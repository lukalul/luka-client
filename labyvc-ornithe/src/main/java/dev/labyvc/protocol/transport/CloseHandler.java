package dev.labyvc.protocol.transport;

@FunctionalInterface
public interface CloseHandler {
    void handle(Object source, Throwable error);
}
