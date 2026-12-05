package dev.labyvc.protocol.transport.reliable;

@FunctionalInterface
public interface DatagramSender {
    void processCompleteFrame(byte[] data) throws Exception;
}
