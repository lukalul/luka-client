package dev.labyvc.protocol.transport;

@FunctionalInterface
public interface PacketReceiver {
    void handle(java.net.DatagramSocket socket, byte[] data, int offset, int length) throws Exception;
}
